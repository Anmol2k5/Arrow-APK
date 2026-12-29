package dev.arrow.apk

/** Native-local postconditions, never a dispatcher or a grant of authority. All response evidence is
 * a closed vocabulary; the observed text, request text, resource names and geometry never leave it. */
internal object DeviceActionVerifier {
    private const val SOURCE_REVIEW_MAX_AGE = 12_000L
    private const val FRESH_SAMPLE_MAX_AGE = 5_000L
    private const val MAX_TIMEOUT = 15_000L
    private val readOnly = setOf(DeviceActionType.READ_SCREEN, DeviceActionType.WAIT_ELEMENT, DeviceActionType.WAIT_SCREEN)
    private val textActions = setOf(DeviceActionType.TYPE_TEXT, DeviceActionType.REPLACE_TEXT, DeviceActionType.CLEAR_TEXT)
    private val scrollActions = setOf(DeviceActionType.SCROLL_FORWARD, DeviceActionType.SCROLL_BACKWARD,
        DeviceActionType.SCROLL_LEFT, DeviceActionType.SCROLL_RIGHT)
    private val mediaActions = setOf(DeviceActionType.PLAY_MEDIA, DeviceActionType.PAUSE_MEDIA)
    private val mediaStatusIds = setOf("playback_state","playback_status","player_state","player_status","media_state","media_status")
    private val clickActions = setOf(DeviceActionType.TAP, DeviceActionType.LONG_PRESS, DeviceActionType.DOUBLE_TAP)
    private fun stopped(f: () -> Boolean) = try { f() } catch (_: Exception) { true }
    private fun cutoff(request: DeviceActionRequest) = request.timeoutMs.coerceIn(1L, MAX_TIMEOUT)

    fun verify(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, cancelled: () -> Boolean) =
        verify(request, before, after, dispatched, startedAtMs, nowMs, null, cancelled)

