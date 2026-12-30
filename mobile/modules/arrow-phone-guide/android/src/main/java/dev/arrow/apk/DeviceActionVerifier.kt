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

    /** Recovery only for a uniquely identified, focused native search field. Never
     * ask Android to dismiss an unowned keyboard, dialog, web view, or private editor. */
    fun recoverableKeyboard(o:DeviceObservation):Boolean {
        if (!o.keyboardVisible || !DeviceActionPolicy.allowedPackage(o.packageName) || o.protected || o.multiWindow ||
            o.elements.any{it.sensitive || it.packageName!=o.packageName || it.windowId!=o.windowId ||
                it.role in setOf("dialog","web_content","other_field")})return false
        val field=o.elements.filter{it.editable}.singleOrNull() ?: return false
        return field.role=="search_field" && field.focused && field.enabled && field.source=="accessibility" &&
            field.visible && field.bounds.valid && o.bounds.valid &&
            field.bounds.left>=o.bounds.left && field.bounds.top>=o.bounds.top &&
            field.bounds.right<=o.bounds.right && field.bounds.bottom<=o.bounds.bottom && field.resourceId.isNotBlank() &&
            AgentScreenPolicy.searchField(listOf(field.resourceId,field.label,field.hint))
    }
    fun verify(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, cancelled: () -> Boolean) =
        verify(request, before, after, dispatched, startedAtMs, nowMs, null, cancelled)

    /** matchesText is a trusted local re-read of one exact non-sensitive approved search field. Never
     * compare its accessibility label or placeholder to the user's words, and never export its value. */
    fun verify(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, matchesText: ((DeviceObservation, String, String) -> Boolean)?,
               cancelled: () -> Boolean): DeviceActionResult =
        verify(request,before,after,dispatched,startedAtMs,nowMs,matchesText,null,cancelled)

    fun verify(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, matchesText: ((DeviceObservation, String, String) -> Boolean)?,
               matchesResults: ((DeviceObservation,String)->Boolean)?, cancelled: () -> Boolean): DeviceActionResult =
        verifyObserved(request,before,after,dispatched,startedAtMs,nowMs,matchesText,matchesResults,null,cancelled)

    private data class ScrollSignal(val first:Int,val last:Int,val seenAtMs:Long)
    private fun verifyObserved(request: DeviceActionRequest, before: DeviceObservation, after: DeviceObservation?, dispatched: Boolean,
               startedAtMs: Long, nowMs: Long, matchesText: ((DeviceObservation, String, String) -> Boolean)?,
               matchesResults: ((DeviceObservation,String)->Boolean)?, signal:ScrollSignal?, cancelled: () -> Boolean): DeviceActionResult {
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
        if(expected.allowRouteDiscovery && expected.revealedNavigationGoal==null)
            return unproved("A route requires an explicit public navigation goal")
        if (expected.packageName != null && expected.packageName != after.packageName)
            return unproved("Expected foreground package was not observed")
        val sameWindow = before.windowId == after.windowId
        val sameFrame = before.bounds == after.bounds && before.rotation == after.rotation && before.widthPx == after.widthPx && before.heightPx == after.heightPx
        val screenChanged = before.fingerprint != after.fingerprint || !sameWindow
        val old = safe(before); val fresh = safe(after)
        if ((old+fresh).any { it.role == "dialog" }) return result(DeviceStatus.BLOCKED,"Unexpected dialog; user review required")
        // A generic determinate progress bar (volume, seek, battery, etc.) is not a loading signal.
        val loading = after.loading || fresh.any { (it.role == "progress" || it.className == "android.widget.ProgressBar") &&
            (it.label.equals("Loading",true) || it.description.equals("Loading",true)) }
        if (loading && request.type != DeviceActionType.READ_SCREEN)
            return result(if (executed) DeviceStatus.EXECUTED_UNVERIFIED else DeviceStatus.NO_CHANGE,
                "The app reports loading; observe again within the original deadline", "explicit_loading_indicator")
        fun matches(e: DeviceElement, text: String) = text.isNotBlank() &&
            (text.equals(e.label,true) || text.equals(e.description,true))
        fun named(list: List<DeviceElement>, value: String) = list.filter { matches(it,value) }
        val oldTarget = request.targetElementId?.let { id -> old.singleOrNull { it.id == id } }
        val isTargetAction = request.type in textActions || request.type in scrollActions || request.type in clickActions || request.type == DeviceActionType.SUBMIT_SEARCH
        // A different window, display size or rotation may contain the same public label.
        // A newly visible "Results" in that replacement context is not proof of the old tap.
        // OPEN_APP and read-only waits retain their separate explicitly scoped semantics.
        // The same Android window can grow upward from the IME-resized bottom edge
        // when Enter is accepted. Keep package/window/display/rotation and other
        // frame edges fixed; no proof from a different display or arbitrary resize.
        val imeGrowth=sameWindow && before.keyboardVisible &&
            !after.keyboardVisible && before.rotation==after.rotation && before.widthPx>0 && before.heightPx>0 &&
            before.widthPx==after.widthPx && before.heightPx==after.heightPx &&
            before.bounds.left==after.bounds.left && before.bounds.top==after.bounds.top &&
            before.bounds.right==after.bounds.right && after.bounds.bottom in before.bounds.bottom..before.heightPx
        val submitFrame=request.type==DeviceActionType.SUBMIT_SEARCH && imeGrowth
        if (isTargetAction && (!sameWindow || (!sameFrame && !submitFrame)))
            return unproved("Original target window or display geometry changed; review the current screen")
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
        if(request.type==DeviceActionType.SUBMIT_SEARCH){
            val previous=request.arguments["previous"] ?: return unproved("No exact owned search query")
            val source=oldTarget ?: return unproved("No reviewed search control")
            val target=fresh.filter{it.editable}.singleOrNull()
            if(!DeviceOwnedSearch.validArguments(request) || !DeviceOwnedSearch.canSubmit(before,source) ||
                !before.keyboardVisible || after.keyboardVisible || !sameWindow || (!sameFrame && !submitFrame) ||
                !screenChanged || target==null || !target.enabled || !sameControl(source,target) ||
                !uniqueAnchor(source,old,fresh) || matchesResults==null)
                return unproved("The resulting search screen was not independently verified")
            val match=try { matchesResults(after,previous) } catch(_:Exception){false}
            if(!match)return unproved("No visible result list matching the approved query was observed")
            if(stopped(cancelled))return result(DeviceStatus.CANCELLED,"Session stopped; prior input is not undone")
            return result(DeviceStatus.VERIFIED,"Visible result list matched the approved search. No result was opened.",
                "keyboard_hidden","approved_query_and_visible_indexed_result")
        }
        val wait = request.type == DeviceActionType.WAIT_ELEMENT || request.type == DeviceActionType.WAIT_SCREEN
        var goalChange = false
        expected.revealedNavigationGoal?.let { destination ->
            // Local reviewed Menu/Browse → public tab/search transition only. The UI language
            // may differ from the spoken goal. Do not treat arbitrary strings, lookalike text,
            // a second window, a passive label, or the unchanged presence of a goal as proof.
            if(request.type!=DeviceActionType.TAP || !sameWindow || !sameFrame ||
                destination !in DevicePublicNavigation.words || request.arguments.isNotEmpty() ||
                expected!=DeviceExpected(revealedNavigationGoal=destination,allowRouteDiscovery=expected.allowRouteDiscovery) || oldTarget==null ||
                !oldTarget.clickable || !oldTarget.enabled || oldTarget.editable || oldTarget.scrollable ||
                oldTarget.checked!=null || "TAP" !in oldTarget.actions ||
                DevicePublicNavigation.meaning(oldTarget.label) !in DevicePublicNavigation.intermediate ||
                old.count{DevicePublicNavigation.meaning(it.label)==DevicePublicNavigation.meaning(oldTarget.label)}!=1)
                return fail("Unsupported public navigation postcondition")
            val matches=fresh.filter { DevicePublicNavigation.goal(it.label)==destination }
            if(old.any { DevicePublicNavigation.goal(it.label)==destination })
                return fail("The destination was already present")
            if(matches.singleOrNull()?.let{DevicePublicNavigation.eligible(it,destination)}==true)
                e += "unique_public_navigation_control_appeared"
            else {
                // A nested public navigation surface can reveal a route rather than the
                // destination. Never certify this via an unchanged menu, an unrelated new
                // widget, an ambiguous/disabled goal, or the mere absence of private text.
                if(!expected.allowRouteDiscovery || matches.isNotEmpty() || !screenChanged ||
                    before.keyboardVisible || after.keyboardVisible) return fail("No unique newly revealed navigation control")
                val from=DevicePublicNavigation.meaning(oldTarget.label)
                val routeNames=setOf("Menu","More options","Browse")
                fun usable(page:DeviceObservation)=page.elements.size in 1..220 &&
                    page.elements.distinctBy{it.id}.size==page.elements.size &&
                    page.elements.none{it.packageName!=page.packageName || it.windowId!=page.windowId || it.sensitive ||
                        !it.id.startsWith(page.id+":") || it.role in setOf("web_content","other_field","dropdown","dialog","progress") }
                fun anchor(n:DeviceElement,view:DeviceObservation)=n.visible && n.enabled && n.clickable &&
                    n.role=="button" && !n.selected && !n.editable && !n.scrollable && n.checked==null &&
                    n.source=="accessibility" && n.resourceId.isNotBlank() && "TAP" in n.actions &&
                    n.bounds.valid && n.bounds.left>=view.bounds.left && n.bounds.top>=view.bounds.top &&
                    n.bounds.right<=view.bounds.right && n.bounds.bottom<=view.bounds.bottom &&
                    view.elements.none{it.id!=n.id && it.visible && it.clickable && it.bounds.overlaps(n.bounds)}
                val oldRoutes=old.filter{DevicePublicNavigation.meaning(it.label) in DevicePublicNavigation.intermediate}
                val next=fresh.singleOrNull{DevicePublicNavigation.meaning(it.label) in DevicePublicNavigation.intermediate}
                    ?: return fail("No unique public follow-on route")
                val name=DevicePublicNavigation.meaning(next.label)
                if(!usable(before)||!usable(after)||from !in routeNames||name !in routeNames||from==name ||
                    oldRoutes.singleOrNull()?.id!=oldTarget.id || !anchor(oldTarget,before)||!anchor(next,after) ||
                    oldTarget.resourceId==next.resourceId || fresh.any{it.resourceId==oldTarget.resourceId} ||
                    old.any{it.resourceId==next.resourceId})return fail("Follow-on route is not independently identifiable")
                e += when(name) { "Menu" -> "new_public_menu_route"; "Browse" -> "new_public_browse_route"
                    else -> "new_public_more_route" }
            }
            goalChange=true
        }
        expected.elementLabel?.let { s ->
            if (named(fresh,s).size != 1) return fail("Expected visible element is absent or ambiguous")
            e += "expected_element_visible"; if (named(old,s).isEmpty()) { goalChange = true; e += "expected_element_appeared" }
        }
        expected.elementGone?.let { s ->
            if (s.isBlank() || named(old,s).size != 1 || named(fresh,s).isNotEmpty() || fresh.isEmpty()) return fail("Requested disappearance not established")
            e += "expected_element_disappeared"; goalChange = true
        }
        if(before.localTabWords!=null || after.localTabWords!=null || before.localTabShape!=null || after.localTabShape!=null){
            val local=before.localTabWords ?: return unproved("Missing authored tab scope")
            if(after.localTabWords!==local || before.localTabShape.isNullOrBlank() || after.localTabShape!=before.localTabShape ||
                !local.live(nowMs)||local.session!=request.sessionId||local.pkg!=request.targetPackage||local.window!=before.windowId||
                request.type!=DeviceActionType.TAP || request.arguments.isNotEmpty() ||
                expected!=DeviceExpected(selectedElement=local.label) ||
                old.singleOrNull{it.publicTabMember}?.let{it===oldTarget && it.label==local.label && !it.selected}!=true ||
                fresh.singleOrNull{it.publicTabMember}?.let{it.label==local.label && it.selected}!=true)
                return unproved("Authored native tab was not freshly confirmed")
        }
        expected.selectedElement?.let { s ->
            val node = named(fresh,s).singleOrNull()
            if (node == null || !(node.selected || node.checked == true)) return fail("Expected selected state not observed")
            if(oldTarget?.publicTabMember==true){
                // TabWidget siblings can legitimately share the same resource ID.
                // Their independently projected unique public captions identify the
                // chosen member; a loose button with that caption never substitutes.
                if(!node.publicTabMember || !node.selected || node.checked!=null ||
                    named(old,s).singleOrNull()?.id!=oldTarget.id ||
                    oldTarget.label!=node.label || oldTarget.description!=node.description ||
                    !sameControl(oldTarget,node) || oldTarget.bounds!=node.bounds)
                    return fail("Reviewed native tab no longer has its observed role")
            }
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
            request.type in scrollActions -> {
                if(target==null || !target.scrollable || oldTarget?.scrollable!=true || !uniqueAnchor(oldTarget,old,fresh))
                    return fail("No unique scrolling container")
                if(!scrollMoved(request.type,oldTarget,target,old,fresh)){
                    if(signal==null || signal.seenAtMs !in startedAtMs..after.createdAtMs ||
                        !indexedViewportMoved(request.type,oldTarget,target,old,fresh,signal))
                        return fail("No directional movement of anchored content")
                    // This proves a viewport transition, not the title, identity,
                    // chronology or arrival of any particular list item.
                    e+="scoped_android_scroll_event";e+="visible_native_collection_range_shifted"
                }
                "scoped_content_moved_in_requested_direction"
            }
            request.type == DeviceActionType.DISMISS_KEYBOARD -> {
                if (!sameWindow || before.rotation!=after.rotation || !before.keyboardVisible || after.keyboardVisible)
                    return fail("Keyboard dismissal not observed")
                if(request.expected?.keyboardVisible==false){
                    // A Back dispatch may instead navigate the app. The recovery receipt
                    // needs the same unique native Search control after IME disappearance.
                    val origin=old.singleOrNull{it.editable}
                    if((!sameFrame && !imeGrowth) || !recoverableKeyboard(before) || origin==null ||
                        fresh.singleOrNull{it.editable}?.let { it.enabled && it.bounds==origin.bounds && sameControl(origin,it) }!=true)
                        return fail("Keyboard hidden but the original search screen was not verified")
                }
                "keyboard_hidden"
            }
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
            request.type == DeviceActionType.BACK && goalChange -> "requested_ui_postcondition_observed"
            else -> return unproved("No independent outcome witness for this operation")
        }
        if (stopped(cancelled)) return result(DeviceStatus.CANCELLED,"Session stopped; prior input is not undone")
        val verified=result(DeviceStatus.VERIFIED,"Observed the stated postcondition",*(e+fact).toTypedArray())
        return if(expected.allowRouteDiscovery && e.any{it in setOf("new_public_menu_route","new_public_more_route","new_public_browse_route")})
            verified.copy(navigationBranchFrame=after.fingerprint) else verified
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
    private data class Anchor(val role:String,val klass:String,val id:String,val label:String,val description:String)
    private data class Witness(val node:DeviceElement,val row:DeviceElement)
    private fun witnesses(root:DeviceElement,nodes:List<DeviceElement>):Map<Anchor,List<Witness>> {
            val by=nodes.associateBy{it.id}
            return nodes.asSequence().filter { !it.editable && !it.scrollable &&
                (it.label.isNotBlank() || it.description.isNotBlank()) }.mapNotNull { n ->
                var row=n
                val visited=mutableSetOf(row.id)
                while(row.parentId!=root.id) {
                    val up=by[row.parentId] ?: return@mapNotNull null
                    if(!visited.add(up.id) || up.editable || up.scrollable || up.role=="list" ||
                        row.id !in up.childIds || !up.bounds.overlaps(row.bounds))return@mapNotNull null
                    row=up
                }
                Anchor(n.role,n.className,n.resourceId,n.label,n.description) to Witness(n,row)
            }.groupBy({it.first},{it.second})
        }
    /** Whether the same movement verifier has two independently identifiable visible rows to track.
     * A public label can live below a recycled clickable wrapper; never equate duplicate labels
     * or count two labels in the same row as two witnesses. No coordinates are dispatched. */
    private fun trackableRows(o:DeviceObservation,root:DeviceElement):List<DeviceElement> {
        return witnesses(root,descendants(root,safe(o))).values.mapNotNull{it.singleOrNull()}.filter{w->
            w.node.visible && w.node.enabled && w.row.visible && w.row.enabled &&
            w.node.bounds.valid && w.row.bounds.valid && w.node.bounds.overlaps(w.row.bounds) &&
            w.row.bounds.left>=root.bounds.left && w.row.bounds.right<=root.bounds.right &&
            w.row.bounds.top>=root.bounds.top && w.row.bounds.bottom<=root.bounds.bottom
        }.map{it.row}.distinctBy{it.id}
    }
    fun canTrackHorizontalItems(o:DeviceObservation,root:DeviceElement):Boolean {
        if(root.verticalCollection)return false
        val items=trackableRows(o,root)
        // A grid or a vertical list can also expose scroll actions. Require two
        // independent complete items on the same horizontal lane.
        return items.any{a->items.any{b->a.id!=b.id && a.bounds.right<=b.bounds.left &&
            a.bounds.top<b.bounds.bottom && b.bounds.top<a.bounds.bottom}}
    }
    fun canTrackVerticalRows(o:DeviceObservation,root:DeviceElement):Boolean {
        val rows=trackableRows(o,root)
        return rows.any{a->rows.any{b->a.id!=b.id && a.bounds.bottom<=b.bounds.top}} ||
            (o.elements.count{it.scrollable}==1 && indexedRows(root,safe(o))!=null)
    }
    /** Anonymous list rows need no text-derived identifiers. For the *ordinal*
     * fallback, require explicit native vertical collection metadata, a bounded
     * sequence of complete direct item frames, a unique ordinal per row and
     * monotonically ordered, non-overlapping frame geometry. A collection index
     * by itself never identifies a person, a result or an actionable control. */
    private fun indexedRows(list:DeviceElement,nodes:List<DeviceElement>):Map<Int,DeviceElement>?{
        if(!list.verticalCollection || !list.scrollable || list.editable || !list.visible || !list.enabled ||
            list.childIds.size !in 3..64 || list.childIds.distinct().size!=list.childIds.size)return null
        val by=nodes.associateBy{it.id}
        val rows=mutableListOf<Pair<Int,DeviceElement>>()
        for(id in list.childIds){
            val row=by[id] ?: return null
            val b=row.bounds;val v=list.bounds
            if(row.parentId!=list.id || row.scrollable || row.editable || row.sensitive || !row.enabled ||
                b.left<v.left || b.right>v.right || !b.valid)return null
            // Partial edge rows are not witnesses. Ignore only a frame actually
            // straddling the top/bottom of this viewport, never an unknown middle row.
            if(b.top<v.top || b.bottom>v.bottom)continue
            val ordinal=row.singleColumnRow?.takeIf{it in 0..9999} ?: return null
            rows+=ordinal to row
        }
        if(rows.size<3)return null
        rows.sortBy {it.second.bounds.top}
        if(rows.zipWithNext().any{(a,b)->b.first!=a.first+1 ||
                a.second.bounds.bottom>b.second.bounds.top})return null
        return rows.toMap()
    }
    private fun indexedViewportMoved(type:DeviceActionType,a:DeviceElement,b:DeviceElement,
                                     old:List<DeviceElement>,fresh:List<DeviceElement>,signal:ScrollSignal):Boolean{
        val direction=when(type){DeviceActionType.SCROLL_FORWARD->1;DeviceActionType.SCROLL_BACKWARD->-1;else->return false}
        if(a.bounds!=b.bounds || a.role!=b.role || a.resourceId.isBlank() || a.resourceId!=b.resourceId ||
            a.className.isBlank() || a.className!=b.className)return false
        val from=indexedRows(a,old) ?: return false
        val to=indexedRows(b,fresh) ?: return false
        // Both ends of the complete visible range must independently progress
        // in the requested direction; resizing/reordering or adapter replacement
        // alone is not enough. Then corroborate two shared frames translating.
        if((to.keys.first()-from.keys.first())*direction<=0 ||
            (to.keys.last()-from.keys.last())*direction<=0)return false
        // An adapter refresh alone cannot prove scrolling. A range-bearing
        // Android scroll event for the sole reviewed collection must cover the
        // same ordered rows; allow only a partially visible row at each edge.
        if(old.count{it.scrollable}!=1 || fresh.count{it.scrollable}!=1 ||
            to.keys.first()-signal.first !in 0..1 || signal.last-to.keys.last() !in 0..1)return false
        val overlap=from.keys.intersect(to.keys)
        if(overlap.size<2)return false
        val displacements=overlap.map {index->
            val x=from.getValue(index);val y=to.getValue(index)
            if(x.role!=y.role || x.className.isBlank() || x.className!=y.className ||
                x.resourceId!=y.resourceId || x.label!=y.label || x.description!=y.description ||
                x.clickable!=y.clickable || x.checked!=y.checked || x.selected!=y.selected ||
                x.bounds.left!=y.bounds.left || x.bounds.right!=y.bounds.right)return false
            val dy=x.bounds.top.toLong()-y.bounds.top
            if(dy*direction<3 || x.bounds.bottom.toLong()-y.bounds.bottom!=dy)return false
            dy
        }
        return displacements.max()-displacements.min()<=2L
    }
    private fun scrollMoved(t: DeviceActionType, a: DeviceElement, b: DeviceElement, old: List<DeviceElement>, fresh: List<DeviceElement>): Boolean {
        if (a.bounds != b.bounds) return false
        val left = descendants(a,old); val right = descendants(b,fresh)
        // Two independent, uniquely distinguishable rows must move together. A refreshed adapter
        // binding the same resource name to a different row does not count as the same content.
        // Real RecyclerView/Compose rows often have an unlabelled clickable wrapper
        // around the labelled title. Row IDs are recycled. Bind via independently
        // unique semantic labels and require the row and its witness to translate
        // together, not just an animated child inside a stationary list item.
        val oldRows=witnesses(a,left); val newRows=witnesses(b,right)
        fun travel(x:DeviceBounds,y:DeviceBounds):Pair<Long,Long>? {
            val dx=y.left.toLong()-x.left;val dy=y.top.toLong()-x.top
            if(y.right.toLong()-x.right!=dx || y.bottom.toLong()-x.bottom!=dy)return null
            return dx to dy
        }
        data class Move(val from:String,val to:String,val axis:Long)
        val moves=oldRows.mapNotNull { (anchor,group)->
            val x=group.singleOrNull() ?: return@mapNotNull null
            val y=newRows[anchor]?.singleOrNull() ?: return@mapNotNull null
            if(x.row.role!=y.row.role || x.row.className!=y.row.className || x.row.resourceId!=y.row.resourceId ||
                x.row.label!=y.row.label || x.row.description!=y.row.description)return@mapNotNull null
            val delta=travel(x.node.bounds,y.node.bounds) ?: return@mapNotNull null
            if(travel(x.row.bounds,y.row.bounds)!=delta)return@mapNotNull null
            val (dx,dy)=delta
            val axis=when(t){
                DeviceActionType.SCROLL_FORWARD -> -dy; DeviceActionType.SCROLL_BACKWARD -> dy
                DeviceActionType.SCROLL_LEFT -> dx; DeviceActionType.SCROLL_RIGHT -> -dx; else -> 0L
            };val off=if(t in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD))dx else dy
            if(axis<3 || kotlin.math.abs(off)>2)null else Move(x.row.id,y.row.id,axis)
        }
        return moves.any { x->moves.any { y->x.from!=y.from && x.to!=y.to && kotlin.math.abs(x.axis-y.axis)<=2 } }
    }

    /** Passive, per-visible-session measurements; no package, target, text,
     * wall-clock time, network, wakeup or authority. The owner supplies elapsed
     * realtime from actual Android acknowledgement and terminal verification.
     * One acknowledged attempt contributes at most one successful timing. */
    class ReviewLatency(private val started:Long) {
        data class Snapshot(val sessionElapsedMs:Long,val proved:Int,val lastProofMs:Long?)
        private var dispatch:Long?=null
        private var last:Long?=null
        private var proofs=0
        private var ended=false
        @Synchronized fun acknowledged(now:Long) {
            if(!ended && elapsed(now)!=null)dispatch=now else dispatch=null
        }
        @Synchronized fun terminal(confirmed:Boolean,now:Long) {
            val sent=dispatch ?: return
            dispatch=null
            if(!ended && confirmed && elapsed(now)!=null && now>=sent && now-sent<=MAX_TIMEOUT && proofs<128){
                last=now-sent;proofs++
            }
        }
        @Synchronized fun close(){ended=true;dispatch=null;last=null;proofs=0}
        private fun elapsed(now:Long):Long?=
            if(started>=0 && now>=started && now-started<=180_000L)now-started else null
        @Synchronized fun snapshot(now:Long):Snapshot?=
            if(ended)null else elapsed(now)?.let{Snapshot(it,proofs,last)}
    }

    /** One matching content-change hint can advance the *first* independent sample.
     * Metadata only: the event is never proof and never carries a proposal. Android
     * eventTime and Handler scheduling are uptime-based (not elapsedRealtime).
     * The original 400 ms fallback persists on silence, stale events or other apps.
     * Further samples keep their normal separation/verification budget. */
    class FirstSampleHint(private val pkg:String,private val window:Int,private val startUptime:Long) {
        private var open=true
        fun stop(){open=false}
        fun earlierDelay(source:String?,sourceWindow:Int,eventUptime:Long,currentUptime:Long):Long? {
            if(!open || window<0 || source!=pkg || sourceWindow!=window || startUptime<0 ||
                eventUptime !in startUptime..currentUptime || currentUptime-startUptime !in 0L..320L ||
                currentUptime-eventUptime>160)return null
            open=false
            return maxOf(48L,96L-(currentUptime-startUptime))
        }
    }

    /** Latch any observed departure from the exact reviewed window. A window can
     * disappear and come back with an identical frame between proof samples; the
     * later matching frame must not revive that review. Retains no view or title. */
    class ReviewWindow(private val pkg:String,private val id:Int,private val openedUptime:Long){
        private var live=id>=0 && openedUptime>=0
        fun foreground(current:Int?):Boolean{
            if(current!=id)live=false
            return live
        }
        fun stateEvent(source:String?,changedWindow:Int,eventUptime:Long,uptime:Long):Boolean{
            // Scoped application activity/popup changes only. Android's IME and
            // Arrow's own nonfocusable overlay are not evidence of an app-window move.
            if(source==pkg && changedWindow>=0 && changedWindow!=id && eventUptime in openedUptime..uptime)live=false
            return live
        }
        companion object {
            fun forAction(r:DeviceActionRequest,before:DeviceObservation,uptime:Long):ReviewWindow?{
                if(r.targetElementId==null && r.type!=DeviceActionType.DISMISS_KEYBOARD)return null
                return ReviewWindow(before.packageName,before.windowId,uptime)
            }
        }
    }

    fun scrollSignalTarget(request:DeviceActionRequest,before:DeviceObservation):DeviceElement?=
        before.elements.filter{it.scrollable}.singleOrNull()?.takeIf{target->
            target.id==request.targetElementId && target.verticalCollection && target.className.isNotBlank() &&
                request.type in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD) &&
                indexedRows(target,safe(before))!=null
        }

    /** Package filtering is owned by the service. Track ambiguous Android setter failures
     * as dirty and try removal again on release. Never retain an event or an input operation. */
    class ScrollEventScope(private val configure:(Boolean)->Boolean){
        private var dirty=false
        fun begin(eligible:Boolean):Boolean{
            if(!eligible || dirty)return false
            dirty=true
            val ok=runCatching{configure(true)}.getOrDefault(false)
            if(!ok)close()
            return ok
        }
        fun close(){
            if(dirty && runCatching{configure(false)}.getOrDefault(false))dirty=false
        }
    }

    /** Call from an existing event/handler schedule. No sleeping, action callback or retry of input.
     * At most 8 samples; two independently sampled matching semantic states for a stable receipt. */
    /** Supplemental continuation proof for one public list. The screen can replace a
     * fragment under an unchanged package/window, often reusing the exact recycler ID and
     * bounds. Never carry scoped authority solely because the same list shape reappeared. */
    private data class Landmark(val id:String,val role:String,val word:String,val box:DeviceBounds,val selected:Boolean)
    private fun landmarks(o:DeviceObservation,list:DeviceElement):Set<Landmark>? {
        if(o.protected || o.multiWindow || o.keyboardVisible || o.loading || !list.scrollable || !list.bounds.valid)return null
        val nodes=safe(o)
        val outside=nodes.filter{n->!n.bounds.overlaps(list.bounds) && n.bounds.valid && n.enabled &&
            !n.editable && !n.scrollable && n.checked==null && n.resourceId.isNotBlank() &&
            AgentScreenPolicy.resourceId(n.resourceId)==n.resourceId &&
            (n.role=="text" && !n.clickable || n.publicTabMember && n.selected)}
            .mapNotNull{n->n.label.lowercase(java.util.Locale.ROOT).takeIf(DeviceScreenProjection::isPublicCaption)
                ?.let {Landmark(n.resourceId,n.role,it,n.bounds,n.selected)}}
        return outside.toSet().takeIf{outside.size in 1..12 && it.size==outside.size}
    }
    fun hasListLandmark(o:DeviceObservation,list:DeviceElement)=landmarks(o,list)!=null
    /** A poll creates this local predicate only for its actual verified result object.
     * It closes over approved structural words + post-scroll receipt, never the screen or input. */
    private fun continuationAfter(request:DeviceActionRequest,source:DeviceObservation,after:DeviceObservation):
        ((DeviceObservation,DeviceElement)->Boolean)? {
        if(request.type !in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD))return null
        val prior=safe(source).singleOrNull{it.id==request.targetElementId} ?: return null
        val next=safe(after).singleOrNull{sameControl(prior,it)} ?: return null
        val chrome=landmarks(source,prior) ?: return null
        if(next.bounds!=prior.bounds || landmarks(after,next)!=chrome)return null
        val owner=after.packageName;val win=after.windowId;val rect=after.bounds;val rot=after.rotation
        val fingerprint=after.fingerprint;val lastId=after.id;val lastMs=after.createdAtMs
        val rid=next.resourceId;val box=next.bounds;val klass=next.className
        return {frame,list->frame.packageName==owner && frame.windowId==win && frame.bounds==rect && frame.rotation==rot &&
            frame.id!=lastId && frame.createdAtMs>lastMs && frame.fingerprint==fingerprint &&
            list.resourceId==rid && list.className==klass && list.bounds==box && landmarks(frame,list)==chrome}
    }
    class Poll(private val request: DeviceActionRequest, private val before: DeviceObservation, private val dispatched: Boolean,
               private val startedAtMs: Long, private val cancelled: () -> Boolean,
               private val matchesResults: ((DeviceObservation,String)->Boolean)? = null,
               private val matchesText: ((DeviceObservation,String,String)->Boolean)? = null) {
        private var scrollSignal:ScrollSignal?=null
        private val scrollSource=scrollSignalTarget(request,before)
        /** Only the active post-dispatch poll can retain this metadata. No event
         * node, text, titles, selected values or raw screen content are read. */
        fun acceptsScrollSignals()=scrollSource!=null && dispatched && closed==null && !stopped(cancelled)
        fun scrollEvent(pkg:String?,window:Int,klass:String?,first:Int,last:Int,count:Int,deltaY:Int,
                        eventUptime:Long,startUptime:Long,uptime:Long,nowMs:Long){
            val target=scrollSource ?: return
            if(!acceptsScrollSignals() || pkg!=before.packageName || window!=before.windowId ||
                klass!=target.className || startUptime<0 || eventUptime !in startUptime..uptime ||
                uptime-eventUptime>400 || nowMs-startedAtMs !in 0L until cutoff(request))return
            val forward=request.type==DeviceActionType.SCROLL_FORWARD
            scrollSignal=if(first in 0..9999 && last in first..9999 && count>last &&
                ((forward && deltaY>0) || (!forward && deltaY<0)))ScrollSignal(first,last,nowMs) else null
        }
        private var continuation:((DeviceObservation,DeviceElement)->Boolean)?=null
        fun takeContinuity(r:DeviceActionRequest,result:DeviceActionResult):((DeviceObservation,DeviceElement)->Boolean)? {
            val proof=continuation;continuation=null
            return proof.takeIf{request===r && closed===result && result.verified && result.executed && !stopped(cancelled)}
        }
        private var samples = 0
        private var lastTime = startedAtMs
        private var lastObserved = startedAtMs
        private var lastId: String? = null
        private data class Stable(val fingerprint:String,val windowId:Int,val rotation:Int,val bounds:DeviceBounds,val keyboardVisible:Boolean,val createdAtMs:Long)
        private var candidate: Stable? = null
        private var priorFacts: List<String> = emptyList()
        private var closed: DeviceActionResult? = null
        private fun close(r:DeviceActionResult):DeviceActionResult { candidate=null;priorFacts=emptyList();scrollSignal=null;closed=r;return r }
        fun sample(after: DeviceObservation?, nowMs: Long): DeviceActionResult? {
            closed?.let { terminal->
                // A historical verified receipt may remain in the task's completed
                // history. Never give it back as a *current* executable result to
                // a queued callback after cancellation, even if scope is restored.
                if(terminal.status!=DeviceStatus.CANCELLED && stopped(cancelled))return close(terminal.copy(
                    status=DeviceStatus.CANCELLED,verified=false,evidence=emptyList(),alternatives=emptyList(),
                    reason="Session stopped; earlier input is not undone"))
                return terminal
            }
            val r = verifyObserved(request,before,after,dispatched,startedAtMs,nowMs,matchesText,matchesResults,scrollSignal,cancelled)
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
                } else if (after.createdAtMs-prev.createdAtMs >= 250L){
                    continuation=continuationAfter(request,before,after)
                    return close(r.copy(evidence=r.evidence+"confirmed_on_second_sample"))
                }
            } else { candidate=null;priorFacts=emptyList() }
            if (samples >= 8 || nowMs-startedAtMs >= cutoff(request)) return close(r.copy(status=DeviceStatus.TIMEOUT,verified=false,
                evidence=emptyList(),reason="Observation budget ended without stable proof"))
            return null
        }
    }
}
