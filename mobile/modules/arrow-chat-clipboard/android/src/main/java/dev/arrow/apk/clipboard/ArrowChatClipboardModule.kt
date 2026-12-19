package dev.arrow.apk.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/** Writes only the plain text explicitly chosen by the foreground user. No clipboard reads. */
class ArrowChatClipboardModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("ArrowChatClipboard")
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
