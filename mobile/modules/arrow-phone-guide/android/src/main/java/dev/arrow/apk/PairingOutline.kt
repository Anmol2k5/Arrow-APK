package dev.arrow.apk

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import dev.arrow.apk.AgentPointerMotion.Cue
import dev.arrow.apk.BluetoothObservationPolicy.Pixels
import kotlin.math.roundToInt

/** One transient, non-interactive illustration. The Bluetooth inspector gets only its static border. */
internal class PairingOutline(private val main: Handler) {
  private var remove: (() -> Unit)? = null
  fun showing()=remove!=null
  private var last: AgentPointerMotion.Last? = null
  private val forget = Runnable { last = null }
  fun resetMotion() {
    main.removeCallbacks(forget)
    last = null
  }
  fun clear() {
    val previous = remove
    remove = null
    previous?.invoke()
  }

  fun show(context: Context, display: Display, bounds: Pixels, pointer: Boolean=false,
           verb: String="", windowId: Int=-1, shape: InkShape?=null, stillCurrent: () -> Boolean) {
    clear()
    try {
      if (!stillCurrent()) return
      val ui = context.createWindowContext(display, LayoutParams.TYPE_APPLICATION_OVERLAY, null)
      val manager = ui.getSystemService(WindowManager::class.java) ?: return
      val density = ui.resources.displayMetrics.density
      val scope = AgentPointerMotion.Scope(display.displayId, display.rotation, windowId)
      val movement = if (pointer) {
        val screen = manager.maximumWindowMetrics.bounds
        AgentPointerMotion.create(bounds, screen.width(), screen.height(), density, verb,
            ValueAnimator.areAnimatorsEnabled(), scope, SystemClock.elapsedRealtime(), last) ?: return
      } else null
      val region = if (shape==null) null else {
        val pad = ((if(shape==InkShape.POINT) 96 else 20)*density).roundToInt()
        val frame = manager.maximumWindowMetrics.bounds
        android.graphics.Rect(bounds.left-pad,bounds.top-pad,bounds.right+pad,bounds.bottom+pad)
          .apply { if(!intersect(frame))return }
      }
      val spotlight=verb=="spotlight"
      val view = if(spotlight)AgentSpotlight(ui) else if (shape!=null && region!=null) {
        val target=android.graphics.Rect(bounds.left,bounds.top,bounds.right,bounds.bottom)
        target.offset(-region.left,-region.top)
        GuideInk(ui).also {
          if(!it.drawMark(shape,target,android.graphics.Rect(0,0,region.width(),region.height())))return
        }
      } else if (movement!=null) CursorView(ui,movement,density) else View(ui).apply {
        background = GradientDrawable().apply {
          setColor(Color.TRANSPARENT)
          cornerRadius = 10f * density
          setStroke((4f * density).roundToInt(), Color.rgb(20, 166, 149))
        }
      }
      view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
      view.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
      val viewport = region?.let { Pixels(it.left,it.top,it.right,it.bottom) } ?: movement?.viewport ?: bounds
      val params = LayoutParams(
        viewport.right - viewport.left, viewport.bottom - viewport.top, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          LayoutParams.FLAG_SECURE,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        setFitInsetsTypes(0)
        x = viewport.left
        y = viewport.top
        alpha = 0.65f
      }
      val deadline = SystemClock.elapsedRealtime() + (if(spotlight)15000L else 3000L)
      val location = IntArray(2)
      val check = object : Runnable {
        override fun run() {
          val now = SystemClock.elapsedRealtime()
          val valid = try {
            view.getLocationOnScreen(location)
            now < deadline && view.isAttachedToWindow && view.width == params.width &&
              view.height == params.height && location[0] == params.x && location[1] == params.y &&
              display.rotation==scope.rotation && stillCurrent()
          } catch (_: RuntimeException) { false }
          if (valid) main.postDelayed(this, minOf(120L, deadline - now)) else clear()
        }
      }
      manager.addView(view, params)
      remove = {
        main.removeCallbacks(check)
        view.visibility = View.GONE
        try { manager.removeViewImmediate(view) } catch (_: RuntimeException) { /* already detached */ }
      }
      // The target already passed this guide's visibility/consent checks. Pass geometry
      // only, and only after adding this actual guide. The Buddy never queries another app.
      if ((pointer || shape!=null || spotlight) && stillCurrent())
        WakeService.leaveGuideTargetVisible(display.displayId,bounds.left,bounds.top,bounds.right,bounds.bottom)
      resetMotion()
      if (movement!=null && windowId>=0) {
        last = AgentPointerMotion.Last(scope,movement.destination,SystemClock.elapsedRealtime())
        main.postDelayed(forget,AgentPointerMotion.REUSE_MS)
      }
      main.postDelayed(check, 120L)
    } catch (_: RuntimeException) {
      // Android may deny or suppress overlays. Never retry or switch window types.
      clear()
    }
  }

