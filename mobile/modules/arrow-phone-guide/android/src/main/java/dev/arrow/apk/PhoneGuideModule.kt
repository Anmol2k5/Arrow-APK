package dev.arrow.apk

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import dev.arrow.phone.MainActivity
import dev.arrow.phoneguide.R
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class PhoneGuideModule : Module() {
  private fun inspectorEnabled(): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
      appContext.reactContext?.resources?.getBoolean(R.bool.arrow_settings_inspector_enabled) == true

  private fun requireInspectorActivity(): Activity {
    check(inspectorEnabled()) { "Bluetooth Inspector is not available in this build." }
    val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
    check(!activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()) {
      "Open Arrow to use Bluetooth Inspector."
    }
    return activity
  }

  override fun definition() = ModuleDefinition {
    Name("ArrowPhoneGuide")
    AsyncFunction("open") {
      check(Build.VERSION.SDK_INT >= 33) { "Phone Guide needs Android 13 or later." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      activity.startActivity(Intent(activity, MainActivity::class.java))
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("openDeviceFixture") {
      check(Build.VERSION.SDK_INT >= 33) { "Device Engine Lab needs Android 13 or later." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing) { "Open Arrow to start the lab." }
      activity.startActivity(Intent(activity, DeviceFixtureActivity::class.java))
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("bluetoothInspectorState") { cancelPendingOnReturn: Boolean ->
      val enabled = inspectorEnabled()
      if (!enabled) {
        mapOf("enabled" to false)
      } else {
        val activity = appContext.currentActivity
        val mayShowSnapshot = activity != null && !activity.isFinishing && !activity.isDestroyed &&
          activity.hasWindowFocus()
        // Returning to Arrow ends an incomplete handoff. Preserve a completed
        // sanitized observation, but only expose it while Arrow is focused.
        var inspection = if (mayShowSnapshot || cancelPendingOnReturn) BluetoothSettingsObserver.status() else null
        if (cancelPendingOnReturn && inspection?.get("status") == "pending") {
          BluetoothSettingsObserver.stop()
          inspection = BluetoothSettingsObserver.status()
        }
        mapOf(
          "enabled" to true,
          "connected" to BluetoothSettingsObserver.connected(),
          "inspection" to if (mayShowSnapshot) inspection else null
        )
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("openBluetoothInspectorPermissionSettings") {
      val activity = requireInspectorActivity()
      val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).setPackage("com.android.settings")
      val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
      @Suppress("DEPRECATION")
      val handlers = activity.packageManager.queryIntentActivities(intent, flags)
      val components = handlers.mapNotNull { result ->
        val info = result.activityInfo ?: return@mapNotNull null
        val system = info.applicationInfo.flags and
          (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system || info.packageName != "com.android.settings" || !info.exported || !info.enabled ||
          (!info.permission.isNullOrEmpty() && activity.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        ) {
          return@mapNotNull null
        }
        ComponentName(info.packageName, info.name)
      }.distinct()
      val destination = components.singleOrNull()
        ?: throw IllegalStateException("System Accessibility settings are not available.")
      try {
        BluetoothSettingsObserver.stop()
        activity.startActivity(intent.setComponent(destination))
      } catch (_: ActivityNotFoundException) {
        throw IllegalStateException("System Accessibility settings are not available.")
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("startBluetoothInspection") {
      BluetoothSettingsObserver.begin(requireInspectorActivity())
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("stopBluetoothInspection") {
      if (inspectorEnabled()) BluetoothSettingsObserver.stop()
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
