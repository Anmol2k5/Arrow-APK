package dev.arrow.apk.clipboard

import android.app.Activity
import android.net.Uri
import android.app.KeyguardManager
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/** Writes only the plain text explicitly chosen by the foreground user. No clipboard reads. */
class ArrowChatClipboardModule : Module() {
  private val textSelections=LocalTextSelection()
  private lateinit var textPicker: AppContextActivityResultLauncher<String, Uri?>
  private fun owner(): Activity {
    val a=checkNotNull(appContext.currentActivity)
    check(a.hasWindowFocus() && !a.isDestroyed && !a.isFinishing && a.getSystemService(KeyguardManager::class.java)?.isDeviceLocked==false) {
      "Return to Arrow before selecting text."
    }
    return a
  }
  override fun definition() = ModuleDefinition {
    Name("ArrowChatClipboard")
    RegisterActivityContracts { textPicker=registerForActivityResult(LocalTextContract()) }
    OnDestroy { textSelections.cancelAll() }
    AsyncFunction("chooseTextAttachment") Coroutine { ->
      val activity=withContext(Dispatchers.Main.immediate){owner()}
      val generation=textSelections.begin()
      try {
        val result=withContext(Dispatchers.Main.immediate){textPicker.launch("local-text")}
        // The picker briefly owns focus. Do not read file bytes on return; a new foreground tap is required.
        if (appContext.currentActivity!==activity || activity.isDestroyed || activity.isFinishing) null
        else textSelections.stage(activity,generation,result)
      } finally {textSelections.ended()}
    }
    AsyncFunction("reviewTextAttachment") Coroutine { key:String ->
      val a=withContext(Dispatchers.Main.immediate){owner()}
      val text=withContext(Dispatchers.IO){textSelections.review(a,key)}
      withContext(Dispatchers.Main.immediate){check(owner()===a)}
      text
    }
    AsyncFunction("discardTextAttachment") { key:String -> textSelections.discard(key) }
    AsyncFunction("openReadingCard") { text: String ->
      ArrowReadingCardActivity.openFrom(appContext.currentActivity, text)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("copyPlainText") { text: String ->
      require(text.isNotBlank() && text.length <= 16_000) { "Invalid text length." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing) { "Arrow is not in the foreground." }
      val service = checkNotNull(activity.getSystemService(ClipboardManager::class.java))
      val clip = ClipData.newPlainText("Arrow", text)
      // Android 13+ hides the clipboard preview for sensitive content. The
      // constant's literal also works on OS versions predating its SDK field.
      clip.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
      }
      service.setPrimaryClip(clip)
    }.runOnQueue(Queues.MAIN)
  }
}
