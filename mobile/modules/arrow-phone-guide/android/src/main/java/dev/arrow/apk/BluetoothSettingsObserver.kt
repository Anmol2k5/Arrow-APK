package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.UUID

/**
 * Read-only, process-local and opt-in. Enabling the service does not start an observation.
 * The foreground Arrow screen can grant one bounded inspection of the Bluetooth page
 * it explicitly opens. No general UI snapshot or action interface exists.
 */
class BluetoothSettingsObserver : AccessibilityService() {
  private val main = Handler(Looper.getMainLooper())
  private val outline = PairingOutline(main)
  private var timeout: Runnable? = null
  private var trackingScreenOff = false
  private val screenOff = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
      if (intent?.action == Intent.ACTION_SCREEN_OFF && service === this@BluetoothSettingsObserver) {
        setStopped("stopped")
      }
    }
  }

  override fun onServiceConnected() {
    if (Build.VERSION.SDK_INT < 33) return
    service = this
    setStopped("idle")
    if (!trackingScreenOff) {
      try {
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        trackingScreenOff = true
      } catch (_: RuntimeException) {
        // There is no observation mode without a usable local lifecycle guard.
        disconnect()
      }
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (service !== this || event == null) return
    // Never leave the previous bounds on screen after a layout or window event.
    outline.clear()
    val grant = pending ?: return
    val now = SystemClock.elapsedRealtime()
    if (now >= grant.deadline) {
      setStopped("timeout")
      return
    }
    if (!deviceAvailable()) {
      setStopped("stopped")
      return
    }
    if (event.packageName?.toString() != SETTINGS_PACKAGE || event.windowId < 0 ||
      event.eventTime < grant.startedAtUptime
    ) return
    // Only a state-change event naming the resolved system Activity (or a known
    // AOSP Bluetooth fragment) may grant a window ID. A generic content event
    // alone does not authorize examining an active window.
    when (event.eventType) {
      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
        val name = event.className?.toString() ?: return
        if (name != grant.component.className && name !in knownBluetoothWindows) {
          if (grant.allowedWindow != null) setStopped("unsupported")
          return
        }
        if (grant.allowedWindow != null && grant.allowedWindow != event.windowId) {
          setStopped("unsupported")
          return
        }
        grant.allowedWindow = event.windowId
      }
      AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> Unit
      else -> return
    }
    if (grant.allowedWindow != event.windowId || grant.scans >= MAX_ATTEMPTS ||
      (grant.scans > 0 && now - grant.lastScan < 120L)
    ) return

    grant.scans++
    grant.lastScan = now
    val inspection = try {
      inspectActiveSettings(event.windowId, grant.deadline)
    } catch (_: RuntimeException) {
      null // Never log raw node/window data, including exception messages.
    } ?: return
    if (pending !== grant || SystemClock.elapsedRealtime() >= grant.deadline || !deviceAvailable()) {
      setStopped("timeout")
      return
    }
    val snapshot = Snapshot(grant.id, inspection.result, SystemClock.elapsedRealtime() + RESULT_MS)
    saved = snapshot
    pending = null
    terminal = "success"
    clearTimer()
    timeout = Runnable {
      if (saved === snapshot) setStopped("stopped")
    }.also { main.postDelayed(it, RESULT_MS) }
    if (grant.highlight) {
      val bounds = BluetoothObservationPolicy.outlineBounds(inspection.result, inspection.viewport) ?: return
      val windowId = event.windowId
      outline.show(this, inspection.display, bounds) {
        saved === snapshot && deviceAvailable() && canHighlight(this) && sameWindow(windowId, inspection)
      }
    }
  }

  override fun onInterrupt() {
    if (service === this) setStopped("stopped")
  }

  override fun onUnbind(intent: Intent?): Boolean {
    disconnect()
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    disconnect()
    super.onDestroy()
  }

  private fun disconnect() {
    outline.clear()
    clearTimer()
    if (trackingScreenOff) {
      trackingScreenOff = false
      try {
        unregisterReceiver(screenOff)
      } catch (_: IllegalArgumentException) {
        // System teardown already removed it.
      }
    }
    if (service !== this) return
    pending = null
    saved = null
    terminal = "stopped"
    service = null
  }

  private fun armTimeout(grant: Grant) {
    clearTimer()
    timeout = Runnable {
      if (pending === grant) setStopped("timeout")
    }.also { main.postDelayed(it, GRANT_MS) }
  }

  private fun clearTimer() {
    timeout?.let(main::removeCallbacks)
    timeout = null
  }

  private fun deviceAvailable(): Boolean =
    getSystemService(PowerManager::class.java)?.isInteractive == true &&
      getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

  private data class Inspection(
    val result: BluetoothObservationPolicy.Result,
    val viewport: BluetoothObservationPolicy.Pixels,
    val display: Display,
    val rotation: Int,
    val size: Point,
  )

  // During the brief outline, check window metadata only. Never fetch more nodes.
  @Suppress("DEPRECATION")
  private fun sameWindow(id: Int, inspection: Inspection): Boolean {
    val display = inspection.display
    if (!display.isValid || display.rotation != inspection.rotation ||
      Point().also(display::getRealSize) != inspection.size) return false
    val current = windows
    return try {
      val window = current.singleOrNull { it.isActive && it.isFocused } ?: return false
      window.id == id && window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
        window.displayId == Display.DEFAULT_DISPLAY &&
        Rect().also(window::getBoundsInScreen).pixels() == inspection.viewport
    } finally {
      current.forEach { it.recycle() }
    }
  }

  @Suppress("DEPRECATION")
  private fun inspectActiveSettings(expectedWindow: Int, deadline: Long): Inspection? {
    if (Build.VERSION.SDK_INT < 33) return null
    // No screen texts are read unless the root and its actual window both pass
    // scope checks. XML packageNames is only an event filter, never our boundary.
    val root = getRootInActiveWindow(0) ?: return null
    return try {
      if (root.packageName?.toString() != SETTINGS_PACKAGE || root.windowId != expectedWindow) return null
      val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
      val window = root.window ?: return null
      val originalRotation = display.rotation
      val originalSize = Point()
      val viewport = try {
        if (window.id != expectedWindow || window.type != AccessibilityWindowInfo.TYPE_APPLICATION ||
          !window.isActive || !window.isFocused || window.displayId != Display.DEFAULT_DISPLAY
        ) return null
        val windowBounds = Rect().also(window::getBoundsInScreen)
        display.getRealSize(originalSize)
        if (!windowBounds.intersect(0, 0, originalSize.x, originalSize.y)) return null
        windowBounds.pixels()
      } finally {
        window.recycle()
      }
      val budget = ScanBudget(minOf(deadline, SystemClock.elapsedRealtime() + MAX_SCAN_MS))
      val filtered = ArrayList<BluetoothObservationPolicy.Element>()
      traverse(root, viewport, budget, 0, null, filtered)
      if (!budget.complete || !deviceAvailable() || display.rotation != originalRotation ||
        Point().also(display::getRealSize) != originalSize
      ) return null
      // Recheck the current root identity before publishing derived hints. No
      // second traversal is made and nothing here is reusable as an actuator.
      val current = getRootInActiveWindow(0) ?: return null
      try {
        if (current.windowId != expectedWindow || current.packageName?.toString() != SETTINGS_PACKAGE) return null
      } finally {
        current.recycle()
      }
      BluetoothObservationPolicy.inspectProjected(filtered)?.let {
        Inspection(it, viewport, display, originalRotation, originalSize)
      }
    } finally {
      root.recycle()
    }
  }

  @Suppress("DEPRECATION")
  private fun traverse(
    node: AccessibilityNodeInfo,
    viewport: BluetoothObservationPolicy.Pixels,
    budget: ScanBudget,
    depth: Int,
    enclosingRow: ClickableRow?,
    out: MutableList<BluetoothObservationPolicy.Element>,
  ) {
    if (!budget.complete) return
    if (depth > MAX_DEPTH || ++budget.seen > MAX_NODES || budget.expired()) {
      budget.complete = false
      return
    }
    if (node.packageName?.toString() != SETTINGS_PACKAGE || node.isPassword || node.isEditable ||
      (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)
    ) return // Exclude the entire protected subtree, before reading labels.

    var rowForChildren = enclosingRow
    if (node.isVisibleToUser && !budget.expired()) {
      val bounds = Rect().also(node::getBoundsInScreen)
      val pixels = bounds.pixels()
      val isRow = depth > 0 && node.isEnabled && node.isClickable &&
        bounds.width() > 0 && bounds.height() > 0 &&
        bounds.height().toLong() * 5 <= viewport.bottom.toLong() - viewport.top
      if (isRow) rowForChildren = ClickableRow(pixels, depth)
      val candidate = BluetoothObservationPolicy.Candidate(
        text = node.text?.takeIf { it.length <= MAX_INPUT_CHARS }?.toString(),
        description = node.contentDescription?.takeIf { it.length <= MAX_INPUT_CHARS }?.toString(),
        resourceId = node.viewIdResourceName?.takeIf { it.length <= MAX_INPUT_CHARS },
        bounds = pixels,
        visible = true,
        enabled = node.isEnabled,
        clickable = node.isClickable,
      )
      // Keep only canonical, clipped output; the input strings never leave this
      // synchronous call and aren't buffered in the session.
      val projected = BluetoothObservationPolicy.project(candidate, viewport)
      if (projected != null) {
        // Preference rows sometimes mark only the parent clickable. Use the
        // nearest small enclosing row for this ONE canonical label, and only
        // as a graphic hint. This is not an action or coordinate dispatch.
        val row = enclosingRow
        val rowHint = if (projected.kind == BluetoothObservationPolicy.Kind.PAIR_NEW_DEVICE &&
          !projected.clickable && projected.enabled && row != null && depth - row.depth <= 3 &&
          row.encloses(pixels)
        ) {
          BluetoothObservationPolicy.project(candidate.copy(bounds = row.bounds, clickable = true), viewport)
        } else null
        out.add(rowHint ?: projected)
      }
    }
    val children = node.childCount
    if (children > MAX_NODES) {
      budget.complete = false
      return
    }
    for (i in 0 until children) {
      if (!budget.complete || budget.expired()) {
        budget.complete = false
        break
      }
      val child = node.getChild(i, 0) ?: continue
      try {
        traverse(child, viewport, budget, depth + 1, rowForChildren, out)
      } finally {
        child.recycle()
      }
    }
  }

  private fun Rect.pixels() = BluetoothObservationPolicy.Pixels(left, top, right, bottom)

  private class ScanBudget(val deadline: Long, var seen: Int = 0, var complete: Boolean = true) {
    fun expired(): Boolean = SystemClock.elapsedRealtime() >= deadline
  }

  private data class ClickableRow(val bounds: BluetoothObservationPolicy.Pixels, val depth: Int) {
    fun encloses(child: BluetoothObservationPolicy.Pixels): Boolean =
      child.left >= bounds.left && child.top >= bounds.top &&
        child.right <= bounds.right && child.bottom <= bounds.bottom
  }

  private data class Grant(
    val id: String,
    val component: ComponentName,
    val deadline: Long,
    val startedAtUptime: Long,
    val highlight: Boolean,
    var allowedWindow: Int? = null,
    var scans: Int = 0,
    var lastScan: Long = 0,
  )

  private data class Snapshot(
    val id: String,
    val result: BluetoothObservationPolicy.Result,
    val expiresAt: Long,
  )

  companion object {
    private const val SETTINGS_PACKAGE = "com.android.settings"
    private const val GRANT_MS = 10_000L
    private const val RESULT_MS = 60_000L
    private const val MAX_ATTEMPTS = 12
    private const val MAX_DEPTH = 18
    private const val MAX_NODES = 180
    private const val MAX_INPUT_CHARS = 128
    private const val MAX_SCAN_MS = 300L
    private val knownBluetoothWindows = setOf(
      "com.android.settings.bluetooth.BluetoothSettings",
      "com.android.settings.connecteddevice.ConnectedDeviceDashboardFragment",
    )

    // All reads and writes run on Android's main thread. No persisted state.
    private var service: BluetoothSettingsObserver? = null
    private var pending: Grant? = null
    private var saved: Snapshot? = null
    private var terminal = "idle"

    fun connected(): Boolean {
      requireMain()
      return Build.VERSION.SDK_INT >= 33 && service != null
    }

    private fun canHighlight(context: Context) =
      ArrowShortcutOverlayService.allowed(context) && !ArrowShortcutOverlayService.running()

    fun begin(activity: Activity, highlight: Boolean = false): String {
      requireMain()
      val live = service ?: throw IllegalStateException("Enable the optional Bluetooth inspector in Android Settings first.")
      check(Build.VERSION.SDK_INT >= 33 && !activity.isDestroyed && !activity.isFinishing &&
        activity.hasWindowFocus() && live.deviceAvailable()) { "Open Arrow in the foreground before starting." }
      check(!highlight || canHighlight(activity)) { "Allow overlays and stop the floating shortcut first." }
      check(pending == null) { "Stop the current inspection before starting again." }
      setStopped("idle")
      val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).setPackage(SETTINGS_PACKAGE)
      @Suppress("DEPRECATION")
      val handles = activity.packageManager.queryIntentActivities(
        intent, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY,
      ).mapNotNull { result ->
        val info = result.activityInfo ?: return@mapNotNull null
        val system = info.applicationInfo.flags and
          (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system || info.packageName != SETTINGS_PACKAGE || !info.exported || !info.enabled ||
          (!info.permission.isNullOrEmpty() &&
            activity.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        ) return@mapNotNull null
        ComponentName(info.packageName, info.name)
      }.distinct()
      val component = handles.singleOrNull()
        ?: throw IllegalStateException("A unique supported system Bluetooth page was not available.")
      val grant = Grant(
        UUID.randomUUID().toString(), component, SystemClock.elapsedRealtime() + GRANT_MS,
        SystemClock.uptimeMillis(), highlight,
      )
      pending = grant
      terminal = "pending"
      live.armTimeout(grant)
      try {
        activity.startActivity(intent.setComponent(component))
      } catch (_: RuntimeException) {
        setStopped("unsupported")
        throw IllegalStateException("The system Bluetooth page could not be opened.")
      }
      return grant.id
    }

    fun status(): Map<String, Any?> {
      requireMain()
      val now = SystemClock.elapsedRealtime()
      val grant = pending
      if (grant != null && now >= grant.deadline) setStopped("timeout")
      val snapshot = saved
      if (snapshot != null && (now >= snapshot.expiresAt || service?.deviceAvailable() != true)) {
        setStopped("stopped")
      }
      val ready = saved
      if (ready == null) return mapOf("status" to terminal, "observationId" to pending?.id)
      return mapOf(
        "status" to "success",
        "observationId" to ready.id,
        "targetLabel" to ready.result.pairNewDevice?.kind?.label,
        "elements" to ready.result.elements.map { item ->
          mapOf(
            "kind" to item.kind.id,
            "label" to item.kind.label,
            "clickable" to item.clickable,
            "enabled" to item.enabled,
            "bounds" to mapOf(
              "left" to item.bounds.left,
              "top" to item.bounds.top,
              "right" to item.bounds.right,
              "bottom" to item.bounds.bottom,
            ),
          )
        },
      )
    }

    // Consume only the observation this workflow requested. Never expose raw UI.
    fun finishPairingCheck(id: String, verify: Boolean): String? {
      requireMain()
      status() // expire old grants and locked-screen results first
      if (pending?.id != id && saved?.id != id) return null
      val result = saved?.result
      stop()
      return if (verify && result != null) BluetoothObservationPolicy.pairingPosition(result) else null
    }

    fun stop() {
      requireMain()
      setStopped("stopped")
    }

    private fun setStopped(reason: String) {
      pending = null
      saved = null
      terminal = reason
      service?.outline?.clear()
      service?.clearTimer()
    }

    private fun requireMain() =
      check(Looper.myLooper() == Looper.getMainLooper()) { "Inspector must run on the main queue." }
  }
}
