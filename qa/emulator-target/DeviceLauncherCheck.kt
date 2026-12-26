package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Compiled only into the disposable x86 test app. A Java instrumentation runner invokes this
 * one Android-typed method. R8 can rename every production Kotlin callback/class normally.
 * Only UI tests act on the synthetic calculator. No production test bridge or service is added.
 */
object DeviceLauncherCheck {
    private const val fixture = "dev.arrow.practice.calculator"
    private const val session = "synthetic-native-review"

    private fun requireStep(ok: Boolean, code: String) {
        if (!ok) throw AssertionError("DEVICE_LAUNCHER_" + code)
    }

    private fun waitUntil(ms: Long, check: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        do {
            if (check()) return true
            SystemClock.sleep(60)
        } while (SystemClock.elapsedRealtime() < end)
        return false
    }

    private fun <T> main(inst: Instrumentation, fn: () -> T): T {
        val op = FutureTask(Callable { fn() })
        inst.runOnMainSync(op)
        return op.get(2, TimeUnit.SECONDS)
    }

    private fun foreground(ui: UiAutomation, pkg: String): Boolean =
        ui.rootInActiveWindow?.packageName?.toString() == pkg

    private fun confirmButton(n: AccessibilityNodeInfo?, pkg: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 16 || n.packageName?.toString() != pkg) return null
        // Android's allCaps style can also expose uppercase text on the accessibility node.
        if (n.isVisibleToUser && n.isEnabled && n.isClickable &&
            n.text?.toString()?.equals("Continue", ignoreCase = true) == true &&
            n.className?.toString() == "android.widget.Button") return n
        for (i in 0 until n.childCount) {
            confirmButton(n.getChild(i), pkg, depth + 1)?.let { return it }
        }
        return null
    }

    @JvmStatic fun run(inst: Instrumentation, arrow: Activity) {
        val ui = inst.uiAutomation
        val pkg = arrow.packageName
        requireStep(pkg == "com.arrowcompanion.apk", "TARGET_PACKAGE")
        requireStep(waitUntil(5000) { main(inst) { arrow.hasWindowFocus() } }, "INITIAL_FOCUS")
        val tools = DeviceAppTools(arrow, { setOf(fixture) }, { it == session })
        val app = tools.discover("Arrow Practice Calculator").singleOrNull()
        requireStep(app?.packageName == fixture, "DISCOVERY")
        val spoken = "Open Arrow Practice Calculator"
        val voiceTarget = checkNotNull(DeviceVoiceLaunch.resolve(arrow, spoken))
        requireStep(voiceTarget.app == app, "VOICE_DISCOVERY")
        val review = DeviceVoiceLaunch.Review(voiceTarget)
        val intent = checkNotNull(review.consume(DeviceVoiceLaunch.resolve(arrow, spoken)))
        requireStep(intent.component?.flattenToString() == voiceTarget.app.component &&
            intent.action == android.content.Intent.ACTION_MAIN &&
            intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER) && intent.data == null &&
            intent.extras == null, "VOICE_INTENT")
        requireStep(review.consume(voiceTarget) == null && waitUntil(2000) { foreground(ui, pkg) }, "VOICE_SINGLE_USE")
        val args = mapOf("component" to checkNotNull(app).component)
        val req = DeviceActionRequest(sessionId = session, actionId = "real-launch",
            targetPackage = fixture, type = DeviceActionType.OPEN_APP, observationId = null, arguments = args)
        requireStep(tools.prepare(req)?.component == app.component, "PREVIEW")
        requireStep(tools.prepare(req.copy(sessionId = "expired")) == null, "REJECT_EXPIRED")
        requireStep(tools.prepare(req.copy(arguments = mapOf("component" to "$fixture/bad.Target"))) == null, "REJECT_COMPONENT")
        requireStep(tools.prepare(req.copy(targetPackage = "com.android.settings", arguments = emptyMap())) == null, "REJECT_PACKAGE")
        val receipt = AtomicReference<DeviceActionResult?>()
        main(inst) { tools.reviewAndLaunch(req, receipt::set) }
        requireStep(receipt.get() == null && !foreground(ui, fixture), "NO_EARLY_LAUNCH")
        main(inst) { tools.cancel() }
        requireStep(waitUntil(3500) { receipt.get()?.status == DeviceStatus.CANCELLED }, "CANCEL_RECEIPT")
        requireStep(!foreground(ui, fixture), "CANCEL_LAUNCHED")
        requireStep(waitUntil(5000) { main(inst) { arrow.hasWindowFocus() } }, "RETURN_FOCUS")
        receipt.set(null)
        main(inst) { DeviceIntentReview.review(arrow, "OPEN_APP", fixture, args, receipt::set) }
        // Inspect only the intended Arrow review, never click a positive button in an unrelated app.
        var target: AccessibilityNodeInfo? = null
        requireStep(waitUntil(6000) {
            val root = ui.rootInActiveWindow
            val title = root?.findAccessibilityNodeInfosByText("Open application").orEmpty()
                .any { it.isVisibleToUser && it.text?.toString() == "Open application" }
            val destination = root?.findAccessibilityNodeInfosByText(fixture).orEmpty()
                .any { it.isVisibleToUser && it.text?.contains(app.component) == true }
            if (title && destination) target = confirmButton(root, pkg)
            target != null
        }, "CONFIRMATION_SURFACE")
        requireStep(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true, "CONFIRMATION_CLICK")
        // Separate a rejected/expired review from an accepted intent that never reached the fixture.
        // Report only enum values, never the activity title, destination or user data.
        requireStep(waitUntil(2500) { receipt.get() != null }, "HANDOFF_RECEIPT")
        val result = checkNotNull(receipt.get())
        requireStep(result.status == DeviceStatus.EXECUTED_UNVERIFIED && result.executed,
            "HANDOFF_" + result.status.name)
        requireStep(waitUntil(6000) { foreground(ui, fixture) }, "LAUNCHED_PACKAGE")
        requireStep(ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK), "BACK_DISPATCH")
        requireStep(waitUntil(5000) { foreground(ui, pkg) }, "BACK_FOREGROUND")
        inst.waitForIdleSync()
    }
}