    /** matchesText is a trusted local re-read of one exact non-sensitive approved search field. Never
     * compare its accessibility label or placeholder to the user's words, and never export its value. */
    fun verify(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, matchesText: ((DeviceObservation, String, String) -> Boolean)?,
               cancelled: () -> Boolean): DeviceActionResult {
        val read = request.type in readOnly
        val executed = dispatched && !read
        val elapsed = if (startedAtMs >= 0 && nowMs >= startedAtMs) nowMs - startedAtMs else 0L
        fun result(status: DeviceStatus, reason: String, vararg facts: String, alternatives: List<String> = emptyList()) =
            DeviceActionResult(request.sessionId, request.actionId, status, executed, status == DeviceStatus.VERIFIED,
                before.id, after?.id, facts.toList(), reason, false, alternatives, elapsed)
        fun unproved(reason: String) = result(if (executed) DeviceStatus.EXECUTED_UNVERIFIED else DeviceStatus.NO_CHANGE, reason)
        if (stopped(cancelled)) return result(DeviceStatus.CANCELLED,"Session stopped; prior input is not undone")
        if (startedAtMs < 0 || nowMs < startedAtMs || elapsed >= cutoff(request)) return result(DeviceStatus.TIMEOUT,"Verification deadline passed")
        if (request.schemaVersion != DEVICE_ENGINE_VERSION || request.sessionId.isBlank() || request.actionId.isBlank()) return result(DeviceStatus.BLOCKED,"Invalid request envelope")
        if (request.targetPackage.isBlank() || request.targetPackage != before.packageName) return result(DeviceStatus.APP_CHANGED,"Source app does not match scope")
        if (before.protected || before.multiWindow) return result(DeviceStatus.BLOCKED,"Source screen is not observable in this scope")
        if (before.id.isBlank() || before.id != request.observationId || before.createdAtMs !in 0..startedAtMs ||
            startedAtMs-before.createdAtMs >= SOURCE_REVIEW_MAX_AGE || before.windowId < 0 || !before.bounds.valid || before.fingerprint.isBlank())
            return result(DeviceStatus.STALE_OBSERVATION,"Source observation is stale or incomplete")
        if (!read && !dispatched) return result(DeviceStatus.FAILED,"Input was not accepted for dispatch")
        if (after == null) return unproved("No post-action observation available")
        if (after.packageName != request.targetPackage) return result(DeviceStatus.APP_CHANGED,"Foreground app changed outside the observed scope")
        if (after.protected || after.multiWindow) return result(DeviceStatus.BLOCKED,"Result screen is not observable in this scope")
        if (after.id.isBlank() || after.id == before.id || after.createdAtMs <= startedAtMs || after.createdAtMs > nowMs ||
            nowMs-after.createdAtMs >= FRESH_SAMPLE_MAX_AGE || after.windowId < 0 || !after.bounds.valid || after.fingerprint.isBlank())
            return result(DeviceStatus.STALE_OBSERVATION,"A fresh post-action observation is required")
        val expected = request.expected ?: DeviceExpected()
        if (expected.packageName != null && expected.packageName != after.packageName)
            return unproved("Expected foreground package was not observed")
        val sameWindow = before.windowId == after.windowId
        val sameFrame = before.bounds == after.bounds && before.rotation == after.rotation && before.widthPx == after.widthPx && before.heightPx == after.heightPx
        val screenChanged = before.fingerprint != after.fingerprint || !sameWindow
        val old = safe(before); val fresh = safe(after)
        if ((old+fresh).any { it.role == "dialog" }) return result(DeviceStatus.BLOCKED,"Unexpected dialog; user review required")
        // A generic determinate progress bar (volume, seek, battery, etc.) is not a loading signal.
        val loading = fresh.any { (it.role == "progress" || it.className == "android.widget.ProgressBar") &&
            (it.label.equals("Loading",true) || it.description.equals("Loading",true)) }
        if (loading && request.type != DeviceActionType.READ_SCREEN)
            return result(if (executed) DeviceStatus.EXECUTED_UNVERIFIED else DeviceStatus.NO_CHANGE,
                "The app reports loading; observe again within the original deadline", "explicit_loading_indicator")
        fun matches(e: DeviceElement, text: String) = text.isNotBlank() &&
            (text.equals(e.label,true) || text.equals(e.description,true))
        fun named(list: List<DeviceElement>, value: String) = list.filter { matches(it,value) }
        val oldTarget = request.targetElementId?.let { id -> old.singleOrNull { it.id == id } }
        val isTargetAction = request.type in textActions || request.type in scrollActions || request.type in clickActions || request.type == DeviceActionType.SUBMIT_SEARCH
        if (isTargetAction && oldTarget == null) return result(DeviceStatus.TARGET_NOT_FOUND,"No unique safe target in source observation")
        val aligned = oldTarget?.let { original -> if (!sameWindow || !sameFrame) emptyList() else fresh.filter { sameControl(original,it) } }
            ?: emptyList()
        // Alternative IDs are only native ephemeral handles. Never suggest an action or repeat dispatch.
        val eligible = request.type in scrollActions || request.type == DeviceActionType.TAP
        val parentCandidate = aligned.singleOrNull()?.takeIf { eligible && request.type == DeviceActionType.TAP && !it.clickable }?.let { child ->
            fresh.singleOrNull { it.id == child.parentId && child.id in it.childIds && it.enabled && it.clickable &&
                "TAP" in it.actions && it.label.isNotBlank() && it.label == child.label && it.bounds.overlaps(child.bounds) }
        }
        val choices = (if (eligible) aligned.filter { it.enabled && request.type.name in it.actions } + listOfNotNull(parentCandidate) else emptyList()).distinctBy { it.id }.filter { it.id.startsWith(after.id + ":") && it.id.removePrefix(after.id + ":").matches(Regex("[0-9]{1,6}")) }
            .take(3).map { it.id }
        val e = mutableListOf<String>()
        fun fail(reason: String): DeviceActionResult {
            val status = if (sameWindow && sameFrame && before.fingerprint == after.fingerprint && before.keyboardVisible == after.keyboardVisible)
                DeviceStatus.NO_CHANGE else if (executed) DeviceStatus.EXECUTED_UNVERIFIED else DeviceStatus.NO_CHANGE
            return result(status, reason, *e.toTypedArray(), alternatives=choices)
        }
        val wait = request.type == DeviceActionType.WAIT_ELEMENT || request.type == DeviceActionType.WAIT_SCREEN
        var goalChange = false
        expected.elementLabel?.let { s ->
            if (named(fresh,s).size != 1) return fail("Expected visible element is absent or ambiguous")
            e += "expected_element_visible"; if (named(old,s).isEmpty()) { goalChange = true; e += "expected_element_appeared" }
        }
        expected.elementGone?.let { s ->
            if (s.isBlank() || named(old,s).size != 1 || named(fresh,s).isNotEmpty() || fresh.isEmpty()) return fail("Requested disappearance not established")
            e += "expected_element_disappeared"; goalChange = true
        }
        expected.selectedElement?.let { s ->
            val node = named(fresh,s).singleOrNull()
            if (node == null || !(node.selected || node.checked == true)) return fail("Expected selected state not observed")
            e += "expected_element_selected"
            if (named(old,s).singleOrNull()?.let { !it.selected && it.checked != true && sameControl(it,node) } == true) { goalChange = true; e += "selection_changed" }
        }
        expected.keyboardVisible?.let { v ->
            if (after.keyboardVisible != v) return fail("Expected keyboard state not observed")
            e += "expected_keyboard_state"; if (before.keyboardVisible != v && sameWindow) { goalChange = true; e += "keyboard_changed" }
        }
        if (expected.screenChanged) {
            if (!screenChanged) return fail("Expected screen transition not observed")
            e += if (sameWindow) "semantic_fingerprint_changed" else "window_changed"
        }
        if (expected.textEquals != null && request.type !in textActions) return fail("Text comparison not available for this operation")
        val target = aligned.singleOrNull()
        val fact: String = when {
            request.type == DeviceActionType.READ_SCREEN -> if (fresh.isNotEmpty()) "fresh_semantic_screen" else return fail("No safe semantic elements to read")
            wait -> {
                // No claim about application/network idleness or media unless observed natively.
                if (request.type == DeviceActionType.WAIT_ELEMENT && expected.elementLabel == null && expected.elementGone == null && expected.selectedElement == null)
                    return fail("Wait needs a specific element predicate")
                if (e.isEmpty() && expected.packageName == null) return fail("Wait needs an observable predicate")
                "requested_state_observed"
            }
            request.type == DeviceActionType.OPEN_APP -> if (expected.packageName == request.targetPackage) "requested_app_in_foreground" else return fail("No bound foreground destination")
            request.type in textActions -> {
                val value = if (request.type == DeviceActionType.CLEAR_TEXT) "" else request.arguments["text"] ?: return fail("No bound input value")
                if (expected.textEquals != null && expected.textEquals != value) return fail("Requested value and postcondition disagree")
                if (target == null || !target.editable || !target.enabled || target.role != "search_field" ||
                    !uniqueAnchor(oldTarget!!,old,fresh) || matchesText == null) return fail("No uniquely bound local input witness")
                val match = try { matchesText(after,target.id,value) } catch (_: Exception) { false }
                if (!match) return fail("Input value not confirmed by fresh local read")
                "approved_field_value_matches"
            }
            request.type in scrollActions -> if (target != null && target.scrollable && oldTarget!!.scrollable && uniqueAnchor(oldTarget,old,fresh) &&
                scrollMoved(request.type,oldTarget,target,old,fresh)) "scoped_content_moved_in_requested_direction" else return fail("No directional movement of anchored content")
            request.type == DeviceActionType.DISMISS_KEYBOARD -> if (sameWindow && before.keyboardVisible && !after.keyboardVisible) "keyboard_hidden" else return fail("Keyboard dismissal not observed")
            request.type in mediaActions -> {
                val source = oldTarget ?: return unproved("No unique media target in source observation")
                val play = request.type == DeviceActionType.PLAY_MEDIA
                val oldVerb = if (play) "Play" else "Pause"; val newVerb = if (play) "Pause" else "Play"
                val newState = if (play) "Playing" else "Paused"; val oldState = if (play) "Paused" else "Playing"
                // A play icon flipping alone is not proof. Require a separately bound status from the
                // same package and media control. This is UI-reported player state, not audible output.
                fun stateNode(n: DeviceElement, state: String) = n.resourceId in mediaStatusIds && !n.clickable && !n.editable &&
                    n.role in setOf("text","other","heading") && (n.label.equals(state,true) || n.description.equals(state,true))
                val stateBefore = old.singleOrNull { stateNode(it,oldState) }; val stateAfter = fresh.singleOrNull { stateNode(it,newState) }
                if (sameWindow && sameFrame && source.clickable && source.resourceId.isNotBlank() && matches(source,oldVerb) && target != null && target.bounds == source.bounds &&
                    uniqueAnchor(source,old,fresh) && target.enabled && target.clickable && matches(target,newVerb) &&
                    stateBefore != null && stateAfter != null && sameControl(stateBefore,stateAfter) && uniqueAnchor(stateBefore,old,fresh))
                    "app_reported_player_state_and_control_transition"
                else return unproved("No independent player state transition on the observed screen")
            }
            request.type in clickActions -> {
                val toggle = target != null && uniqueAnchor(oldTarget!!,old,fresh) && oldTarget.label == target.label &&
                    oldTarget.description == target.description && oldTarget.bounds == target.bounds && (oldTarget.selected != target.selected ||
                    (oldTarget.checked != null && target.checked != null && oldTarget.checked != target.checked))
                if (toggle) "target_state_changed" else if (goalChange) "requested_ui_postcondition_observed" else return fail("Dispatch or generic screen change is not effect-specific proof")
            }
            request.type in setOf(DeviceActionType.BACK,DeviceActionType.SUBMIT_SEARCH) && goalChange -> "requested_ui_postcondition_observed"
            else -> return unproved("No independent outcome witness for this operation")
        }
        if (stopped(cancelled)) return result(DeviceStatus.CANCELLED,"Session stopped; prior input is not undone")
        return result(DeviceStatus.VERIFIED,"Observed the stated postcondition",*(e+fact).toTypedArray())
    }

