package dev.arrow.apk

/** Local-only state engine. There is no interpreter for strings, model responses, or external input. */
internal class FixtureEngine {
  enum class Screen { START, DETAIL }
  enum class Action(val from: Screen, val to: Screen, val label: String) {
    OPEN_DETAIL(Screen.START, Screen.DETAIL, "Open fixture details"),
    RETURN(Screen.DETAIL, Screen.START, "Return to fixture start"),
  }
  enum class Mode { GUIDE, APPROVE }
  enum class Role { HEADING, BUTTON, TEXT, INPUT }

  data class Bounds(val l: Int, val t: Int, val r: Int, val b: Int) {
    fun intersects(other: Bounds) = maxOf(l, other.l) < minOf(r, other.r) && maxOf(t, other.t) < minOf(b, other.b)
    fun relativeTo(viewport: Bounds): Mark? {
      val width = viewport.r.toLong() - viewport.l
      val height = viewport.b.toLong() - viewport.t
      if (width <= 0 || height <= 0 || !intersects(viewport)) return null
      return Mark(
        (maxOf(l, viewport.l).toLong() - viewport.l).toDouble() / width,
        (maxOf(t, viewport.t).toLong() - viewport.t).toDouble() / height,
        (minOf(r, viewport.r).toLong() - viewport.l).toDouble() / width,
        (minOf(b, viewport.b).toLong() - viewport.t).toDouble() / height,
      )
    }
  }

  data class Mark(val l: Double, val t: Double, val r: Double, val b: Double)

  /** slot is assigned by the fixture, never by a model or screen text. */
  data class Visible(
    val slot: Int,
    val role: Role,
    val publicText: String?,
    val bounds: Bounds,
    val sensitive: Boolean,
    val action: Action? = null,
  )

  data class Node(
    val id: String,
    val slot: Int,
    val role: Role,
    val safeText: String?,
    val mark: Mark,
    val action: Action?,
  )
  data class Frame(val epoch: Long, val screen: Screen, val nodes: List<Node>)
  class Preview internal constructor(val epoch: Long, val nodeId: String, val action: Action, val serial: Long)
  class Approved internal constructor(val epoch: Long, val nodeId: String, val action: Action, val serial: Long)
  enum class Result { VERIFIED, FAILED, STALE }

  private var epoch = 0L
  private var serial = 0L
  private var pending: Preview? = null
  private var running: Approved? = null
  private var transitionObserved = false
  private var observed: Frame? = null
  private var observedViewport: Bounds? = null
  var mode = Mode.GUIDE
    private set
  var stopped = false
    private set

  val frame get() = observed

  fun invalidate() {
    epoch++
    observed = null
    observedViewport = null
    pending = null
    running = null
    transitionObserved = false
  }

  fun selectMode(value: Mode) {
    stop()
    mode = value
    stopped = false
  }

  fun stop() {
    invalidate()
    stopped = true
  }

  fun observe(screen: Screen, viewport: Bounds, input: List<Visible>): Frame? {
    if (stopped || input.size > 32 || input.map(Visible::slot).distinct().size != input.size
      || !viewport.intersects(viewport) || input.any { it.slot !in 1..32 }) {
      invalidate()
      return null
    }
    val nodes = input.mapNotNull {
      val mark = it.bounds.relativeTo(viewport) ?: return@mapNotNull null
      // Sensitive controls are excluded entirely, including invented action metadata.
      if (it.sensitive || it.role == Role.INPUT) return@mapNotNull null
      val safe = it.publicText?.take(160)?.filterNot(Char::isISOControl)
      val action = it.action?.takeIf { action -> action.from == screen && it.role == Role.BUTTON }
      Node(nodeId(epoch, it.slot), it.slot, it.role, safe, mark, action)
    }
    val candidate = Frame(epoch, screen, java.util.Collections.unmodifiableList(nodes))
    if (candidate == observed && observedViewport == viewport) return checkNotNull(observed)
    if (running != null && transitionObserved && screen == running?.action?.to && observedViewport == viewport) {
      // The fixture already reported a successful native click dispatch for this epoch.
      // Keep the outstanding verification through exactly this expected scene change.
      observed = candidate
      observedViewport = viewport
      return candidate
    }
    invalidate()
    observed = candidate.copy(epoch=epoch,nodes=java.util.Collections.unmodifiableList(nodes.map { it.copy(id=nodeId(epoch,it.slot)) }))
    observedViewport = viewport
    return observed
  }

  fun guide(frameEpoch: Long, id: String): Mark? = if (running == null) currentNode(frameEpoch,id)?.mark else null

  fun preview(frameEpoch: Long, id: String): Preview? {
    pending = null
    if (mode != Mode.APPROVE || running != null) return null
    val action = currentNode(frameEpoch,id)?.action ?: return null
    return Preview(frameEpoch,id,action,++serial).also { pending=it }
  }

  fun confirm(preview: Preview): Approved? {
    if (pending !== preview || mode != Mode.APPROVE || running != null) return null
    pending = null
    if (currentNode(preview.epoch,preview.nodeId)?.action != preview.action) return null
    return Approved(preview.epoch,preview.nodeId,preview.action,preview.serial).also { running=it }
  }

  fun dispatched(approved: Approved, acceptedByOwnedView: Boolean): Boolean {
    if (running !== approved || transitionObserved) return false
    if (!acceptedByOwnedView || stopped || approved.epoch != epoch) {
      invalidate()
      return false
    }
    // Native click accepted. This is not success; the activity must check the visible marker.
    transitionObserved = true
    return true
  }

  fun verify(approved: Approved, actual: Screen, destinationMarkerVisible: Boolean): Result {
    if (running !== approved || stopped || approved.epoch != epoch || !transitionObserved) return Result.STALE
    val ok = actual == approved.action.to && observed?.screen == actual && destinationMarkerVisible
    invalidate()
    return if (ok) Result.VERIFIED else Result.FAILED
  }

  private fun currentNode(frameEpoch: Long, id: String): Node? {
    if (stopped || frameEpoch != observed?.epoch || id.length > 40) return null
    return observed?.nodes?.singleOrNull { it.id == id }
  }

  private fun nodeId(epoch: Long, slot: Int) = "local:$epoch:$slot"
}