  private class CursorView(context:Context, val move:AgentPointerMotion, val dp:Float): View(context) {
    private val started = SystemClock.elapsedRealtime()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      strokeJoin = Paint.Join.ROUND
      strokeCap = Paint.Cap.ROUND
    }
    private val navy = Color.rgb(9,33,56)
    private val cyan = Color.rgb(67,239,255)
    private val tip = Path().apply {
      moveTo(0f,0f)
      lineTo(17*dp,9*dp)
      lineTo(9*dp,10*dp)
      lineTo(6*dp,18*dp)
      close()
    }

    override fun onDraw(canvas: Canvas) {
      val t = (SystemClock.elapsedRealtime()-started).coerceIn(0,move.durationMs)
      val pt = move.position(t)
      val b = move.target
      canvas.save()
      canvas.translate(-move.viewport.left.toFloat(),-move.viewport.top.toFloat())
      // Twin strokes stay readable over both a light page and a dark viewfinder.
      ink.style=Paint.Style.STROKE
      repeat(2) { layer ->
        ink.color=if (layer==0) navy else cyan
        ink.strokeWidth=(if (layer==0) 4f else 2f)*dp
        canvas.drawRoundRect(b.left.toFloat(),b.top.toFloat(),b.right.toFloat(),b.bottom.toFloat(),9*dp,9*dp,ink)
      }
      if (move.motion && t<move.durationMs) {
        ink.color=cyan
        ink.style=Paint.Style.FILL
        for (i in 6 downTo 1) {
          val trail=move.position(t-16*i)
          ink.alpha=210-28*i
          canvas.drawCircle(trail.x,trail.y,(4.2f-.52f*i)*dp,ink)
        }
        postInvalidateOnAnimation()
      }
      val scroll = move.arrival!=move.destination
      if (scroll) {
        val a=move.arrival
        val d=move.destination
        canvas.save()
        canvas.translate(d.x,d.y)
        canvas.rotate(when(move.cue) {
          Cue.DOWN -> 180f
          Cue.LEFT -> -90f
          Cue.RIGHT -> 90f
          else -> 0f
        })
        val length=kotlin.math.hypot(a.x-d.x,a.y-d.y)
        val size=minOf(length*.38f,10*dp)
        ink.style=Paint.Style.STROKE
        repeat(2){ layer ->
          ink.color=if(layer==0)navy else cyan
          ink.strokeWidth=(if(layer==0)6f else 3f)*dp
          canvas.drawLine(0f,length,0f,0f,ink)
          canvas.drawLine(-size,size,0f,0f,ink)
          canvas.drawLine(size,size,0f,0f,ink)
        }
        canvas.restore()
      }
      canvas.translate(pt.x,pt.y)
      ink.style=Paint.Style.STROKE
      val landed=t>=move.travelMs
      if (move.cue==Cue.TYPE && landed) {
        val h=minOf(12*dp,(b.bottom-b.top)*.36f)
        repeat(2){ layer ->
          ink.color=if(layer==0)navy else cyan
          ink.strokeWidth=(if(layer==0)5f else 2.5f)*dp
          canvas.drawLine(0f,-h,0f,h,ink)
          canvas.drawLine(-4*dp,-h,4*dp,-h,ink)
          canvas.drawLine(-4*dp,h,4*dp,h,ink)
        }
      } else if (scroll && landed) {
        ink.color=navy
        ink.strokeWidth=3*dp
        canvas.drawCircle(0f,0f,6*dp,ink)
        ink.color=Color.WHITE
        ink.style=Paint.Style.FILL
        canvas.drawCircle(0f,0f,5*dp,ink)
      } else {
        if (move.cue==Cue.TAP && landed && t<move.durationMs) {
          val progress=(t-move.travelMs)/900f
          ink.color=cyan
          ink.alpha=(255*(1-progress)).toInt()
          ink.strokeWidth=3*dp
          canvas.drawCircle(0f,0f,(5+16*progress)*dp,ink)
        }
        // Mirror into the available space, keeping the tip at the measured anchor.
        canvas.scale(if(pt.x+19*dp>move.viewport.right)-1f else 1f,
            if(pt.y+19*dp>move.viewport.bottom)-1f else 1f)
        ink.color=navy
        ink.strokeWidth=4*dp
        canvas.drawPath(tip,ink)
        ink.style=Paint.Style.FILL
        ink.color=if(landed)cyan else Color.WHITE
        canvas.drawPath(tip,ink)
      }
      canvas.restore()
    }
  }
}