    private fun safe(o: DeviceObservation): List<DeviceElement> {
        val counts=o.elements.groupingBy { it.id }.eachCount()
        return o.elements.filter { !it.sensitive && it.source == "accessibility" && it.visible &&
            it.packageName == o.packageName && it.windowId == o.windowId && it.bounds.overlaps(o.bounds) &&
            it.id.startsWith(o.id+":") && counts[it.id] == 1 }
    }
    /** Resolve across observations using a unique semantic anchor, never old element IDs or a cached node. */
    private fun sameControl(a: DeviceElement, b: DeviceElement): Boolean = a.role == b.role &&
        a.className == b.className && a.editable == b.editable && a.scrollable == b.scrollable &&
        (if (a.resourceId.isNotBlank()) a.resourceId == b.resourceId else (!a.label.isBlank() || !a.description.isBlank()) &&
            a.label == b.label && a.description == b.description)
    private fun uniqueAnchor(a: DeviceElement, old: List<DeviceElement>, fresh: List<DeviceElement>) =
        old.count { sameControl(a,it) } == 1 && fresh.count { sameControl(a,it) } == 1
    private fun descendants(e: DeviceElement, nodes: List<DeviceElement>): List<DeviceElement> {
        val by = nodes.associateBy { it.id }; val seen = mutableSetOf(e.id); val queue = ArrayDeque<DeviceElement>(); val out = mutableListOf<DeviceElement>(); queue.add(e)
        while (queue.isNotEmpty() && seen.size <= 512) {
            val parent = queue.removeFirst()
            for (id in parent.childIds) {
                val child = by[id] ?: continue
                if (child.parentId == parent.id && seen.add(id) && child.bounds.overlaps(e.bounds)) { queue.add(child); out += child }
            }
        }
        return out
    }
    private fun scrollMoved(t: DeviceActionType, a: DeviceElement, b: DeviceElement, old: List<DeviceElement>, fresh: List<DeviceElement>): Boolean {
        if (a.bounds != b.bounds) return false
        val left = descendants(a,old); val right = descendants(b,fresh)
        // Two independent, uniquely distinguishable rows must move together. A refreshed adapter
        // binding the same resource name to a different row does not count as the same content.
        val moves = left.filter { it.parentId==a.id && !it.editable && !it.scrollable && (it.label.isNotBlank() || it.description.isNotBlank()) }.mapNotNull { x ->
            fun anchor(y: DeviceElement) = sameControl(x,y) && x.label == y.label && x.description == y.description
            if (left.count(::anchor) != 1) return@mapNotNull null
            val y = right.singleOrNull(::anchor)?.takeIf { it.parentId == b.id } ?: return@mapNotNull null
            val dx = y.bounds.left.toLong()-x.bounds.left; val dy = y.bounds.top.toLong()-x.bounds.top
            val axis = when(t) {
                DeviceActionType.SCROLL_FORWARD -> -dy; DeviceActionType.SCROLL_BACKWARD -> dy
                DeviceActionType.SCROLL_LEFT -> dx; DeviceActionType.SCROLL_RIGHT -> -dx; else -> 0L
            }; val off = if (t in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD)) dx else dy
            if (axis < 3 || kotlin.math.abs(off) > 2 || x.bounds.right.toLong()-x.bounds.left != y.bounds.right.toLong()-y.bounds.left ||
                x.bounds.bottom.toLong()-x.bounds.top != y.bounds.bottom.toLong()-y.bounds.top) null else axis
        }
        return moves.any { aMove -> moves.count { kotlin.math.abs(it-aMove) <= 2 } >= 2 }
    }

    /** Call from an existing event/handler schedule. No sleeping, action callback or retry of input.
     * At most 8 samples; two independently sampled matching semantic states for a stable receipt. */
    class Poll(private val request: DeviceActionRequest, private val before: DeviceObservation, private val dispatched: Boolean,
               private val startedAtMs: Long, private val cancelled: () -> Boolean,
               private val matchesText: ((DeviceObservation,String,String)->Boolean)? = null) {
        private var samples = 0
        private var lastTime = startedAtMs
        private var lastObserved = startedAtMs
        private var lastId: String? = null
        private data class Stable(val fingerprint:String,val windowId:Int,val rotation:Int,val bounds:DeviceBounds,val keyboardVisible:Boolean,val createdAtMs:Long)
        private var candidate: Stable? = null
        private var priorFacts: List<String> = emptyList()
        private var closed: DeviceActionResult? = null
        private fun close(r:DeviceActionResult):DeviceActionResult { candidate=null;priorFacts=emptyList();closed=r;return r }
        fun sample(after: DeviceObservation?, nowMs: Long): DeviceActionResult? {
            closed?.let { return it }
            val r = verify(request,before,after,dispatched,startedAtMs,nowMs,matchesText,cancelled)
            if (r.status !in setOf(DeviceStatus.VERIFIED,DeviceStatus.NO_CHANGE,DeviceStatus.EXECUTED_UNVERIFIED)) return close(r)
            if (nowMs < lastTime || (after != null && (after.createdAtMs <= lastObserved || after.id == lastId)))
                return close(r.copy(status=DeviceStatus.STALE_OBSERVATION,verified=false,evidence=emptyList(),reason="Out-of-order or repeated observation"))
            lastTime=nowMs; samples++
            after?.let {lastObserved=it.createdAtMs;lastId=it.id}
            if (r.verified && after != null) {
                val prev=candidate
                if (prev == null || prev.fingerprint != after.fingerprint || prev.windowId != after.windowId || prev.rotation != after.rotation ||
                    prev.bounds != after.bounds || prev.keyboardVisible != after.keyboardVisible || priorFacts != r.evidence) {
                    candidate=Stable(after.fingerprint,after.windowId,after.rotation,after.bounds,after.keyboardVisible,after.createdAtMs);priorFacts=r.evidence
                } else if (after.createdAtMs-prev.createdAtMs >= 250L) return close(r.copy(evidence=r.evidence+"confirmed_on_second_sample"))
            } else { candidate=null;priorFacts=emptyList() }
            if (samples >= 8 || nowMs-startedAtMs >= cutoff(request)) return close(r.copy(status=DeviceStatus.TIMEOUT,verified=false,
                evidence=emptyList(),reason="Observation budget ended without stable proof"))
            return null
        }
    }
}
