package dev.arrow.apk

/** One local candidate cohort, never a native action grant. Its comparison data
 * remains entirely in-process. Only canonical public destination labels and the
 * separately reviewed user-authored utterance are available to the model. */
internal class VoiceChoiceCohort private constructor(
    private val scope:Scope, private val binding:Binding, private val started:Long,
    first:DeviceObservation
){
    data class Scope(val session:String,val pkg:String,val window:Int,val epoch:Long,val generation:Int,val stop:Long)
    private data class Control(val label:String,val bounds:DeviceBounds,val resource:String,val role:String,
        val selected:Boolean,val editable:Boolean,val structural:Boolean)
    private data class Layout(val session:String,val pkg:String,val window:Int,val rotation:Int,val width:Int,val height:Int,
        val viewport:DeviceBounds,val fingerprint:String,val controls:List<Control>,val structuralCount:Int,
        val authored:LocalTabWords?,val authoredShape:String?)
    /** The local planner must independently see this same public cohort on its initial
     * observations. It may verify the result only through the existing native policy. */
    class Binding private constructor(private val layout:Layout){
        val labels:List<String> get()=layout.controls.map { it.label }
        val authored:LocalTabWords? get()=layout.authored
        val selectedLabels:List<String> get()=layout.controls.filter { it.selected }.map { it.label }
        // An enrolled word is not an action target. Current tab structure, eligibility,
        // unique name, exact owner/window, human review and independent proof remain mandatory.
        fun structuralName(label:String)=layout.controls.any { it.label==label&&it.structural }
        /** Position is meaningful only within a complete, single public tab strip.
         * Never skip an ineligible or ambiguous member or infer order from tree indices. */
        private fun strip():Pair<List<Control>,Boolean>? {
            val tabs=layout.controls.filter{it.structural}
            if(tabs.size<2 || tabs.size!=layout.structuralCount || tabs.count{it.selected}!=1 || tabs.any{it.label=="Search"})return null
            val byX=tabs.sortedBy{it.bounds.left};val byY=tabs.sortedBy{it.bounds.top}
            val row=tabs.maxOf{it.bounds.top}<tabs.minOf{it.bounds.bottom} &&
                byX.zipWithNext().all{(first,second)->first.bounds.right<=second.bounds.left}
            val column=tabs.maxOf{it.bounds.left}<tabs.minOf{it.bounds.right} &&
                byY.zipWithNext().all{(first,second)->first.bounds.bottom<=second.bounds.top}
            if(row==column)return null
            return (if(row)byX else byY) to row
        }
        private fun index(position:String,current:Int,last:Int,row:Boolean):Int? = when(position){
            "first" -> 0; "second" -> 1; "third" -> 2; "fourth" -> 3; "last" -> last; "next" -> current+1
            // Physical adjacency only, not the prior historically verified destination.
            "left" -> if(row)current-1 else null; "right" -> if(row)current+1 else null
            "above" -> if(!row)current-1 else null; "below" -> if(!row)current+1 else null
            else -> null
        }
        fun relative(position:String,page:DeviceObservation):String? {
            if(!matches(layout.session,page))return null
            val (ordered,row)=strip() ?: return null
            return index(position,ordered.indexOfFirst{it.selected},ordered.lastIndex,row)?.let{ordered.getOrNull(it)?.label}
        }
        fun resolveTabOrder(words:List<String>):List<String>? {
            if(words.size !in 2..4)return null
            // Model replies cannot construct this route. Each position from the utterance
            // is resolved relative to the *prior intended* destination; neither state nor
            // approvals advance until native verification. Never extrapolate off either edge.
            val strip=if(words.any{it.endsWith(" tab")})strip() ?: return null else null
            var current=strip?.first?.indexOfFirst{it.selected} ?: -1
            val resolved=words.map{word->
                val target=if(word.endsWith(" tab")){
                    val (ordered,row)=strip ?: return null
                    val i=index(word.removeSuffix(" tab"),current,ordered.lastIndex,row) ?: return null
                    ordered.getOrNull(i) ?: return null
                }else layout.controls.singleOrNull{it.structural && it.label.equals(word,ignoreCase=true)} ?: return null
                if(strip!=null)current=strip.first.indexOf(target).takeIf{it>=0} ?: return null
                target.label
            }
            return resolved.takeIf{it.distinct().size==it.size && "Search" !in it}
        }
        // A named positional itinerary is reviewed against one typed strip. While content
        // and selected state change after each step, do not silently reinterpret an ordinal
        // after a re-order, reflow or role loss. Native input review still has final authority.
        fun sameStructuralFrame(owner:String,page:DeviceObservation):Boolean {
            val fresh=snapshot(owner,layout.pkg,page,layout.authored) ?: return false
            fun anchors(l:Layout)=l.controls.filter{it.structural}.map{it.copy(selected=false)}.toSet()
            return fresh.session==layout.session && fresh.window==layout.window && fresh.rotation==layout.rotation &&
                fresh.viewport==layout.viewport && fresh.width==layout.width && fresh.height==layout.height &&
                fresh.structuralCount==layout.structuralCount && fresh.authoredShape==layout.authoredShape && anchors(layout)==anchors(fresh)
        }
        fun sameWindow(owner:String,pkg:String,window:Int)=layout.session==owner&&layout.pkg==pkg&&layout.window==window
        fun matches(session:String,page:DeviceObservation)=snapshot(session,layout.pkg,page,layout.authored)==layout
        fun matchesOwner(session:String,pkg:String) = layout.session==session&&layout.pkg==pkg
        companion object {
            fun create(session:String,pkg:String,page:DeviceObservation):Binding? =
                snapshot(session,pkg,page)?.let{Binding(it)}
            fun createAuthored(authored:LocalTabWords,page:DeviceObservation):Binding? =
                snapshot(authored.session,authored.pkg,page,authored)?.let{Binding(it)}
        }
    }
    val labels:List<String> get()=binding.labels
    val selectedLabels:List<String> get()=binding.selectedLabels
    private enum class Phase{LOCAL_REVIEW,SENT,CHOSEN,PREVIEW,USED,CANCELLED}
    private var phase=Phase.LOCAL_REVIEW
    private var selected:List<String>?=null
    private var previewPage:Int?=null
    private var workerClaimed=false
    private var requested=false
    private val seen=mutableSetOf(first.id)
    private var newest=first.createdAtMs
    private fun fresh(now:Long)=now>=started&&now-started<45_000L
    // Read only after the visible local-review, including a fresh sample immediately
    // before the separate external-send consent and after the provider replies.
    private fun matches(current:Scope,page:DeviceObservation,now:Long,reviewGeneration:Int?=null)=
        fresh(now)&&current==scope.copy(generation=reviewGeneration?:scope.generation)&&
            binding.matches(current.session,page)&&page.id !in seen&&page.createdAtMs>=newest&&
            now>=page.createdAtMs&&now-page.createdAtMs<2_000L
    private fun record(page:DeviceObservation){seen.add(page.id);newest=page.createdAtMs}
    @Synchronized fun authorizeSend(current:Scope,page:DeviceObservation,now:Long):Boolean{
        if(phase!=Phase.LOCAL_REVIEW||!matches(current,page,now))return false
        record(page);phase=Phase.SENT;return true
    }
    @Synchronized fun claimWorker(now:Long):Boolean{
        if(phase!=Phase.SENT||workerClaimed||!fresh(now))return false
        workerClaimed=true;return true
    }
    @Synchronized fun workerActive(now:Long)=fresh(now)&&phase in setOf(Phase.SENT,Phase.CHOSEN)
    @Synchronized fun beginProviderCall(now:Long):Boolean{
        if(phase!=Phase.SENT||!workerClaimed||requested||!fresh(now))return false
        requested=true;return true
    }
    fun nominate(label:String,now:Long)=nominatePlan(listOf(label),now)
    @Synchronized fun nominatePlan(ordered:List<String>,now:Long):Boolean {
        if(phase!=Phase.SENT||!workerClaimed||!requested||!fresh(now)||
            ordered.size !in 1..4 || ordered.any{it !in labels} || ordered.distinct().size!=ordered.size ||
            (ordered.size>1 && "Search" in ordered))return false
        selected=ordered.toList();phase=Phase.CHOSEN;return true
    }
    fun proposed(label:String)=proposedPlan(listOf(label))
    @Synchronized fun proposedPlan(ordered:List<String>)=phase==Phase.CHOSEN&&selected==ordered
    fun beginPreview(label:String,current:Scope,page:DeviceObservation,now:Long)=
        beginPlanPreview(listOf(label),current,page,now)
    @Synchronized fun beginPlanPreview(ordered:List<String>,current:Scope,page:DeviceObservation,now:Long):Boolean{
        if(phase!=Phase.CHOSEN||selected!=ordered||!matches(current,page,now))return false
        record(page);phase=Phase.PREVIEW;return true
    }
    @Synchronized fun bindPreview(generation:Int):Boolean{
        if(phase!=Phase.PREVIEW||previewPage!=null||generation==scope.generation)return false
        previewPage=generation;return true
    }
    fun consume(label:String,current:Scope,page:DeviceObservation,now:Long)=consumePlan(listOf(label),current,page,now)
    @Synchronized fun consumePlan(ordered:List<String>,current:Scope,page:DeviceObservation,now:Long):Binding?{
        val g=previewPage ?: return null
        if(phase!=Phase.PREVIEW||selected!=ordered||!matches(current,page,now,g))return null
        record(page);phase=Phase.USED;selected=null
        return binding
    }
    @Synchronized fun cancel(){if(phase!=Phase.USED)phase=Phase.CANCELLED;selected=null}
    // Once a native review owns the nomination, closing the completed microphone turn
    // does not revoke that independently visible card. Global Stop binds the native stamp.
    @Synchronized fun cancelWorker(){if(phase!=Phase.PREVIEW&&phase!=Phase.USED)cancel()}
    companion object{
        fun capture(scope:Scope,page:DeviceObservation,now:Long):VoiceChoiceCohort?{
            if(now<0||page.createdAtMs<0||now<page.createdAtMs||now-page.createdAtMs>=2_000L||
                scope.window!=page.windowId||scope.stop<0||scope.epoch<0||scope.generation<0)return null
            return Binding.create(scope.session,scope.pkg,page)?.let{VoiceChoiceCohort(scope,it,now,page)}
        }
        // Projection supplies a bounded vocabulary; structural tab evidence does not turn
        // it into an operation router. Tool-like controls, profile/history and private
        // settings are never novel tab destinations. Do not read arbitrary tab captions.
        private val nonDestination=setOf("Back","Navigate up","Menu","Open menu","More options","Next","Previous",
            "Play","Pause","Playing","Paused","Playback","Camera","Switch camera","Settings","Profile","History",
            "Scroll","Loading","Search results","Results","Search box","Search field","Search bar","Search button",
            "Filters","वापस","मेन्यू","आगे","पीछे","प्ले","पॉज़")
        private fun structuralNameEligible(label:String)=label.length in 1..32 && nonDestination.none { it.equals(label,true) } &&
            AgentScreenPolicy.permittedLabel(label)
        private fun snapshot(session:String,pkg:String,page:DeviceObservation,authored:LocalTabWords?=null):Layout? {
            if(page.localTabWords!==authored || (authored==null)!=(page.localTabShape==null))return null
            if(authored!=null && (authored.pkg!=pkg || authored.session!=session || authored.window!=page.windowId ||
                !authored.live(page.createdAtMs) || page.localTabShape.isNullOrBlank()))return null
            if(session.isBlank()||!AgentScreenPolicy.allowedPackage(pkg)||page.packageName!=pkg||page.windowId<0||
                page.id.isBlank()||page.fingerprint.isBlank()||!page.bounds.valid||page.multiWindow||page.keyboardVisible||page.protected||
                page.elements.size !in 1..220||page.elements.distinctBy{it.id}.size!=page.elements.size||
                page.elements.any{it.packageName!=pkg||it.windowId!=page.windowId||it.sensitive||
                    it.role in setOf("dialog","web_content","other_field","dropdown","progress")||
                    it.className=="android.widget.ProgressBar"||!it.id.startsWith(page.id+":")})return null
            fun inside(b:DeviceBounds)=b.valid&&b.left>=page.bounds.left&&b.top>=page.bounds.top&&
                b.right<=page.bounds.right&&b.bottom<=page.bounds.bottom
            val visible=page.elements.filter{it.visible}
            val additional=visible.filter{it.publicTabMember}.map{DevicePublicNavigation.meaning(it.label)}
                .filter{structuralNameEligible(it)&&it !in DeviceBrain.goals}.distinct().sorted()
            val controls=(DeviceBrain.goals+additional).mapNotNull{label->
                // A label shared by a disabled, private/foreign, unindexed or duplicate
                // control is not a unique nominated destination.
                val matching=visible.filter{DevicePublicNavigation.meaning(it.label)==label}
                val el=matching.singleOrNull() ?: return@mapNotNull null
                if(!el.enabled||!inside(el.bounds)||el.source!="accessibility"||el.checked!=null||el.scrollable||
                    el.role!="button"||el.editable||(label=="Search"&&el.selected)||
                    (!el.selected&&(!el.clickable||"TAP" !in el.actions)))return@mapNotNull null
                if(visible.any{it.id!=el.id&&it.clickable&&it.role=="button"&&it.bounds.overlaps(el.bounds)})return@mapNotNull null
                Control(label,el.bounds,el.resourceId,el.role,el.selected,el.editable,el.publicTabMember)
            }
            if(controls.isEmpty()||controls.size>16)return null
            if(authored!=null){
                val member=page.elements.singleOrNull{it.publicTabMember} ?: return null
                val c=controls.singleOrNull() ?: return null
                if(!c.structural || member.label!=authored.label || c.label!=authored.label ||
                    page.elements.any{node->if(node.id==member.id)node.actions.any{it!="TAP"} else node.actions.isNotEmpty() || node.label.isNotEmpty()})return null
            }
            return Layout(session,pkg,page.windowId,page.rotation,page.widthPx,page.heightPx,page.bounds,page.fingerprint,controls,page.elements.count{it.publicTabMember},authored,page.localTabShape)
        }
    }
}

