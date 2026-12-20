package dev.arrow.localmodel

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

/** User-initiated, text-only local inference. No screen, recorder, provider or app-action authority. */
class ArrowLocalModelModule : Module() {
  private data class Run(
    val id: String, val activity: Activity, val job: Job,
    val observer: ViewTreeObserver, val focus: ViewTreeObserver.OnWindowFocusChangeListener
  )

  private val main = Handler(Looper.getMainLooper())
  private var run: Run? = null

  private fun stopForLifecycle() {
    if (Looper.myLooper() == Looper.getMainLooper()) clear(cancel = true)
    else main.post { clear(cancel = true) }
  }

  private fun clear(expected: Run? = run, cancel: Boolean = false) {
    if (expected == null || run !== expected) return
    run = null
    if (expected.observer.isAlive) expected.observer.removeOnWindowFocusChangeListener(expected.focus)
    if (cancel) expected.job.cancel()
  }

  private fun foreground(): Activity {
    val activity = checkNotNull(appContext.currentActivity) { "Open Arrow to use the on-device model." }
    check(activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed) {
      "Open Arrow to use the on-device model."
    }
    return activity
  }

  override fun definition() = ModuleDefinition {
    Name("ArrowLocalModel")
    Events("onLocalText")
    AsyncFunction("getLocalStatus") Coroutine { ->
      withContext(Dispatchers.Main.immediate) {
        foreground()
        try {
          withTimeout(3_000L) { LocalNano.status() }
        } catch (_: Exception) {
          "unavailable"
        }
      }
    }
    AsyncFunction("cancelLocalText") { id: String ->
      val current = run
      if (current?.id == id) clear(current, cancel = true)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("generateLocalText") Coroutine { id: String, prompt: String ->
      withContext(Dispatchers.Main.immediate) {
        val text = prompt.trim()
        require(id.matches(Regex("[a-zA-Z0-9-]{8,80}")) && text.isNotEmpty() && text.length <= 900 &&
          text.all { it >= ' ' || it == '\n' || it == '\t' }) { "Enter up to 900 characters of text." }
        val activity = foreground()
        check(run == null) { "Stop the current local response first." }
        val observer = activity.window.decorView.viewTreeObserver
        check(observer.isAlive) { "Open Arrow to use the on-device model." }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
          if (!focused && run?.id == id) clear(cancel = true)
        }
        val op = Run(id, activity, checkNotNull(coroutineContext[Job]), observer, focus)
        run = op
        observer.addOnWindowFocusChangeListener(focus)
        val result = StringBuilder()
        try {
          withTimeout(25_000L) {
            LocalNano.stream(text) { delta ->
              withContext(Dispatchers.Main.immediate) {
                if (run !== op || foreground() !== op.activity) throw CancellationException("Local inference stopped.")
                if (delta.isNotEmpty()) {
                  check(result.length + delta.length <= 4_000) { "Local response was too long." }
                  result.append(delta)
                  sendEvent("onLocalText", mapOf("id" to id, "text" to delta))
                }
              }
            }
          }
          check(result.isNotBlank() && foreground() === op.activity && run === op)
          true
        } catch (failure: CancellationException) {
          throw failure
        } catch (_: Exception) {
          throw IllegalStateException("The on-device model couldn’t finish. No relay was used.")
        } finally {
          withContext(NonCancellable + Dispatchers.Main.immediate) { clear(op) }
        }
      }
    }
    OnActivityEntersBackground { stopForLifecycle() }
    OnActivityDestroys { stopForLifecycle() }
    OnDestroy { stopForLifecycle() }
  }
}
