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
      Prop("cursorMs") { view: ArrowDrawingBoardView, value: Double -> view.setCursor(value) }
    }
  }
}

/** A passive canvas. It receives no URLs, Intents, expressions or gesture callbacks. */
class ArrowDrawingBoardView(context: Context, appContext: AppContext) : ExpoView(context, appContext) {
  private val renderer = SketchRenderer()
  init { setWillNotDraw(false) }
  fun setPacket(packet:String) { renderer.setPacket(packet); invalidate() }
  fun setCursor(ms:Double) { renderer.setCursor(ms); invalidate() }
  override fun onDraw(canvas:Canvas) {
    super.onDraw(canvas)
    renderer.draw(canvas,width,height)
  }
}
