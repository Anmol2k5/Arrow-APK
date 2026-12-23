package dev.arrow.apk

/**
 * Worker-side adapter for a single explicitly reviewed navigation goal. The engine session,
 * package, coordinates, observation handles and user-supplied app content stay local.
 */
internal class DeviceBrain(
    private val engineSession: String,
    private val pkg: String,
    private val destination: String,
    private val read: () -> Pair<String,DeviceObservation>?,
    private val review: (DeviceActionRequest) -> DeviceActionResult?,
) : AgentBrain.Device {
    companion object {
        val goals = listOf("Search","Library","Videos","Albums","Downloads")
        private val intermediate = setOf("Menu","Open menu","More options","Browse","Browse books","Explore","Library","Gallery")
        fun spoken(phrase: String): String? = goals.firstOrNull {
            phrase.equals("open $it",true) || phrase.equals("find $it tab",true) ||
                phrase.equals("$it kholo",true)
        }
    }

    init { require(destination in goals) }
    val goal = if (destination == "Search") "Open the Search field" else "Select the $destination tab"
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var last: DeviceObservation? = null
    private var lastVerified: AgentBrain.Request? = null
    private var attempts = 0

    override fun cancel(session: String) { cancelled = true }
    private fun current(): DeviceObservation? {
        if (cancelled) return null
        val (session, page) = read() ?: return null
        return page.takeIf { !cancelled && session == engineSession && it.packageName == pkg &&
            !it.protected && !it.multiWindow && it.windowId >= 0 && it.bounds.valid &&
            it.elements.none { e -> e.sensitive || e.role in setOf("dialog","web_content","other_field") } }
    }

    private fun eligible(page: DeviceObservation) = page.elements.filter {
        it.packageName == pkg && it.windowId == page.windowId && it.visible && it.enabled &&
            it.bounds.valid && it.bounds.overlaps(page.bounds) && it.source == "accessibility"
    }
    private fun reached(page: DeviceObservation): Boolean {
        val target = eligible(page).singleOrNull { it.label == destination } ?: return false
        return if (destination=="Search") target.editable && target.role == "search_field"
            else target.selected
    }
    private fun buttons(page: DeviceObservation): List<DeviceElement> {
        if (page.keyboardVisible || reached(page)) return emptyList()
        val controls = eligible(page)
        val taps = controls.filter { it.clickable && !it.selected && !it.editable && it.checked == null &&
            "TAP" in it.actions && it.label.isNotBlank() && it.id.startsWith(page.id+":") &&
            controls.count { other -> other.label == it.label } == 1 }
        return if (controls.any { it.label == destination }) taps.filter { it.label == destination }
            else taps.filter { it.label in intermediate }
    }
    override fun observe(session: String, goal: String): AgentBrain.Frame? {
        if (goal != this.goal || owner?.let { it != session } == true) return null
        owner = session
        val page = current() ?: return null
        if (attempts >= 3 && !reached(page)) return null
        last = page
        return AgentBrain.Frame(page.id,"Selected app",page.fingerprint,buttons(page).map {
            AgentBrain.Option(it.id,AgentBrain.Tool.TAP,it.label)
        }, destinationObserved = reached(page))
    }

    override fun execute(request: AgentBrain.Request): AgentBrain.Receipt {
        fun receipt(result: AgentBrain.Outcome) = AgentBrain.Receipt(request,result)
        val old = last ?: return receipt(AgentBrain.Outcome.BLOCKED)
        last = null
        lastVerified = null
        if (cancelled || request.session != owner || request.observation != old.id || ++attempts > 3)
            return receipt(AgentBrain.Outcome.BLOCKED)
        val selected = buttons(old).singleOrNull { it.id == request.key } ?: return receipt(AgentBrain.Outcome.BLOCKED)
        // Inference can outlive the native review TTL. Bind to a fresh equivalent control or replan.
        val fresh = current() ?: return receipt(AgentBrain.Outcome.BLOCKED)
        val button = buttons(fresh).singleOrNull { it.label == selected.label }
        if (button == null || old.windowId != fresh.windowId || old.fingerprint != fresh.fingerprint ||
            old.rotation != fresh.rotation || old.bounds != fresh.bounds || button.bounds != selected.bounds ||
            button.resourceId != selected.resourceId || button.role != selected.role)
            return receipt(AgentBrain.Outcome.STALE_OBSERVATION)
        val expected = when {
            button.label != destination -> DeviceExpected(elementLabel=destination)
            destination == "Search" -> DeviceExpected(keyboardVisible=true)
            else -> DeviceExpected(selectedElement=destination)
        }
        val action = DeviceActionRequest(sessionId=engineSession,actionId=request.action,observationId=fresh.id,
            targetPackage=pkg,type=DeviceActionType.TAP,targetElementId=button.id,expected=expected)
        val result = review(action) ?: return receipt(AgentBrain.Outcome.BLOCKED)
        if (cancelled || result.status == DeviceStatus.CANCELLED) return receipt(AgentBrain.Outcome.CANCELLED)
        if (result.sessionId != engineSession || result.actionId != request.action ||
            result.beforeObservationId != fresh.id || !result.executed || !result.verified ||
            result.status != DeviceStatus.VERIFIED || result.afterObservationId.isNullOrBlank() ||
            result.afterObservationId == fresh.id) return receipt(AgentBrain.Outcome.EXECUTED_UNVERIFIED)
        lastVerified = request
        return receipt(AgentBrain.Outcome.VERIFIED)
    }

    override fun goalMet(goal: String, latest: AgentBrain.Receipt, observation: String): Boolean {
        val prior = last ?: return false
        if (goal != this.goal || latest.request != lastVerified || prior.id != observation || !reached(prior)) return false
        val now = current() ?: return false
        return prior.windowId == now.windowId && prior.rotation == now.rotation && reached(now)
    }
}