/** A model nominates one independently observed public destination for a native review.
 * It cannot propose its own label, app, arguments, coordinate or device operation. */
internal class BuddyVoiceChoice(private val cohort:VoiceChoiceCohort,
    private val clock:java.util.function.LongSupplier) : AgentBrain.MilestoneDevice {
    override var acceptsMilestones=false;private set
    constructor(cohort:VoiceChoiceCohort,clock:java.util.function.LongSupplier,multipleGoals:Boolean):this(cohort,clock){
        acceptsMilestones=multipleGoals
    }
    private val labels = cohort.labels
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var choices:List<String>?=null
    private var staged:List<String>?=null
    override fun stageMilestones(observation:String,ordered:List<AgentBrain.Option>):Boolean {
        if(cancelled||!acceptsMilestones||owner==null||staged!=null||observation!="voice"||
            !cohort.workerActive(clock.asLong)||ordered.size !in 1..4 ||
            ordered.any{it.tool!=AgentBrain.Tool.OPEN||it.key!=it.description||it.key !in labels})return false
        val keys=ordered.map{it.key}
        if(keys.distinct().size!=keys.size || (keys.size>1&&"Search" in keys))return false
        staged=keys;return true
    }

    /** PhonePlanning wraps the actual configured model, not a new provider. Re-check
     * the one-use review at the moment the worker would send, not merely at startup. */
    fun scopedModel(delegate:AgentBrain.Model):AgentBrain.Model=object:AgentBrain.Model{
        override fun active()=!cancelled&&cohort.workerActive(clock.asLong)&&delegate.active()
        override fun choose(prompt:String):String {
            if(!active()||!cohort.beginProviderCall(clock.asLong))throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.BUDGET)
            return delegate.choose(prompt)
        }
        override fun cancel()=delegate.cancel()
    }

    override fun contract(goal:String)=AgentBrain.Contract.NOMINATE
    override fun observe(session: String, goal: String): AgentBrain.Frame? {
        if (cancelled || owner != null || !(if(acceptsMilestones)planEligible(goal) else eligible(goal)) || !cohort.claimWorker(clock.asLong)) return null
        owner = session
        return AgentBrain.Frame("voice", "Current app", "voice", labels.map {
            AgentBrain.Option(it, AgentBrain.Tool.OPEN, it)
        },selectedKeys=if(acceptsMilestones)cohort.selectedLabels.toSet() else emptySet())
    }

    override fun execute(request: AgentBrain.Request): AgentBrain.Receipt {
        val valid = !cancelled && request.session == owner && request.observation == "voice" &&
            choices == null && request.key in labels
        val ordered=if(acceptsMilestones)staged else listOf(request.key)
        val accepted=valid&&ordered!=null&&ordered.firstOrNull()==request.key&&cohort.nominatePlan(ordered,clock.asLong)
        if(accepted)choices=ordered
        staged=null
        return AgentBrain.Receipt(request, if (accepted) AgentBrain.Outcome.CONFIRMATION_REQUIRED
            else AgentBrain.Outcome.BLOCKED)
    }

    fun proposed(result: AgentBrain.Result): String? =
        proposedPlan(result)?.singleOrNull()
    fun proposedPlan(result:AgentBrain.Result):List<String>? =
        choices?.takeIf { !cancelled && result==AgentBrain.Result.REVIEW && cohort.proposedPlan(it) }?.toList()

    override fun goalMet(goal: String, latest: AgentBrain.Receipt, observation: String) = false
    override fun cancel(session: String) { cancelled = true;cohort.cancelWorker() }

    companion object {
        // Offline interpretation is only a nomination for a review. Match the
        // entire noun phrase, not the presence of a keyword in a conditional,
        // negation, private query, compound instruction or request for a file.
        private val english=Regex("""(?:where (?:is|are|can i (?:find|see)|do i (?:find|see))|(?:show|take) me(?: to)?)(?: the| my)? ([\p{L}\p{M} ]{1,38})""")
        private val hindi=Regex("""(?:(?:mere|mera|meri|मेरे|मेरा|मेरी) )?([\p{L}\p{M} ]{1,38}) (?:kahan (?:hai|hain|milega|milenge)|कहाँ (?:है|हैं|मिलेंगे|मिलेगा)|कहां (?:है|हैं|मिलेंगे|मिलेगा))""")
        private val collection=mapOf("downloaded files" to "Downloads","downloaded items" to "Downloads",
            "offline downloads" to "Downloads","download ki hui files" to "Downloads","डाउनलोड की हुई फाइलें" to "Downloads",
            "trending section" to "Trending","music section" to "Music","photo section" to "Photos")
        @JvmStatic fun localDestination(raw:String):String? {
            if(raw.length !in 1..80 || raw!=raw.trim() || raw.any{it.isISOControl() || it.category==CharCategory.FORMAT})return null
            val phrase=raw.removeSuffix("?").removeSuffix("।").lowercase(java.util.Locale.ROOT).replace(Regex(" +")," ")
            if(!eligible(phrase))return null
            val noun=(english.matchEntire(phrase) ?: hindi.matchEntire(phrase))?.groupValues?.get(1) ?: return null
            val key=DevicePublicNavigation.goal(noun) ?: collection[noun] ?: return null
            return key.takeIf{it in DeviceBrain.goals}
        }
        // A generic model nomination cannot fulfill a conditional, negation or multi-step
        // directive. Those need their explicit typed route or clarification, not one tab.
        private val unresolved=Regex("""(?:^|[ ,])(?:do not|don't|never|stop|cancel|instead|if|unless|otherwise|then|aur phir|phir|mat|nahi|nahin|नहीं|मत|अगर|फिर|वरना)(?:[ ,]|$)""",RegexOption.IGNORE_CASE)
        // Order may be interpreted by a selected model, but never silently drop a negative,
        // conditional, correction or Stop qualifier. The trip through the model nominates
        // reviewed public destinations only; screen information and credentials stay local.
        private val unsupportedPlan=Regex("""(?:^|[ ,])(?:do not|don't|never|stop|cancel|instead|if|unless|otherwise|mat|nahi|nahin|नहीं|मत|अगर|वरना)(?:[ ,]|$)""",RegexOption.IGNORE_CASE)
        @JvmStatic fun planEligible(goal:String)=goal.isNotBlank()&&AgentScreenPolicy.permittedLabel(goal)&&
            !unsupportedPlan.containsMatchIn(goal)
        @JvmStatic fun eligible(goal: String) = goal.isNotBlank() && AgentScreenPolicy.permittedLabel(goal)&&
            !unresolved.containsMatchIn(goal)
    }
}

/** A voice turn can continue only from its own verified native goal, once.
 * Review cards change generation during a goal. The final card must stay unchanged
 * through the follow-up delay. Called only on the main thread. */
internal class LiveNavigation(private val start:VoiceChoiceCohort.Scope,private val began:Long) {
    private var ended=false
    private var result:VoiceChoiceCohort.Scope?=null
    fun sameOwner(scope:VoiceChoiceCohort.Scope?,now:Long)=scope!=null && now-began in 0L until 90_000L &&
        scope==start.copy(generation=scope.generation)
    fun finish(verified:Boolean,scope:VoiceChoiceCohort.Scope?,now:Long):Boolean {
        if(ended)return false
        ended=true
        if(!verified || !sameOwner(scope,now))return false
        result=scope
        return true
    }
    fun consume(scope:VoiceChoiceCohort.Scope?,now:Long):Boolean {
        val expected=result ?: return false
        result=null
        return expected==scope && sameOwner(scope,now)
    }
}
