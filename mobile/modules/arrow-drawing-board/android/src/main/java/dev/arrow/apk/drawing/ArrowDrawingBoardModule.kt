package dev.arrow.apk.drawing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.views.ExpoView
import org.json.JSONObject
import org.json.JSONArray
import kotlin.math.ceil

class ArrowDrawingBoardModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("ArrowDrawingBoard")
    View(ArrowDrawingBoardView::class) {
      Prop("scenePacket") { view: ArrowDrawingBoardView, value: String -> view.setPacket(value) }
      Prop("cursorMs") { view: ArrowDrawingBoardView, value: Double -> view.setCursor(value) }
    }
  }
}

private sealed class Ink {
  data class Line(val contours: List<Contour>, val total: Float) : Ink()
  data class Label(val x: Float, val y: Float, val maxWidth: Float, val layout: StaticLayout) : Ink()
}
private data class Contour(val path: Path, val measure: PathMeasure, val length: Float)
private data class Mark(val start: Double, val duration: Double, val width: Float, val color: Int, val ink: Ink)

/** A passive canvas. It receives no URLs, Intents, expressions or gesture callbacks. */
class ArrowDrawingBoardView(context: Context, appContext: AppContext) : ExpoView(context, appContext) {
  private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val fragment = Path()
  private val lastPoint = FloatArray(2)
  private var marks = emptyList<Mark>()
  private var cursor = 0.0
  init { setWillNotDraw(false) }

  private fun number(o: JSONObject, key: String, min: Double, max: Double): Double {
    val value = (o.get(key) as Number).toDouble()
    require(value.isFinite() && value in min..max)
    return value
  }
  private fun load(packet: String): List<Mark> {
    require(packet.length <= 262144)
    val rows = JSONArray(packet)
    require(rows.length() in 1..64)
    val allowed = setOf("#203047","#1D4ED8","#0F766E","#92400E","#B42352","#6D28D9")
    var vertices = 0
    return (0 until rows.length()).map { i ->
      val o = rows.getJSONObject(i)
      val start = number(o,"start",0.0,180000.0)
      val duration = number(o,"duration",1.0,180000.0)
      require(start+duration<=180000.0)
      val width = number(o,"width",1.0,12.0).toFloat()
      val token = o.getString("color"); require(token in allowed)
      val color = Color.parseColor(token)
      val ink = if (o.has("text")) {
        val s = o.getString("text"); require(s.isNotBlank() && s.length<=160)
        val x = number(o,"x",0.0,640.0).toFloat()
        val y = number(o,"y",0.0,360.0).toFloat()
        val w = number(o,"w",0.0,640.0).toFloat()
        val size = number(o,"size",12.0,40.0).toFloat()
        fun lay(font: Float): StaticLayout {
          val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.color = color; textSize = font; typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
          }
          return StaticLayout.Builder.obtain(s,0,s.length,paint,ceil(w).toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(true)
            .setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        var font = size
        var layout = lay(font)
        // Prefer wrapping over tiny text. Keep a requested small size, but don't
        // shrink large text below 18 design units; the text view has the complete label.
        val floor = minOf(18f,size)
        while(font>floor && layout.getEllipsisCount(layout.lineCount-1)>0) {
          font=maxOf(floor,font-3f); layout=lay(font)
        }
        Ink.Label(x,BoardGeometry.labelTop(y,layout.height),w,layout)
      } else {
        val paths = o.getJSONArray("paths"); require(paths.length() in 1..3)
        val contours = (0 until paths.length()).map { j ->
          val pts = paths.getJSONArray(j); require(pts.length() in 2..128)
          vertices += pts.length(); require(vertices<=5260)
          val path = Path()
          for (k in 0 until pts.length()) {
            val p = pts.getJSONArray(k); require(p.length()==2)
            // Arrow tips at the edge can extend one pen-head outside the viewBox.
            val x = p.getDouble(0); val y = p.getDouble(1)
            require(x.isFinite() && y.isFinite() && x in -32.0..672.0 && y in -32.0..392.0)
            if (k==0) path.moveTo(x.toFloat(),y.toFloat()) else path.lineTo(x.toFloat(),y.toFloat())
          }
          val measure = PathMeasure(path,false)
          Contour(path,measure,measure.length)
        }
        Ink.Line(contours,contours.fold(0f){n,c->n+c.length})
      }
      Mark(start,duration,width,color,ink)
    }
  }
  fun setPacket(packet: String) {
    marks = try { load(packet) } catch (_: Exception) { emptyList() }
    invalidate()
  }
  fun setCursor(ms: Double) {
    val next = if (ms.isFinite()) ms.coerceIn(0.0,180000.0) else 0.0
    if(next!=cursor){ cursor=next; invalidate() }
  }
  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    if(width<=0 || height<=0) return
    canvas.drawColor(0xfffffcf7.toInt())
    val scale=BoardGeometry.scale(width,height)
    canvas.save()
    canvas.translate(BoardGeometry.offsetX(width,scale),BoardGeometry.offsetY(height,scale))
    canvas.scale(scale,scale)
    canvas.clipRect(0f,0f,640f,360f)
    for(mark in marks){
      val f=BoardGeometry.fraction(cursor,mark.start,mark.duration)
      if(f<=0f)continue
      when(val ink=mark.ink){
        is Ink.Label -> {
          canvas.save(); canvas.translate(ink.x,ink.y)
          // Wipe the laid-out glyphs rather than slicing a Unicode string.
          // The clip advances by line, so multi-line labels read in sequence.
          if(f>=1f) {
            // Final text is drawn once without per-line clipping. Preserve glyphs
            // with overhang (italic accents, Devanagari, scripts using fallback fonts).
            canvas.clipRect(0f,0f,ink.maxWidth,ink.layout.height.toFloat())
            ink.layout.draw(canvas); canvas.restore()
            continue
          }
          val lines=ink.layout.lineCount
          val pos=f*lines
          for(line in 0 until lines){
            val reveal=(pos-line).coerceIn(0f,1f)
            if(reveal<=0f)break
            val l=ink.layout.getLineLeft(line);val r=ink.layout.getLineRight(line)
            val rtl=ink.layout.getParagraphDirection(line)<0
            val left=if(rtl)r-(r-l)*reveal else l
            val right=if(rtl)r else l+(r-l)*reveal
            canvas.save()
            canvas.clipRect(left.coerceAtLeast(0f),ink.layout.getLineTop(line).toFloat(),
              right.coerceAtMost(ink.maxWidth),ink.layout.getLineBottom(line).toFloat())
            ink.layout.draw(canvas)
            canvas.restore()
          }
          canvas.restore()
        }
        is Ink.Line -> {
          pen.color=mark.color;pen.style=Paint.Style.STROKE;pen.strokeWidth=mark.width
          var remaining=f*ink.total
          for (contour in ink.contours) {
            if(f>=1f || remaining>=contour.length){canvas.drawPath(contour.path,pen);remaining-=contour.length;continue}
            if(remaining>0f){
              fragment.rewind()
              if(contour.measure.getSegment(0f,remaining,fragment,true)){
                canvas.drawPath(fragment,pen)
                if(contour.measure.getPosTan(remaining,lastPoint,null)){
                  pen.style=Paint.Style.FILL
                  pen.alpha=52
                  canvas.drawCircle(lastPoint[0],lastPoint[1],maxOf(7f,mark.width*1.4f),pen)
                  pen.alpha=255
                  canvas.drawCircle(lastPoint[0],lastPoint[1],maxOf(2f,mark.width*.72f),pen)
                }
              }
            }
            break
          }
        }
      }
    }
    canvas.restore()
  }
}
