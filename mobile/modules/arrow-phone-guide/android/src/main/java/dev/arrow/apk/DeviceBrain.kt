package dev.arrow.apk

/**
 * Worker-side adapter for a single explicitly reviewed navigation goal. The engine session,
 * package, coordinates, observation handles and user-supplied app content stay local.
 */
internal class DeviceBrain(
    private val engineSession: String,
    private val pkg: String,
    private val destination: String,
    private val structuralScope:VoiceChoiceCohort.Binding?,
    private val read: () -> Pair<String,DeviceObservation>?,
    private val review: (DeviceActionRequest) -> DeviceActionResult?,
) : AgentBrain.Device {
    constructor(engineSession:String,pkg:String,destination:String,read:()->Pair<String,DeviceObservation>?,
        review:(DeviceActionRequest)->DeviceActionResult?):this(engineSession,pkg,destination,null,read,review)
    // The reviewed role is authoritative even when its caption happens to be
    // a legacy destination. Never downgrade an enrolled tab to a loose button.
    private val structuralGoal=destination !in goals || structuralScope?.structuralName(destination)==true
    private fun goalMember(e:DeviceElement)=meaning(e.label)==destination && (!structuralGoal||e.publicTabMember)
    /** Main-thread history of verified public goals. Holds no model prompts, screen data or actions. */
    class Destinations {
        private var session=""
        private var selection:Any?=null
        private var at=-1L
        private var windowId=-1
        private data class Reference(val name:String,val verifiedAt:Long) {
            fun fresh(now:Long) = now-verifiedAt in 0L until 90_000L
        }
        private var latest:Reference?=null
        private var previous:Reference?=null

        fun clear(){
            latest=null; previous=null; selection=null; session=""; at=-1L; windowId=-1
        }
        private fun checkScope(owner:String,grant:Any,now:Long,window:Int){
            if(window<0 || window!=windowId || owner!=session || grant!==selection || at<0 || now-at !in 0L until 90_000L)clear()
        }
        fun verified(owner:String,grant:Any,destination:String,now:Long,window:Int=-1,
            pkg:String?=null,structural:VoiceChoiceCohort.Binding?=null){
            checkScope(owner,grant,now,window)
            // Exact privately named tab words have no place in recall, history or learned routes.
            if(structural?.authored!=null){clear();return}
            if(owner.isBlank() || now<0 || window<0)return
            if(destination !in goals && (pkg==null || structural?.sameWindow(owner,pkg,window)!=true ||
                !structural.structuralName(destination))){
                // A newly verified but unrepresentable destination cannot leave a stale
                // previous goal masquerading as the last thing the user selected.
                clear();return
            }
            previous=previous?.takeIf { it.fresh(now) }
            if(destination!=latest?.name)previous=latest?.takeIf { it.fresh(now) }
            latest=Reference(destination,now)
            at=now; session=owner; selection=grant; windowId=window
        }
        // Recovery of a previous tab must never silently switch from local-only
        // to a remote provider, nor reuse a registration that was revoked.
        fun followUp(phrase:String,owner:String,permitted:List<Any>,now:Long,window:Int):Pair<String,Any>? {
            val grant=selection ?: return null
            if(permitted.none { it===grant }){ clear();return null }
            return resolve(phrase,owner,grant,now,window)?.let { it to grant }
        }
        // Probing a local route must not revoke a different reviewed provider's reference.
        fun localReference(phrase:String,owner:String,grant:Any,now:Long,window:Int):String? =
            if(selection===grant)resolve(phrase,owner,grant,now,window) else null
        fun resolve(phrase:String,owner:String,grant:Any,now:Long,window:Int=-1):String? {
            checkScope(owner,grant,now,window)
            val words=voiceWords(phrase) ?: return null
            return when(words){
                "open the previous tab","go back to the previous tab","go back to that earlier tab","previous tab",
                "pichla tab kholo","pichle tab par jao","पिछला टैब खोलो","पिछले टैब पर जाओ" -> previous
                "open that tab again","open it again","same tab","go to the same tab","wahi tab kholo","usi tab par jao",
                "वही टैब खोलो","उसी टैब पर जाओ" -> latest
                else -> null
            }?.takeIf { it.fresh(now) }?.name
        }
    }

    /** One visible, one-use review. An app, window, session, provider, or transition away
     * and back invalidates it. It authorizes asking about this goal, never an action. */
    class ReplacementReview(val old:String,val next:String,val pkg:String,private val session:String,
            private val grant:Any,private val window:Int,private val epoch:Long,private val issued:Long) {
        private var spent=false
        init { require(old in goals && next in goals && old!=next && pkg.isNotBlank() && session.isNotBlank() && window>=0) }
        fun claim(currentPackage:String,owner:String?,selection:Any?,currentWindow:Int,currentEpoch:Long,now:Long):Boolean {
            if(spent)return false
            spent=true
            return currentPackage==pkg && owner==session && selection===grant && window==currentWindow &&
                epoch==currentEpoch && now-issued in 0L until 12_000L
        }
    }

    companion object {
        private val intermediate = DevicePublicNavigation.intermediate
        private val keywords = DevicePublicNavigation.words
        val goals = keywords.keys.toList()
        private fun voiceWords(phrase:String):String?{
            if(phrase.length !in 1..120 || phrase.any { it.isISOControl() || it.category==CharCategory.FORMAT ||
                    it.category==CharCategory.LINE_SEPARATOR || it.category==CharCategory.PARAGRAPH_SEPARATOR })return null
            return phrase.trim().lowercase(java.util.Locale.ROOT).trimEnd('!','?','.','।').trim()
                .replace(Regex(" +")," ").removePrefix("hey arrow, ").removePrefix("please ").removePrefix("कृपया ")
        }
        private fun publicName(words:String):String?=keywords.entries.singleOrNull { (_,names)-> words in names }?.key
        private val indirect=Regex("""(?:(?:could|can|may) (?:we|i) |i(?:'d|’d| would) like to |i want to |let's |let us )?(?:look at|view|see|visit|navigate to|switch over to|bring up|head to|go into|take me to|show me|open|switch to|go to) (?:the )?([\p{L}\p{M} ]{1,32}?)(?: tab| section| area| page)?(?: here| in this app| on this screen)?""")
        private val indirectHindi=Regex("""(?:क्या )?(?:आप )?(?:मुझे )?([\p{L}\p{M} ]{1,32}?)(?: वाला हिस्सा| टैब| सेक्शन)? (?:दिखा सकते हो|दिखा सकते हैं|खोल सकते हो|खोल सकते हैं|दिखाइए|खोलिए)""")
        // Return a semantic position, not a caption or an action handle. The grammar
        // must consume the user's entire request; never select a tab using a word
        // inside a conditional, compound instruction or untrusted accessibility label.
        private val positionWords=mapOf(
            "first" to listOf("first","1st","pehla","pahla","पहला","पहले"),
            "second" to listOf("second","2nd","doosra","dusra","दूसरा","दूसरे"),
            "third" to listOf("third","3rd","teesra","तीसरा","तीसरे"),
            "fourth" to listOf("fourth","4th","chautha","चौथा","चौथे"),
            "last" to listOf("last","aakhri","akhri","आखिरी","अंतिम"),
            "next" to listOf("next","agla","agle","अगला","अगले"),
            "left" to listOf("left","baaya","baaye","बायाँ","बाएँ","बाएं"),
            "right" to listOf("right","daaya","daaye","दायाँ","दाएँ","दाएं"),
            "above" to listOf("upper","upar","ऊपर"), "below" to listOf("lower","neeche","नीचे"))
        private val positions=positionWords.flatMap{(key,terms)->terms.map{it to key}}.toMap()
        private val relative=Regex("""(?:(?:go to|select|open|switch to) (?:the )?)?([\p{L}\p{M}0-9]+)(?: hand)? tab(?: please)?""")
        private val relativeHindi=Regex("""(?:ab |अब )?([\p{L}\p{M}]+)(?: wala| वाला)? (?:tab|टैब)(?: (?:kholo|dikhao|chuno|par jao|पर जाओ|खोलो|दिखाओ|चुनो))?""")
        private val adjacent=Regex("""(?:(?:go to|select|open|switch to) (?:the )?)?tab (?:immediately |just )?(?:(?:to (?:the )?)?(left|right)(?: of)|((?:above|below))) (?:this|the current|the selected)(?: one| tab)?""")
        private val adjacentHindi=Regex("""(?:is|इस) (?:tab|टैब) (?:ke|के) ([\p{L}\p{M}]+)(?: wala| वाला)? (?:tab|टैब)(?: (?:kholo|kholein|खोलो|खोलें|dikhao|दिखाओ))?""")
        fun relativeTab(raw:String):String? {
            val words=voiceWords(raw) ?: return null
            adjacent.matchEntire(words)?.let { return it.groupValues[1].ifEmpty { it.groupValues[2] } }
            val spatial=setOf("left","right","above","below")
            adjacentHindi.matchEntire(words)?.let { return positions[it.groupValues[1]]?.takeIf(spatial::contains) }
            val token=(relative.matchEntire(words) ?: relativeHindi.matchEntire(words))?.groupValues?.get(1)
            return positions[token]?.takeUnless(spatial::contains)
        }
        // A contrast can exclude a known public caption, never grant a new destination.
        // Keep the complete phrase anchored so a second instruction cannot be discarded.
        private val preferenceRequest=Regex("""(?:i prefer|i want|i(?:'d|’d| would) like|show me|open|go to|switch to) (?:the )?([\p{L}\p{M} ]{1,32}?)(?: tab| section| page| area)? (?:instead of|over|rather than) (?:the )?([\p{L}\p{M} ]{1,32}?)(?: tab| section| page| area)?""")
        private fun commandDestination(words:String):String? {
            // Resolve a complete request, never a keyword somewhere in a longer instruction.
            val w=words.removePrefix("could you ").removePrefix("can you ").removeSuffix(" please")
            preferenceRequest.matchEntire(w)?.let { match ->
                val (wanted,excluded)=match.destructured
                val target=publicName(wanted) ?: return null
                val other=publicName(excluded)
                return target.takeIf { other!=target && (other!=null || DeviceScreenProjection.isPublicCaption(excluded)) }
            }
            indirect.matchEntire(w)?.let { return publicName(it.groupValues[1]) }
            indirectHindi.matchEntire(w)?.let { return publicName(it.groupValues[1]) }
            // Whole public noun-phrase equality; never harvest a matching word out of an
            // unrelated, negative, conditional or compound request.
            val prefix=listOf("take me to ","switch to ","go to ","show me ","open ","find ")
                .firstOrNull { w.startsWith(it) }
            if(prefix!=null)return publicName(w.removePrefix(prefix).removePrefix("the ").removeSuffix(" tab"))
            val suffix=listOf(" tab kholo"," टैब खोलो"," खोल दीजिए"," पर जाओ"," par jao"," dikhao"," दिखाओ"," kholo"," खोलो")
                .firstOrNull { w.endsWith(it) } ?: return null
            return publicName(w.removeSuffix(suffix).removePrefix("mujhe ").removePrefix("मुझे "))
        }
        // Parse only the user's explicit tab reference, not an app catalogue entry. Neither
        // these words nor the locale can mint a target. The current projected TabWidget
        // must expose exactly one eligible public member with this wording after local review.
        private val explicitTab=Regex("""(?:open|select|show me|show|switch to|go to|take me to|navigate to|visit) (?:the )?([\p{L}\p{M} ]{1,32}?) (?:tab|section|page)(?: in this app| here)?""")
        private val explicitTabHi=Regex("""(?:mujhe |मुझे )?([\p{L}\p{M} ]{1,32}?) (?:tab|टैब|section|सेक्शन|पेज) (?:kholo|dikhao|par jao|खोलो|दिखाओ|पर जाओ)""")
        fun observedTabWords(raw:String):String? = if(spoken(raw)==null)explicitTabWords(raw) else null
        fun explicitTabWords(raw:String):String?{
            val phrase=voiceWords(raw) ?: return null
            if(!BuddyVoiceChoice.planEligible(phrase))return null
            if(Regex("""(?:^| )(?:and|then|aur|phir|और|फिर|or|या)(?: |$)""").containsMatchIn(phrase))return null
            val command=phrase.removePrefix("could you ").removePrefix("can you ").removeSuffix(" please")
            return (explicitTab.matchEntire(command) ?: explicitTabHi.matchEntire(command))?.groupValues?.get(1)
                ?.trim()?.takeIf{it.isNotEmpty() && AgentScreenPolicy.permittedLabel(it)}
        }
        /** A running task can only be replaced by an explicit request, not by "actually",
         * a new noun, or another compound utterance. The replacement still has no approval. */
        fun replacement(phrase:String):String? {
            val s=voiceWords(phrase) ?: return null
            val prefix=listOf("replace the current goal with ","replace current goal with ","replace this goal with ",
                "current goal badalkar ","इस लक्ष्य को बदलकर ").firstOrNull { s.startsWith(it) } ?: return null
            val name=s.removePrefix(prefix)
            return commandDestination(name) ?: publicName(name)
        }
        fun spoken(phrase: String): String? {
            val s=voiceWords(phrase) ?: return null
            commandDestination(s)?.let { return it }
            // A self-correction replaces (never executes) an unstarted goal. Both sides
            // must independently name valid public destinations. No screen data or active
            // action is used to guess which noun the speaker meant.
            val parts=s.split(Regex("""(?:,? no,? i mean |,? actually,? | नहीं,? बल्कि | nahi,? balki )"""))
            if(parts.size!=2)return null
            val old=commandDestination(parts[0]) ?: publicName(parts[0]) ?: return null
            val next=commandDestination(parts[1]) ?: publicName(parts[1]) ?: return null
            return next.takeIf { it!=old }
        }
        private fun meaning(label:String)=DevicePublicNavigation.meaning(label)
    }

    /** The alternative is authorized only for THIS *visible* screen, not for a claim that the
     * primary is unavailable in the app. Primary present but disabled/ambiguous is not absence. */
    data class VisibleAlternative(val preferred:String,val otherwise:String,val selectedCondition:String?=null) {
        init { require(preferred!=otherwise && preferred in goals && otherwise in goals &&
            (selectedCondition==null || selectedCondition in goals) && "Search" !in listOf(preferred,otherwise,selectedCondition)) }
        val reviewLabel get()=if(selectedCondition==null)"$preferred if visible, otherwise $otherwise"
            else "If $selectedCondition is selected, $preferred; otherwise $otherwise"
        data class Bound(val rule:VisibleAlternative,val owner:String,val pkg:String,val window:Int,val rotation:Int,
            val viewport:DeviceBounds,val layout:String,val destination:String,val bounds:DeviceBounds,val resource:String)
        fun bind(session:String,pkg:String,p:DeviceObservation):Bound? {
            if(session.isBlank() || !AgentScreenPolicy.allowedPackage(pkg) || p.packageName!=pkg || p.windowId<0 ||
                p.protected || p.multiWindow || p.keyboardVisible || !p.bounds.valid || p.fingerprint.isBlank() ||
                p.elements.size !in 1..220 || p.elements.distinctBy { it.id }.size!=p.elements.size ||
                p.elements.any { it.id.isBlank() || it.sensitive || it.packageName!=pkg || it.windowId!=p.windowId ||
                it.role in setOf("dialog","web_content","other_field","progress") || it.className=="android.widget.ProgressBar" })return null
            val visible=p.elements.filter { it.visible && it.bounds.valid && it.bounds.overlaps(p.bounds) }
            fun label(e:DeviceElement)=DevicePublicNavigation.goal(e.label)
            val first=visible.filter { label(it)==preferred }
            val usePreferred=if(selectedCondition==null)first.isNotEmpty() else {
                val indicator=visible.singleOrNull { label(it)==selectedCondition } ?: return null
                fun trustworthy(e:DeviceElement)=e.enabled && e.role=="button" && e.source=="accessibility" &&
                    !e.editable && e.checked==null && (e.selected || (e.clickable && "TAP" in e.actions))
                if(!trustworthy(indicator))return null
                // A missing selected flag is not proof of the negative branch. Require a unique
                // positively selected public destination. Conflicting/unknown selections abstain.
                val selected=visible.singleOrNull { it.selected } ?: return null
                if(!trustworthy(selected) || label(selected) !in goals)return null
                selected.id==indicator.id
            }
            val candidates=if(usePreferred)first else visible.filter { label(it)==otherwise }
            val target=candidates.singleOrNull() ?: return null
            if(!target.enabled || target.editable || target.checked!=null || target.role!="button" ||
                target.source!="accessibility" || (!target.selected && (!target.clickable || "TAP" !in target.actions)))return null
            // An overlapping second actionable element may intercept the foreground tap. Container
            // surface overlap is common, so distinguish actionable buttons from inert layout views.
            if(visible.any{it.id!=target.id && it.role=="button" && it.clickable && it.enabled && it.bounds.overlaps(target.bounds)})return null
            return Bound(this,session,pkg,p.windowId,p.rotation,p.bounds,p.fingerprint,
                if(usePreferred)preferred else otherwise,target.bounds,target.resourceId)
        }
        companion object {
            // Unsupported branches are still conditional: do not drop a predicate and send its
            // words to a provider or the general launcher as an unconditional command.
            @JvmStatic fun conditionalRequest(phrase:String):Boolean {
                val w=voiceWords(phrase) ?: return false
                val words=w.replace(',', ' ').split(' ').filter(String::isNotEmpty).toSet()
                return words.any{it in setOf("if","agar","अगर","dikhe","दिखे")} &&
                    words.any{it in setOf("otherwise","else","warna","वरना")}
            }
            fun parse(phrase:String):VisibleAlternative? {
                val w=voiceWords(phrase) ?: return null
                val conditional=Regex("""if (?:the )?(.+?)(?: tab)? is selected,? (?:open|select|show) (.+?)(?: tab)?,? (?:otherwise|else) (?:open |select |show )?(.+?)(?: tab)?""").matchEntire(w)
                    ?: Regex("""(?:agar|अगर) (.+?) (?:selected hai|चुना है|चुना हुआ है) (?:to|तो) (.+?) (?:kholo|खोलो),? (?:warna|वरना) (.+?) (?:kholo|खोलो)""").matchEntire(w)
                if(conditional!=null){
                    val labels=conditional.groupValues.drop(1).map{DevicePublicNavigation.goal(it) ?: return null}
                    return if("Search" !in labels && labels[1]!=labels[2])VisibleAlternative(labels[1],labels[2],labels[0]) else null
                }
                val m=Regex("""(?:open|select|show) (.+?)(?: tab)? if visible,? (?:otherwise|else) (?:open |select |show )?(.+?)(?: tab)?""").matchEntire(w)
                    ?: Regex("""(.+?) (?:dikhe to kholo|दिखे तो खोलो),? (?:warna|वरना) (.+?) (?:kholo|खोलो)""").matchEntire(w)
                    ?: return null
                val a=DevicePublicNavigation.goal(m.groupValues[1]) ?: return null
                val b=DevicePublicNavigation.goal(m.groupValues[2]) ?: return null
                return if(a!=b && a!="Search" && b!="Search")VisibleAlternative(a,b) else null
            }
        }
    }
    private var nomination:VoiceChoiceCohort.Binding?=null
    fun requireVoiceNomination(binding:VoiceChoiceCohort.Binding):Boolean {
        if(owner!=null||nomination!=null||condition!=null||preference!=null||
            !binding.matchesOwner(engineSession,pkg)||destination !in binding.labels)return false
        nomination=binding;return true
    }
    private var condition:VisibleAlternative.Bound?=null
    fun requireVisible(bound:VisibleAlternative.Bound):Boolean {
        if(owner!=null || nomination!=null || condition!=null || bound.owner!=engineSession || bound.pkg!=pkg || bound.destination!=destination)return false
        condition=bound;return true
    }
    /** Only these reviewed public alternatives and opaque scope metadata cross to the local panel. */
    data class RouteChoice(val owner:String,val pkg:String,val goal:String,val window:Int,
        val rotation:Int,val bounds:DeviceBounds,val fingerprint:String,val alternatives:List<String>)
    @Volatile var alternatives:RouteChoice?=null;private set
    class MenuMemory {
        private var saved:Pair<RouteChoice,String>?=null
        private var at=0L
        @Synchronized fun clear(){saved=null}
        @Synchronized fun remember(adapter:DeviceBrain,now:Long){
            saved=adapter.preference?.takeIf { adapter.proofWindow==it.first.window &&
                adapter.manualMenuVerified && !adapter.cancelled && adapter.lastVerified!=null }
            at=now
        }
        @Synchronized fun take(choice:RouteChoice,now:Long):String? {
            val hint=saved ?: return null
            saved=null
            return hint.second.takeIf { now-at in 0L until 60_000L && hint.first==choice }
        }
    }
    private var manualMenuVerified=false
    private var recall:((RouteChoice)->String?)?=null
    fun recallOnce(read:(RouteChoice)->String?){check(owner==null);recall=read}
    private var preference:Pair<RouteChoice,String>?=null
    fun prefer(choice:RouteChoice,label:String):Boolean {
        if(choice.owner!=engineSession || choice.pkg!=pkg || choice.goal!=destination ||
            label !in choice.alternatives || choice.alternatives.size !in 2..3)return false
        preference=choice to label;return true
    }
    init { require(destination in goals || (structuralScope?.matchesOwner(engineSession,pkg)==true &&
        structuralScope.structuralName(destination))) }
    val goal = if (destination == "Search") "Open the Search field" else "Select the $destination tab"
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var last: DeviceObservation? = null
    private var lastVerified: AgentBrain.Request? = null
    // Count only possible inputs. AgentBrain independently budgets rejected proposals.
    private var inputs = 0
    private val couldHaveDispatched get() = inputs > 0
    private var scrolled = false
    private var sourceWindow:Int?=null
    // Only a verified new native route may pin the next review. This is never an
    // approval, nor a hint to try a different control if the expected route disappears.
    private var pendingRoute:String?=null
    private var routeFrame:String?=null
    private var discoveredRoute=false
    private val liveReads = mutableSetOf<String>() // bounded by the short goal budget; receipt IDs never leave native
    private var newestRead = -1L

    @Volatile private var proofWindow = -1
    fun verifiedWindow() = if(cancelled) -1 else proofWindow

    override val localOnly:Boolean get()=structuralScope?.authored!=null
    override fun contract(goal:String)=AgentBrain.Contract.DESTINATION
    override fun cancel(session: String) { cancelled = true }
    // Runs on the planner worker. A visible loading indicator can leave stale controls
    // underneath it. Spend at most four short waits per goal without sending a model request.
    private var waits=0
    private fun current(): DeviceObservation? {
        val first=sample() ?: return null
        var page=first
        while(page.elements.any { it.visible && (it.role=="progress" || it.className=="android.widget.ProgressBar") &&
                (it.label=="Loading" || it.description=="Loading") }){
            if(cancelled || waits++>=4)return null
            try { Thread.sleep(200) } catch(_:InterruptedException){
                Thread.currentThread().interrupt()
                return null
            }
            page=sample() ?: return null
            if(page.windowId!=first.windowId || page.bounds!=first.bounds || page.rotation!=first.rotation)return null
        }
        return page
    }
    private fun sample(): DeviceObservation? {
        if (cancelled) return null
        val (session, page) = read() ?: return null
        if (cancelled || session != engineSession || page.packageName != pkg || page.protected ||
            structuralGoal && structuralScope?.sameStructuralFrame(session,page)!=true ||
            page.multiWindow || page.windowId < 0 || (sourceWindow!=null && page.windowId!=sourceWindow) ||
            !page.bounds.valid || page.id.isBlank() ||
            page.fingerprint.isBlank() || page.createdAtMs < 0 || page.createdAtMs < newestRead ||
            page.elements.size !in 1..220 || page.elements.any { it.sensitive ||
                it.role in setOf("dialog","web_content","other_field") || !it.id.startsWith(page.id + ":") } ||
            page.elements.distinctBy { it.id }.size != page.elements.size ||
            liveReads.size >= 32 || !liveReads.add(page.id)) return null
        val offered=nomination
        if(!couldHaveDispatched && offered!=null && !offered.matches(engineSession,page))return null
        val bound=condition
        if(!couldHaveDispatched && bound!=null && bound.rule.bind(engineSession,pkg,page)!=bound)return null
        sourceWindow=page.windowId
        newestRead = page.createdAtMs
        return page
    }

    private fun eligible(page: DeviceObservation) = page.elements.filter {
        it.packageName == pkg && it.windowId == page.windowId && it.visible && it.enabled &&
            it.bounds.valid && it.bounds.overlaps(page.bounds) && it.source == "accessibility"
    }
    private fun achievedTarget(page: DeviceObservation): DeviceElement? {
        val matching = eligible(page).filter { meaning(it.label) == destination }
        if(structuralGoal && matching.singleOrNull()?.publicTabMember!=true)return null
        // Toolbars may keep their search icon next to the now-visible editor. The goal is one
        // genuine enabled search editor, not the presence of (or only) a button named Search.
        return if (destination == "Search") matching.singleOrNull { it.editable && it.role == "search_field" }
            else matching.singleOrNull()?.takeIf { it.selected && !it.editable && it.checked == null && it.role == "button" }
    }
    private fun reached(page: DeviceObservation) = achievedTarget(page) != null
    private data class Candidate(val element:DeviceElement, val type:DeviceActionType,
                                 val tool:AgentBrain.Tool, val label:String) {
        val key get() = element.id + "/" + type.name
    }

    private fun candidates(page: DeviceObservation): List<Candidate> {
        if (page.keyboardVisible || reached(page)) return emptyList()
        val controls = eligible(page)
        pendingRoute?.let{expected->
            val eligible=controls.singleOrNull{meaning(it.label) in intermediate} ?: return emptyList()
            if(page.fingerprint!=routeFrame || meaning(eligible.label)!=expected || !eligible.clickable || eligible.selected ||
                eligible.editable || eligible.checked!=null || eligible.role!="button" || eligible.scrollable ||
                eligible.resourceId.isBlank() || "TAP" !in eligible.actions ||
                controls.any{it.id!=eligible.id && it.clickable && it.bounds.overlaps(eligible.bounds)} ||
                controls.any{meaning(it.label)==destination}) return emptyList()
            return listOf(Candidate(eligible,DeviceActionType.TAP,AgentBrain.Tool.TAP,expected))
        }
        val direct = controls.any { meaning(it.label) == destination }
        // Never explore, scroll or guess an alternate control for a user-reviewed
        // non-catalogue structural tab. Its unique role must still exist on this page.
        if(structuralGoal && controls.singleOrNull{meaning(it.label)==destination}?.let(::goalMember)!=true)
            return emptyList()
        val taps = controls.filter { it.clickable && !it.selected && !it.editable && it.checked == null &&
            "TAP" in it.actions && it.label.isNotBlank() &&
            (if (direct) goalMember(it) else meaning(it.label) in intermediate) &&
            controls.count { other -> meaning(other.label) == meaning(it.label) } == 1
        }.map { Candidate(it,DeviceActionType.TAP,AgentBrain.Tool.TAP,meaning(it.label)) }
        // Never scroll away from a visible or ambiguous goal. Reserve one decision for its selection.
        if (direct || scrolled || inputs>=2) return taps
        val list=controls.singleOrNull { it.scrollable } ?: return taps
        if (list.editable || list.checked!=null || list.clickable || list.role!="list" ||
            list.className=="android.widget.HorizontalScrollView") return taps
        // Use precisely the same preconditions as post-action directional proof.
        // In particular anonymous rows require official single-column semantics.
        if(!DeviceActionVerifier.canTrackVerticalRows(page,list))return taps
        return buildList {
            addAll(taps)
            if ("SCROLL_FORWARD" in list.actions)
                add(Candidate(list,DeviceActionType.SCROLL_FORWARD,AgentBrain.Tool.FORWARD,"Scroll list down"))
            if ("SCROLL_BACKWARD" in list.actions)
                add(Candidate(list,DeviceActionType.SCROLL_BACKWARD,AgentBrain.Tool.BACKWARD,"Scroll list up"))
        }
    }
    override fun observe(session: String, goal: String): AgentBrain.Frame? {
        if (goal != this.goal || owner?.let { it != session } == true) return null
        owner = session
        val page = current() ?: return null
        if (inputs >= 3 && !reached(page)) return null
        last = page
        val available = candidates(page)
        val exact = available.singleOrNull()?.takeIf { it.type == DeviceActionType.TAP && it.label == destination }
        // A sole semantic Menu/Browse is a reversible *proposed* route, not evidence
        // that it contains the goal. Only an independently revealed destination verifies
        // the hop. Never pick an arbitrary tab, scroll direction or one of two menus.
        val navigators = eligible(page).filter { it.clickable && !it.selected &&
            !it.editable && it.checked == null && meaning(it.label) in intermediate }
        val menuOptions=available.filter{it.tool==AgentBrain.Tool.TAP && it.label in setOf("Menu","Browse","More options")}
        // Duplicate synonyms or additional plausible controls are not a safe chooser.
        val labels=menuOptions.map { it.label }
        val chooser=if(exact==null && !reached(page) && inputs==0 && labels.size in 2..3 &&
            labels.distinct().size==labels.size && navigators.size==menuOptions.size &&
            menuOptions.indices.none { i->(i+1 until menuOptions.size).any { j->
                menuOptions[i].element.bounds.overlaps(menuOptions[j].element.bounds) } })
            RouteChoice(engineSession,pkg,destination,page.windowId,page.rotation,page.bounds,page.fingerprint,labels.sorted()) else null
        alternatives=chooser
        val chosen=preference?.takeIf { inputs==0 }
        if(chosen!=null && chooser!=chosen.first)return null // changed since the user's choice, don't substitute
        val remembered=if(chosen==null && chooser!=null)recall?.invoke(chooser) else null
        recall=null
        val manual=menuOptions.singleOrNull{it.label==(chosen?.second ?: remembered)}
        val localReveal = manual ?: if (navigators.size == 1) available.singleOrNull { it.type == DeviceActionType.TAP &&
            it.element.id == navigators.single().id && it.label in setOf("Menu","Browse","More options") } else null
        return AgentBrain.Frame(page.id,"Selected app",page.fingerprint,available.map {
            val effects=when {
                it.type!=DeviceActionType.TAP -> setOf(AgentBrain.Postcondition.CONTENT_MOVED)
                it.label==destination -> setOf(if(destination=="Search")AgentBrain.Postcondition.SEARCH_OPENED else AgentBrain.Postcondition.TAB_SELECTED)
                !discoveredRoute && inputs==0 && destination in goals && it.label in setOf("Menu","Browse","More options") ->
                    setOf(AgentBrain.Postcondition.CONTROL_REVEALED,AgentBrain.Postcondition.ROUTE_REVEALED)
                else -> setOf(AgentBrain.Postcondition.CONTROL_REVEALED)
            }
            AgentBrain.Option(it.key,it.tool,it.label,effects)
        }, destinationObserved = reached(page), exactGoalKey = exact?.key, localRevealKey = localReveal?.key)
    }

    override fun execute(request: AgentBrain.Request): AgentBrain.Receipt {
        fun receipt(result: AgentBrain.Outcome) = AgentBrain.Receipt(request,result)
        val old = last ?: return receipt(AgentBrain.Outcome.BLOCKED)
        last = null
        lastVerified = null
        if (cancelled || request.session != owner || request.observation != old.id || inputs >= 3)
            return receipt(AgentBrain.Outcome.BLOCKED)
        val choice = candidates(old).singleOrNull { it.key == request.key } ?: return receipt(AgentBrain.Outcome.BLOCKED)
        val selected = choice.element
        // Inference can outlive the native review TTL. Bind to a fresh equivalent control or replan.
        val fresh = current() ?: return receipt(AgentBrain.Outcome.BLOCKED)
        val button = candidates(fresh).singleOrNull { it.type == choice.type && it.element.label == selected.label }?.element
        if (button == null || old.windowId != fresh.windowId || old.fingerprint != fresh.fingerprint ||
            old.rotation != fresh.rotation || old.bounds != fresh.bounds || button.bounds != selected.bounds ||
            button.resourceId != selected.resourceId || button.role != selected.role)
            return receipt(AgentBrain.Outcome.STALE_OBSERVATION)
        val expected = when {
            choice.type!=DeviceActionType.TAP -> DeviceExpected(screenChanged=true)
            meaning(button.label) != destination -> DeviceExpected(revealedNavigationGoal=destination,
                allowRouteDiscovery=!discoveredRoute && inputs==0 && destination in goals &&
                    meaning(button.label) in setOf("Menu","Browse","More options"))
            destination == "Search" -> DeviceExpected(keyboardVisible=true)
            else -> DeviceExpected(selectedElement=button.label)
        }
        val action = DeviceActionRequest(sessionId=engineSession,actionId=request.action,observationId=fresh.id,
            targetPackage=pkg,type=choice.type,targetElementId=button.id,expected=expected)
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
        inputs++
        val afterId = result.afterObservationId
        if (result.beforeObservationId != fresh.id || !result.executed || !result.verified ||
            result.status != DeviceStatus.VERIFIED || afterId.isNullOrBlank() || !liveReads.add(afterId))
            return receipt(AgentBrain.Outcome.EXECUTED_UNVERIFIED)
        // A generic "verified" boolean, changed fingerprint, or dispatcher success cannot
        // supply the effect-specific proof promised in the proposed action.
        val routeFacts=mapOf("new_public_menu_route" to "Menu","new_public_browse_route" to "Browse",
            "new_public_more_route" to "More options")
        val routeFact=result.evidence.filter{it in routeFacts}
        val enteredRoute=routeFact.singleOrNull()?.let{routeFacts.getValue(it)}
        if(routeFact.isNotEmpty() && (enteredRoute==null || !expected.allowRouteDiscovery || result.navigationBranchFrame.isNullOrBlank() ||
            "confirmed_on_second_sample" !in result.evidence ||
            "unique_public_navigation_control_appeared" in result.evidence))
            return receipt(AgentBrain.Outcome.EXECUTED_UNVERIFIED)
        val required=when {
            enteredRoute!=null -> AgentBrain.Postcondition.ROUTE_REVEALED to routeFact.single()
            choice.type!=DeviceActionType.TAP -> AgentBrain.Postcondition.CONTENT_MOVED to "scoped_content_moved_in_requested_direction"
            expected.revealedNavigationGoal!=null -> AgentBrain.Postcondition.CONTROL_REVEALED to "unique_public_navigation_control_appeared"
            expected.keyboardVisible==true -> AgentBrain.Postcondition.SEARCH_OPENED to "keyboard_changed"
            else -> AgentBrain.Postcondition.TAB_SELECTED to "selection_changed"
        }
        if(required.second !in result.evidence)
            return AgentBrain.Receipt(request,AgentBrain.Outcome.EXECUTED_UNVERIFIED,required.first)
        if(choice.type!=DeviceActionType.TAP)scrolled=true
        pendingRoute=enteredRoute
        routeFrame=if(enteredRoute!=null){discoveredRoute=true;result.navigationBranchFrame} else null
        if(inputs==1 && preference?.second==choice.label)manualMenuVerified=true
        lastVerified = request
        return AgentBrain.Receipt(request,AgentBrain.Outcome.VERIFIED,required.first,required.first)
    }

    override fun goalMet(goal: String, latest: AgentBrain.Receipt, observation: String): Boolean {
        if (pendingRoute!=null || latest.outcome != AgentBrain.Outcome.VERIFIED || latest.request != lastVerified) return false
        return independentlyReached(goal, observation)
    }

    override fun alreadyAtGoal(goal: String, observation: String) =
        !couldHaveDispatched && lastVerified == null && independentlyReached(goal, observation)

    private fun independentlyReached(goal: String, observation: String): Boolean {
        val prior = last ?: return false
        if (goal != this.goal || prior.id != observation) return false
        val first = achievedTarget(prior) ?: return false
        val now = current() ?: return false
        val second = achievedTarget(now) ?: return false
        val stable = !cancelled && prior.windowId == now.windowId && prior.rotation == now.rotation &&
            prior.bounds == now.bounds && prior.widthPx == now.widthPx && prior.heightPx == now.heightPx &&
            prior.fingerprint == now.fingerprint && first.resourceId == second.resourceId &&
            first.label == second.label && first.role == second.role && first.bounds == second.bounds
        proofWindow = if(stable) now.windowId else -1
        return stable
    }
}
