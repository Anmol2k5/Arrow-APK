package dev.arrow.apk

import android.content.Intent
import android.os.Build
import dev.arrow.phone.MainActivity
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class PhoneGuideModule : Module() {
  override fun definition() = ModuleDefinition {
    Name("ArrowPhoneGuide")
    AsyncFunction("open") {
      check(Build.VERSION.SDK_INT >= 33) { "Phone Guide needs Android 13 or later." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      activity.startActivity(Intent(activity, MainActivity::class.java))
    }.runOnQueue(Queues.MAIN)
  }
}
