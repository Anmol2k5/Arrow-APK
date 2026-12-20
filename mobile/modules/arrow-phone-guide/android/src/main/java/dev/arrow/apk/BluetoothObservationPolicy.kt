package dev.arrow.apk

import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Read-only projection for a narrowly scoped, native Bluetooth Settings inspection.
 *
 * The caller must authenticate the system activity, live window and one-shot consent.
 * Labels are untrusted evidence, never authority. No raw strings/resource names are
 * kept after [project]. This policy cannot choose or execute any Android action.
 */
internal object BluetoothObservationPolicy {
  enum class Kind(val id: String, val label: String) {
    BLUETOOTH("bluetooth", "Bluetooth"),
    PAIR_NEW_DEVICE("pair_new_device", "Pair new device"),
    CONNECTED_DEVICES("connected_devices", "Connected devices"),
  }

  data class Pixels(val left: Int, val top: Int, val right: Int, val bottom: Int)
  data class Normalized(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun valid() = left >= 0.0 && top >= 0.0 && right <= 1.0 && bottom <= 1.0
      && left < right && top < bottom
  }

  data class Candidate(
    val text: String? = null,
    val description: String? = null,
    val resourceId: String? = null,
    val bounds: Pixels,
    val visible: Boolean,
    val enabled: Boolean,
    val clickable: Boolean,
    val sensitive: Boolean = false,
    val editable: Boolean = false,
    val password: Boolean = false,
  )

  data class Element(
    val kind: Kind,
    val bounds: Normalized,
    val enabled: Boolean,
    val clickable: Boolean,
  )

  data class Result(val elements: List<Element>, val pairNewDevice: Element?)

  fun outlineBounds(result: Result, viewport: Pixels): Pixels? {
    val pair = result.pairNewDevice ?: return null
    if (!pair.clickable || pairingPosition(result) == null) return null
    if (viewport.left < 0 || viewport.top < 0 || viewport.right <= viewport.left || viewport.bottom <= viewport.top) return null
    val width = viewport.right - viewport.left
    val height = viewport.bottom - viewport.top
    val b = pair.bounds
    val rect = Pixels(
      viewport.left + (width * b.left).roundToInt(), viewport.top + (height * b.top).roundToInt(),
      viewport.left + (width * b.right).roundToInt(), viewport.top + (height * b.bottom).roundToInt(),
    )
    // A row must be compact and fit wholly inside the inspected window.
    return rect.takeIf { it.right > it.left && it.bottom > it.top && (it.bottom - it.top) * 5L <= height }
  }

  fun pairingPosition(result: Result): String? {
    val match = result.elements.singleOrNull { it.kind == Kind.PAIR_NEW_DEVICE } ?: return null
    if (match != result.pairNewDevice || !match.enabled || !match.bounds.valid()) return null
    val center = (match.bounds.top + match.bounds.bottom) / 2
    return when {
      center < 1.0 / 3 -> "top"
      center < 2.0 / 3 -> "middle"
      else -> "bottom"
    }
  }

  private val aliases = mapOf(
    "bluetooth" to Kind.BLUETOOTH,
    "ब्लूटूथ" to Kind.BLUETOOTH,
    "pair new device" to Kind.PAIR_NEW_DEVICE,
    "नया डिवाइस जोड़ें" to Kind.PAIR_NEW_DEVICE,
    "नया डिवाइस पेयर करें" to Kind.PAIR_NEW_DEVICE,
    "नए डिवाइस को पेयर करें" to Kind.PAIR_NEW_DEVICE,
    "connected devices" to Kind.CONNECTED_DEVICES,
    "कनेक्ट किए गए डिवाइस" to Kind.CONNECTED_DEVICES,
    "कनेक्टेड डिवाइस" to Kind.CONNECTED_DEVICES,
  ).mapKeys { (key, _) -> Normalizer.normalize(key, Normalizer.Form.NFC) }

