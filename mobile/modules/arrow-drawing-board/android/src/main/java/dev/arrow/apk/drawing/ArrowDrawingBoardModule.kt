package dev.arrow.apk.drawing

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.net.Uri
import android.graphics.Canvas
import expo.modules.kotlin.AppContext
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.views.ExpoView

class ArrowDrawingBoardModule : Module() {
  private val sketchFiles = SketchFiles()
  private lateinit var document: AppContextActivityResultLauncher<String,Uri?>
  private fun foreground():Activity {
    val a=checkNotNull(appContext.currentActivity)
    check(a.hasWindowFocus() && !a.isFinishing && !a.isDestroyed &&
      a.getSystemService(KeyguardManager::class.java)?.isDeviceLocked==false)
    return a
  }
  override fun definition() = ModuleDefinition {
    RegisterActivityContracts { document=registerForActivityResult(SketchDocumentContract()) }
    OnDestroy { sketchFiles.invalidate() }
    AsyncFunction("loadSketchShelf") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){sketchFiles.read(a)}
    }
    AsyncFunction("storeSketchShelf") Coroutine { json:String ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){sketchFiles.write(a,json)}
    }
    AsyncFunction("loadSketchDraft") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){sketchFiles.read(a,true)}
    }
    AsyncFunction("storeSketchDraft") Coroutine { json:String ->
      require(json.length in 2..110_000)
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){sketchFiles.write(a,json,true)}
    }
    AsyncFunction("deleteSketchDraft") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){sketchFiles.deleteDraft(a)}
    }
    AsyncFunction("exportSketch") Coroutine { packet:String, format:String ->
      require(format=="svg"||format=="png")
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      val token=sketchFiles.begin()
      try {
        val out=withContext(Dispatchers.Default) { SketchRenderer().encode(packet,format) }
        val uri=withContext(Dispatchers.Main.immediate){check(foreground()===a);document.launch(format)}
        if(uri==null) false
        else withContext(Dispatchers.IO){
          check(sketchFiles.owns(token) && appContext.currentActivity===a && !a.isDestroyed && !a.isFinishing)
          sketchFiles.writeDocument(a,uri,out); true
        }
      } finally { sketchFiles.end(token) }
    }
    Name("ArrowDrawingBoard")
    View(ArrowDrawingBoardView::class) {
      Prop("scenePacket") { view: ArrowDrawingBoardView, value: String -> view.setPacket(value) }
      Prop("modelFrame") { view: ArrowDrawingBoardView, value: String -> view.setModel(value) }
      Prop("cursorMs") { view: ArrowDrawingBoardView, value: Double -> view.setCursor(value) }
    }
  }
}

/** A passive canvas. It receives no URLs, Intents, expressions or gesture callbacks. */
class ArrowDrawingBoardView(context: Context, appContext: AppContext) : ExpoView(context, appContext) {
  private val renderer = SketchRenderer()
  init { setWillNotDraw(false) }
  private var model: ModelSurface? = null
  fun setModel(frame:String) {
    if (frame.isEmpty()) {
      model = null
      invalidate()
      return
    }
    val surface = model ?: ModelSurface().also { model = it }
    surface.submit(frame)
  }
  fun setPacket(packet:String) { model=null; renderer.setPacket(packet); invalidate() }
  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    model?.resume()
  }

  // A single worker owns the mutable depth buffer. Coalesce gestures while a
  // frame is running, and copy pixels on the UI thread before starting another.
  private inner class ModelSurface {
    private val engine = Scene3D()
    private val image = android.graphics.Bitmap.createBitmap(Scene3D.SIZE, Scene3D.SIZE, android.graphics.Bitmap.Config.ARGB_8888)
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pending: String? = null
    private var running = false
    fun submit(frame:String) {
      if (frame.length > 1800) return
      pending = frame
      resume()
    }
    fun resume() {
      if (running || !isAttachedToWindow || model !== this) return
      val frame = pending ?: return
      pending = null
      val fields = frame.split(',')
      if (fields.size != 5 || (!fields[0].startsWith("parts;") && fields[0] !in listOf("cube","water","piston","gears","spring"))) return
      val values = fields.drop(1).map { it.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return }
      running = true
      worker.execute {
        val pixels = engine.render(fields[0],values[0],values[1],values[2],values[3])
        handler.post {
          running = false
          if (model === this) {
            image.setPixels(pixels,0,Scene3D.SIZE,0,0,Scene3D.SIZE,Scene3D.SIZE)
            invalidate()
            resume()
          }
        }
      }
    }
    fun drawModel(canvas:Canvas) {
      canvas.drawBitmap(image,null,android.graphics.Rect(0,0,width,height),paint)
    }
  }
  private companion object {
    val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
  }
  fun setCursor(ms:Double) { renderer.setCursor(ms); invalidate() }
  override fun onDraw(canvas:Canvas) {
    super.onDraw(canvas)
    model?.drawModel(canvas) ?: renderer.draw(canvas,width,height)
  }
}
