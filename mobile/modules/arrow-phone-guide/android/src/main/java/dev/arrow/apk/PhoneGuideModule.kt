package dev.arrow.apk

import android.content.ComponentName
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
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

    // Only these user-facing system screens can be opened through this bridge.
    // No extras, URI strings, explicit components or arbitrary intent actions.
    AsyncFunction("openApprovedSetting") { target: String ->
      val action = when (target) {
        "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        "display" -> Settings.ACTION_DISPLAY_SETTINGS
        "battery-saver" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
        "wifi" -> Settings.ACTION_WIFI_SETTINGS
        else -> throw IllegalArgumentException("This Android setting is not supported.")
      }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing) { "Open the Arrow app to continue." }
      val intent = Intent(action)
      // Do not use an implicit launch or system chooser: a non-system app
      // registering the same action must not become the Settings handoff.
      val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
      @Suppress("DEPRECATION")
      val handlers = activity.packageManager.queryIntentActivities(intent, flags)
      val components = handlers.mapNotNull { result ->
        val info = result.activityInfo ?: return@mapNotNull null
        val system = info.applicationInfo.flags and
          (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system || !info.exported || !info.enabled) return@mapNotNull null
        ComponentName(info.packageName, info.name)
      }.distinct()
      val destination = components.singleOrNull()
        ?: throw IllegalStateException("A unique system Settings page is not available.")
      try {
        activity.startActivity(intent.setComponent(destination))
      } catch (_: ActivityNotFoundException) {
        throw IllegalStateException("This setting is not available on this Android device.")
      }
    }.runOnQueue(Queues.MAIN)
  }
}