  // Native Settings may report generic android:id/title; do not expose raw resource
  // IDs, and never promote an element on the strength of a resource ID alone.
  private val semanticIds = mapOf(
    "com.android.settings:id/bluetooth" to Kind.BLUETOOTH,
    "com.android.settings:id/pair_new_device" to Kind.PAIR_NEW_DEVICE,
    "com.android.settings:id/connected_devices" to Kind.CONNECTED_DEVICES,
  )

  private val whitespace = Regex(" +")

  private fun lookup(raw: String?): Kind? {
    if (raw == null || raw.length !in 1..80 ||
      raw.any { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }) return null
    val text = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFC)
      .replace(whitespace, " ")
    return aliases[text]
  }

  private fun projection(bounds: Pixels, viewport: Pixels): Normalized? {
    val width = viewport.right.toLong() - viewport.left
    val height = viewport.bottom.toLong() - viewport.top
    if (width <= 0L || height <= 0L) return null
    val left = maxOf(bounds.left, viewport.left)
    val top = maxOf(bounds.top, viewport.top)
    val right = minOf(bounds.right, viewport.right)
    val bottom = minOf(bounds.bottom, viewport.bottom)
    if (left >= right || top >= bottom) return null
    return Normalized(
      (left.toLong() - viewport.left).toDouble() / width,
      (top.toLong() - viewport.top).toDouble() / height,
      (right.toLong() - viewport.left).toDouble() / width,
      (bottom.toLong() - viewport.top).toDouble() / height,
    )
  }

  /** Use at each visited native node so the caller stores at most canonical metadata. */
  fun project(candidate: Candidate, viewport: Pixels): Element? {
    if (!candidate.visible || candidate.sensitive || candidate.editable || candidate.password) return null
    val text = lookup(candidate.text)
    val description = lookup(candidate.description)
    if (!candidate.text.isNullOrBlank() && text == null) return null
    if (text != null && description != null && text != description) return null
    val kind = text ?: description ?: return null
    val claimedId = semanticIds[candidate.resourceId]
    if (claimedId != null && claimedId != kind) return null
    val bounds = projection(candidate.bounds, viewport) ?: return null
    return Element(kind, bounds, candidate.enabled, candidate.clickable)
  }

  fun inspect(candidates: Iterable<Candidate>, viewport: Pixels): Result? {
    val projected = ArrayList<Element>()
    for ((index, candidate) in candidates.withIndex()) {
      if (index >= 384) return null
      project(candidate, viewport)?.let(projected::add)
    }
    return inspectProjected(projected)
  }

  /** Reject ambiguous targets even if one happens to look closer or more clickable. */
  fun inspectProjected(elements: Iterable<Element>): Result? {
    val seen = LinkedHashMap<Pair<Kind, Normalized>, Element>()
    for ((index, element) in elements.withIndex()) {
      if (index >= 48 || !element.bounds.valid()) return null
      val key = element.kind to element.bounds
      val prior = seen[key]
      // If two observations of a semantic region disagree on enabled state, fail closed.
      seen[key] = if (prior == null) element else element.copy(
        enabled = prior.enabled && element.enabled,
        clickable = prior.clickable || element.clickable,
      )
    }
    val unique = seen.values.toList()
    val anchor = unique.any {
      (it.kind == Kind.BLUETOOTH || it.kind == Kind.CONNECTED_DEVICES) && it.enabled && !it.clickable
    }
    if (!anchor) return null
    val pairs = unique.filter { it.kind == Kind.PAIR_NEW_DEVICE }
    if (pairs.isEmpty() || pairs.any { p ->
      unique.any { anchor -> anchor.kind != Kind.PAIR_NEW_DEVICE && anchor.bounds == p.bounds }
    }) return null
    val pair = pairs.singleOrNull()?.takeIf { it.enabled }
    return Result(java.util.Collections.unmodifiableList(unique), pair)
  }
}
