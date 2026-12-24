package dev.arrow.apk

import dev.arrow.apk.BluetoothObservationPolicy.Pixels
import kotlin.math.hypot

/** Display-only geometry. No labels, captured pixels or execution coordinates leave this renderer. */
internal class AgentPointerMotion private constructor(
    val target: Pixels, val viewport: Pixels, val cue: Cue, val origin: Point,
    val arrival: Point, val destination: Point, val travelMs: Long, val motion: Boolean,
) {
    enum class Cue { LOOK, TAP, TYPE, UP, DOWN, LEFT, RIGHT }
    data class Point(val x: Float, val y: Float)
    data class Scope(val display: Int, val rotation: Int, val window: Int)
    data class Last(val scope: Scope, val point: Point, val timestamp: Long)

    val durationMs = if (motion) travelMs + when (cue) {
        Cue.LOOK -> 0L
        Cue.TYPE -> 750L
        else -> 900L
    } else 0L

    // Cubic easing with zero velocity at each end. A curved entry stays inside
    // the axis-aligned box between anchors, even when a target touches an edge.
    fun position(elapsed: Long): Point {
        if (!motion || elapsed >= durationMs) return destination
        if (elapsed <= 0L) return origin
        if (elapsed < travelMs) {
            val u = ease(elapsed.toFloat() / travelMs)
            return Point(origin.x + (arrival.x-origin.x)*u*(2-u),
                origin.y + (arrival.y-origin.y)*u*u)
        }
        val u = ease((elapsed-travelMs)/900f)
        return Point(arrival.x + (destination.x-arrival.x)*u,
            arrival.y + (destination.y-arrival.y)*u)
    }

    private fun ease(t: Float) = t*t*(3f-2f*t)

    companion object {
        const val REUSE_MS = 8_000L
        fun create(target: Pixels, width: Int, height: Int, dp: Float, verb: String,
                   motion: Boolean, scope: Scope, now: Long, last: Last?): AgentPointerMotion? {
            if (target.left < 0 || target.top < 0 || target.right > width || target.bottom > height ||
                target.right <= target.left || target.bottom <= target.top ||
                !dp.isFinite() || dp <= 0f) return null
            val w = (target.right-target.left).toFloat()
            val h = (target.bottom-target.top).toFloat()
            val midX = target.left + w/2
            val midY = target.top + h/2
            val cue = when (verb) {
                "tap" -> Cue.TAP
                "type" -> Cue.TYPE
                "forward" -> Cue.UP // movement of a finger, not the list position
                "backward" -> Cue.DOWN
                "left" -> Cue.LEFT
                "right" -> Cue.RIGHT
                else -> Cue.LOOK
            }
            val dx = minOf(w*.31f,76*dp) * when (cue) {
                Cue.LEFT -> -1
                Cue.RIGHT -> 1
                else -> 0
            }
            val dy = minOf(h*.31f,76*dp) * when (cue) {
                Cue.UP -> -1
                Cue.DOWN -> 1
                else -> 0
            }
            val x = if (cue==Cue.TYPE) target.left + minOf(w/2,20*dp) else midX
            val arrival = Point(x-dx,midY-dy)
            val destination = Point(x+dx,midY+dy)
            val anchor = last?.takeIf {
                motion && scope.window>=0 && it.scope==scope && now-it.timestamp in 0..REUSE_MS &&
                    it.point.x>=0 && it.point.x<width && it.point.y>=0 && it.point.y<height
            }?.point
            val origin = if (!motion) destination else anchor ?: Point(
                if (midX>width/2f) maxOf(0f,x-44*dp) else minOf(width-1f,x+44*dp),
                if (midY>height/2f) maxOf(0f,midY-28*dp) else minOf(height-1f,midY+28*dp))
            val pad = (24*dp).toInt()
            val viewport = Pixels(
                maxOf(0,minOf(target.left,origin.x.toInt())-pad),
                maxOf(0,minOf(target.top,origin.y.toInt())-pad),
                minOf(width,maxOf(target.right,origin.x.toInt())+pad),
                minOf(height,maxOf(target.bottom,origin.y.toInt())+pad))
            val distance = hypot(arrival.x-origin.x,arrival.y-origin.y)/dp
            val travel = if (motion) (220 + distance*.34f).toLong().coerceAtMost(540) else 0
            return AgentPointerMotion(target,viewport,cue,origin,arrival,destination,travel,motion)
        }
    }
}
