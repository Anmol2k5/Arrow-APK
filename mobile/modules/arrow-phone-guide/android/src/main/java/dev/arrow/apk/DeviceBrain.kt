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
    /** Main-thread history of verified public goals. Holds no model prompts, screen data or actions. */
    class Destinations {
        private var session=""
        private var selection:Any?=null
        private var at=-1L
        private var latest:String?=null
        private var previous:String?=null

        fun clear(){
            latest=null; previous=null; selection=null; session=""; at=-1L
        }
        private fun checkScope(owner:String,grant:Any,now:Long){
            if(owner!=session || grant!==selection || at<0 || now-at !in 0L until 90_000L)clear()
        }
        fun verified(owner:String,grant:Any,destination:String,now:Long){
            checkScope(owner,grant,now)
            if(owner.isBlank() || destination !in goals || now<0)return
            if(destination!=latest){previous=latest;latest=destination}
            at=now; session=owner; selection=grant
        }
        fun resolve(phrase:String,owner:String,grant:Any,now:Long):String? {
            checkScope(owner,grant,now)
            return when(phrase.lowercase(java.util.Locale.ROOT)){
                "open the previous tab","go back to the previous tab","previous tab","pichla tab kholo","पिछला टैब खोलो" -> previous
                "open that tab again","open it again","same tab","wahi tab kholo","वही टैब खोलो" -> latest
                else -> null
            }
        }
    }

    companion object {
        val goals = listOf("Search","Library","Videos","Albums","Downloads")
        private val intermediate = setOf("Menu","Open menu","More options","Browse","Browse books","Explore","Library","Gallery")
        // Only exact public vocabulary. Never map arbitrary user text or observed private strings.
        private val keywords = mapOf(
            "Search" to listOf("search","search field","search box","सर्च","खोज"),
            "Library" to listOf("library","लाइब्रेरी"), "Videos" to listOf("videos","वीडियो"),
            "Albums" to listOf("albums","एल्बम"), "Downloads" to listOf("downloads","डाउनलोड"))
        fun spoken(phrase: String): String? {
            if (phrase.length !in 1..80 || phrase.any(Char::isISOControl)) return null
            val s = phrase.trim().lowercase(java.util.Locale.ROOT).replace(Regex(" +"), " ")
            return keywords.entries.singleOrNull { (_, names) -> names.any { name ->
                s in setOf("open $name","open $name tab","find $name tab","$name kholo",
                    "$name tab kholo","$name खोलो","$name टैब खोलो")
            } }?.key
        }
        private fun meaning(label: String) = when(label) {
            "Search button", "Search field", "Search box", "Search bar", "सर्च", "खोज", "खोजें" -> "Search"
            "लाइब्रेरी" -> "Library"
            "मेन्यू", "Open menu" -> "Menu"
            else -> label
        }
    }

    init { require(destination in goals) }
    val goal = if (destination == "Search") "Open the Search field" else "Select the $destination tab"
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var last: DeviceObservation? = null
    private var lastVerified: AgentBrain.Request? = null
    private var attempts = 0
    private val liveReads = mutableSetOf<String>() // bounded by the short goal budget; receipt IDs never leave native
    private var newestRead = -1L

    override fun cancel(session: String) { cancelled = true }
    private fun current(): DeviceObservation? {
        if (cancelled) return null
        val (session, page) = read() ?: return null
        if (cancelled || session != engineSession || page.packageName != pkg || page.protected ||
            page.multiWindow || page.windowId < 0 || !page.bounds.valid || page.id.isBlank() ||
            page.fingerprint.isBlank() || page.createdAtMs < 0 || page.createdAtMs < newestRead ||
            page.elements.size !in 1..220 || page.elements.any { it.sensitive ||
                it.role in setOf("dialog","web_content","other_field") || !it.id.startsWith(page.id + ":") } ||
            page.elements.distinctBy { it.id }.size != page.elements.size ||
            liveReads.size >= 32 || !liveReads.add(page.id)) return null
        newestRead = page.createdAtMs
        return page
    }

    private fun eligible(page: DeviceObservation) = page.elements.filter {
        it.packageName == pkg && it.windowId == page.windowId && it.visible && it.enabled &&
            it.bounds.valid && it.bounds.overlaps(page.bounds) && it.source == "accessibility"
    }
    private fun achievedTarget(page: DeviceObservation): DeviceElement? {
        val matching = eligible(page).filter { meaning(it.label) == destination }
        // Toolbars may keep their search icon next to the now-visible editor. The goal is one
        // genuine enabled search editor, not the presence of (or only) a button named Search.
        return if (destination == "Search") matching.singleOrNull { it.editable && it.role == "search_field" }
            else matching.singleOrNull()?.takeIf { it.selected && !it.editable && it.checked == null && it.role == "button" }
    }
    private fun reached(page: DeviceObservation) = achievedTarget(page) != null
    private fun buttons(page: DeviceObservation): List<DeviceElement> {
        if (page.keyboardVisible || reached(page)) return emptyList()
        val controls = eligible(page)
        val taps = controls.filter { it.clickable && !it.selected && !it.editable && it.checked == null &&
            "TAP" in it.actions && it.label.isNotBlank() && it.id.startsWith(page.id+":") &&
            controls.count { other -> meaning(other.label) == meaning(it.label) } == 1 }
        return if (controls.any { meaning(it.label) == destination }) taps.filter { meaning(it.label) == destination }
            else taps.filter { meaning(it.label) in intermediate }
    }
    override fun observe(session: String, goal: String): AgentBrain.Frame? {
        if (goal != this.goal || owner?.let { it != session } == true) return null
        owner = session
        val page = current() ?: return null
        if (attempts >= 3 && !reached(page)) return null
        last = page
        return AgentBrain.Frame(page.id,"Selected app",page.fingerprint,buttons(page).map {
            AgentBrain.Option(it.id,AgentBrain.Tool.TAP,meaning(it.label))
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
            meaning(button.label) != destination -> DeviceExpected(elementLabel=destination)
            destination == "Search" -> DeviceExpected(keyboardVisible=true)
            else -> DeviceExpected(selectedElement=button.label)
        }
        val action = DeviceActionRequest(sessionId=engineSession,actionId=request.action,observationId=fresh.id,
            targetPackage=pkg,type=DeviceActionType.TAP,targetElementId=button.id,expected=expected)
        val result = review(action) ?: return receipt(AgentBrain.Outcome.BLOCKED)
        if (cancelled) return receipt(AgentBrain.Outcome.CANCELLED)
        if (result.sessionId != engineSession || result.actionId != request.action ||
            (result.beforeObservationId != null && result.beforeObservationId != fresh.id))
            return receipt(AgentBrain.Outcome.EXECUTED_UNVERIFIED)
        if (result.status == DeviceStatus.CANCELLED) return receipt(AgentBrain.Outcome.CANCELLED)
        // Native pre-dispatch rejections carry request/session IDs but may have no observation ID.
        // Never replan or retry an action that may already have run, even for STALE or NO_CHANGE.
        if (!result.executed && !result.verified) return receipt(when (result.status) {
            DeviceStatus.STALE_OBSERVATION -> AgentBrain.Outcome.STALE_OBSERVATION
            DeviceStatus.TARGET_NOT_FOUND -> AgentBrain.Outcome.TARGET_NOT_FOUND
            DeviceStatus.BLOCKED, DeviceStatus.APP_CHANGED, DeviceStatus.PERMISSION_REQUIRED,
            DeviceStatus.UNSUPPORTED -> AgentBrain.Outcome.BLOCKED
            else -> AgentBrain.Outcome.FAILED
        })
        val afterId = result.afterObservationId
        if (result.beforeObservationId != fresh.id || !result.executed || !result.verified ||
            result.status != DeviceStatus.VERIFIED || afterId.isNullOrBlank() || !liveReads.add(afterId))
            return receipt(AgentBrain.Outcome.EXECUTED_UNVERIFIED)
        lastVerified = request
        return receipt(AgentBrain.Outcome.VERIFIED)
    }

    override fun goalMet(goal: String, latest: AgentBrain.Receipt, observation: String): Boolean {
        if (latest.outcome != AgentBrain.Outcome.VERIFIED || latest.request != lastVerified) return false
        return independentlyReached(goal, observation)
    }

    override fun alreadyAtGoal(goal: String, observation: String) =
        attempts == 0 && lastVerified == null && independentlyReached(goal, observation)

    private fun independentlyReached(goal: String, observation: String): Boolean {
        val prior = last ?: return false
        if (goal != this.goal || prior.id != observation) return false
        val first = achievedTarget(prior) ?: return false
        val now = current() ?: return false
        val second = achievedTarget(now) ?: return false
        return !cancelled && prior.windowId == now.windowId && prior.rotation == now.rotation &&
            prior.bounds == now.bounds && prior.widthPx == now.widthPx && prior.heightPx == now.heightPx &&
            prior.fingerprint == now.fingerprint && first.resourceId == second.resourceId &&
            first.label == second.label && first.role == second.role && first.bounds == second.bounds
    }
}
