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
import expo.modules.kotlin.viewevent.EventDispatcher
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
  private suspend fun sceneBytes(a:Activity,json:String,format:String):ByteArray {
    require(format in listOf("json","glb","png") && json.length in 2..512_000)
    val out=when(format) {
          "png" -> {
            val bitmap=withContext(Dispatchers.Main.immediate){
              check(foreground()===a)
              checkNotNull(UniversalSurface.presentedBitmap(json)) { "Render this scene before exporting its image." }
            }
            withContext(Dispatchers.Default){
              try { java.io.ByteArrayOutputStream().use { buf ->
                check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,buf));buf.toByteArray()
              } } finally {bitmap.recycle()}
            }
          }
          else -> withContext(Dispatchers.Default) {
            val glb=if(format=="glb")UniversalGlb.encodeForExport(json,1) else UniversalGlb.encode(json,1)
            if(format=="glb")glb else json.toByteArray(Charsets.UTF_8)
          }
        }
        require(out.size in 1..5_000_000)
    return out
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
    AsyncFunction("exportUniversalScene") Coroutine { json:String, format:String ->
      require(format in listOf("json","glb","png") && json.length in 2..512_000)
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      val token=sketchFiles.begin()
      try {
        val out=sceneBytes(a,json,format)
        val uri=withContext(Dispatchers.Main.immediate){
          check(foreground()===a && sketchFiles.owns(token))
          document.launch(if(format=="png")"scene-png" else format)
        }
        if(uri==null)false else withContext(Dispatchers.IO){
          check(sketchFiles.owns(token) && appContext.currentActivity===a && !a.isDestroyed && !a.isFinishing)
          sketchFiles.writeDocument(a,uri,out);true
        }
      } finally {sketchFiles.end(token)}
    }
    AsyncFunction("shareUniversalScene") Coroutine { json:String, format:String ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      val token=sketchFiles.begin()
      try {
        val bytes=sceneBytes(a,json,format)
        val intent=withContext(Dispatchers.IO){UniversalShare.prepare(a,format,bytes)}
        withContext(Dispatchers.Main.immediate) {
          check(foreground()===a && sketchFiles.owns(token))
          a.startActivity(android.content.Intent.createChooser(intent,"Share scene"))
          true // chooser opened, not a delivery receipt
        }
      } finally {sketchFiles.end(token)}
    }

    AsyncFunction("captureUniversalPreview") Coroutine { json:String ->
      require(json.length in 2..512_000)
      val captured=withContext(Dispatchers.Main.immediate){
        foreground()
        val bookmark=UniversalSurface.cameraBookmark(json)
        val bitmap=UniversalSurface.presentedBitmap(json)
        if(bookmark==null || bitmap==null){bitmap?.recycle();null}
        else Pair(bookmark,bitmap)
      }
      if(captured==null)null else withContext(Dispatchers.Default){
        val (bookmark,bitmap)=captured
        var small:android.graphics.Bitmap?=null
        try {
          val factor=kotlin.math.min(1f,160f/kotlin.math.max(bitmap.width,bitmap.height))
          val scaled=android.graphics.Bitmap.createScaledBitmap(bitmap,kotlin.math.max(1,(bitmap.width*factor).toInt()),kotlin.math.max(1,(bitmap.height*factor).toInt()),true)
          small=scaled
          val data=java.io.ByteArrayOutputStream().use { buf ->
            check(scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG,74,buf));buf.toByteArray()
          }
          check(data.size<=24_000)
          mapOf("bookmark" to bookmark,"thumbnail" to android.util.Base64.encodeToString(data,android.util.Base64.NO_WRAP))
        } finally {if(small!==bitmap)small?.recycle();bitmap.recycle()}
      }
    }
    AsyncFunction("restoreUniversalCamera") Coroutine { json:String, bookmark:String ->
      require(json.length in 2..512_000 && bookmark.length in 2..1024)
      withContext(Dispatchers.Main.immediate){foreground();UniversalSurface.restoreCamera(json,bookmark)}
    }
    Name("ArrowDrawingBoard")
    Function("universalNodeBudget") {
      appContext.reactContext?.let { UniversalSurface.nodeBudget(it) } ?: 96
    }
    View(ArrowDrawingBoardView::class) {
      Events("onUniversalStatus","onUniversalPick")
      Prop("universalScene") { view: ArrowDrawingBoardView,value:String -> view.setUniversal(value) }
      Prop("universalAsset") { view: ArrowDrawingBoardView,value:String -> view.setAsset(value) }
      Prop("universalState") { view: ArrowDrawingBoardView,value:String -> view.setUniversalState(value) }
      Prop("scenePacket") { view: ArrowDrawingBoardView, value: String -> view.setPacket(value) }
      Prop("modelFrame") { view: ArrowDrawingBoardView, value: String -> view.setModel(value) }
      Prop("cursorMs") { view: ArrowDrawingBoardView, value: Double -> view.setCursor(value) }
    }
  }
}

/** Legacy packets draw passively; the optional interactive native 3D child accepts only validated data. */
class ArrowDrawingBoardView(context: Context, appContext: AppContext) : ExpoView(context, appContext) {
  private val renderer = SketchRenderer()
  init { setWillNotDraw(false) }
  override val shouldUseAndroidLayout: Boolean get() = universal != null
  private val onUniversalStatus by EventDispatcher()
  private val onUniversalPick by EventDispatcher()
  private var universal:UniversalSurface?=null
  private var controls="{}"
  private fun surface():UniversalSurface {
    return universal?:UniversalSurface(context).also { s ->
      universal=s;s.setExportable(true)
      s.setListener(object:UniversalSurface.Listener{
        override fun onStatus(status:String) { if(universal===s)onUniversalStatus(mapOf("status" to status,"revision" to s.revision())) }
        override fun onPick(id:String) { if(universal===s)onUniversalPick(mapOf("id" to id,"revision" to s.revision())) }
      })
      addView(s,android.widget.LinearLayout.LayoutParams(-1,-1));s.setState(controls)
    }
  }
  fun setUniversal(value:String){if(value.isEmpty()){clearUniversal()}else{model=null;surface().setScene(value)}}
  fun setAsset(value:String){if(value.isNotEmpty()){model=null;surface().setAsset(value)}}
  fun setUniversalState(value:String){controls=value;universal?.setState(value)}
  private fun clearUniversal(){universal?.let{it.release();removeView(it)};universal=null}
  override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
    super.onLayout(changed,left,top,right,bottom)
    universal?.let {
      val w=right-left;val h=bottom-top
      if(it.measuredWidth!=w||it.measuredHeight!=h)it.measure(
        android.view.View.MeasureSpec.makeMeasureSpec(w,android.view.View.MeasureSpec.EXACTLY),
        android.view.View.MeasureSpec.makeMeasureSpec(h,android.view.View.MeasureSpec.EXACTLY))
      it.layout(0,0,w,h)
    }
  }
  private var model: ModelSurface? = null
  fun setModel(frame:String) {
    if (frame.isEmpty()) {
      model = null
      invalidate()
      return
    }
    clearUniversal()
    val surface = model ?: ModelSurface().also { model = it }
    surface.submit(frame)
  }
  fun setPacket(packet:String) { if(packet.isNotEmpty())clearUniversal(); model=null; renderer.setPacket(packet); invalidate() }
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
    if(universal==null)model?.drawModel(canvas) ?: renderer.draw(canvas,width,height)
  }
}
