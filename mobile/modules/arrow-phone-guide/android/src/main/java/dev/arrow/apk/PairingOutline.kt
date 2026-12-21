package dev.arrow.apk

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import kotlin.math.roundToInt

/** A passive outline for one verified control. No input handlers or saved view data. */
internal class PairingOutline(private val main: Handler) {
  private var remove: (() -> Unit)? = null
  fun clear() {
    val previous = remove
    remove = null
    previous?.invoke()
  }

  fun show(context: Context, display: Display, bounds: BluetoothObservationPolicy.Pixels, pointer:Boolean=false, stillCurrent: () -> Boolean) {
    clear()
    try {
      if (!stillCurrent()) return
      val ui = context.createWindowContext(display, LayoutParams.TYPE_APPLICATION_OVERLAY, null)
      val manager = ui.getSystemService(WindowManager::class.java) ?: return
      val density = ui.resources.displayMetrics.density
      val view = object: View(ui) {
        val ink=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color=Color.CYAN }
        override fun onDraw(canvas:android.graphics.Canvas){
          if(!pointer)return
          val phase=((SystemClock.elapsedRealtime()-started)%1000L)/1000f
          val x=width*0.5f
          val y=height*0.5f
          val radius=minOf(width,height)*0.4f
          ink.style=android.graphics.Paint.Style.FILL
          canvas.drawCircle(x,y,minOf(radius,5*density),ink)
          ink.style=android.graphics.Paint.Style.STROKE
          ink.strokeWidth=2*density
          canvas.drawCircle(x,y,minOf(radius,(7+12*phase)*density),ink)
          postInvalidateDelayed(40)
        }
        val started=SystemClock.elapsedRealtime()
      }.apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        background = GradientDrawable().apply {
          setColor(Color.TRANSPARENT)
          cornerRadius = 10f * density
          setStroke((4f * density).roundToInt(), Color.rgb(20, 166, 149))
        }
      }
      val params = LayoutParams(
        bounds.right - bounds.left, bounds.bottom - bounds.top, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        setFitInsetsTypes(0)
        x = bounds.left
        y = bounds.top
        alpha = 0.65f
      }
      val deadline = SystemClock.elapsedRealtime() + 3000L
      val location = IntArray(2)
      val check = object : Runnable {
        override fun run() {
          val now = SystemClock.elapsedRealtime()
          val valid = try {
            view.getLocationOnScreen(location)
            now < deadline && view.isAttachedToWindow && view.width == params.width &&
              view.height == params.height && location[0] == params.x && location[1] == params.y && stillCurrent()
          } catch (_: RuntimeException) { false }
          if (valid) main.postDelayed(this, minOf(120L, deadline - now)) else clear()
        }
      }
      manager.addView(view, params)
      remove = {
        main.removeCallbacks(check)
        view.visibility = View.GONE
        try { manager.removeViewImmediate(view) } catch (_: RuntimeException) { /* already detached */ }
      }
      main.postDelayed(check, 120L)
    } catch (_: RuntimeException) {
      // Android may deny or suppress overlays. Never retry or switch window types.
      clear()
    }
  }
}
