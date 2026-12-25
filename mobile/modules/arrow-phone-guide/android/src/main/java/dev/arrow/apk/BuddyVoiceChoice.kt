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
        val selected:Boolean,val editable:Boolean)
    private data class Layout(val session:String,val pkg:String,val window:Int,val rotation:Int,val width:Int,val height:Int,
        val viewport:DeviceBounds,val fingerprint:String,val controls:List<Control>)
    /** The local planner must independently see this same public cohort on its initial
     * observations. It may verify the result only through the existing native policy. */
    class Binding private constructor(private val layout:Layout){
        val labels:List<String> get()=layout.controls.map { it.label }
        fun matches(session:String,page:DeviceObservation)=snapshot(session,layout.pkg,page)==layout
        fun matchesOwner(session:String,pkg:String) = layout.session==session&&layout.pkg==pkg
        companion object {
            fun create(session:String,pkg:String,page:DeviceObservation):Binding? =
                snapshot(session,pkg,page)?.let{Binding(it)}
        }
    }
    val labels:List<String> get()=binding.labels
    private enum class Phase{LOCAL_REVIEW,SENT,CHOSEN,PREVIEW,USED,CANCELLED}
    private var phase=Phase.LOCAL_REVIEW
    private var selected:String?=null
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
    @Synchronized fun nominate(label:String,now:Long):Boolean{
        if(phase!=Phase.SENT||!workerClaimed||!requested||!fresh(now)||label !in labels)return false
        selected=label;phase=Phase.CHOSEN;return true
    }
    @Synchronized fun proposed(label:String)=phase==Phase.CHOSEN&&selected==label
    @Synchronized fun beginPreview(label:String,current:Scope,page:DeviceObservation,now:Long):Boolean{
        if(phase!=Phase.CHOSEN||selected!=label||!matches(current,page,now))return false
        record(page);phase=Phase.PREVIEW;return true
    }
    @Synchronized fun bindPreview(generation:Int):Boolean{
        if(phase!=Phase.PREVIEW||previewPage!=null||generation==scope.generation)return false
        previewPage=generation;return true
    }
    @Synchronized fun consume(label:String,current:Scope,page:DeviceObservation,now:Long):Binding?{
        val g=previewPage ?: return null
        if(phase!=Phase.PREVIEW||selected!=label||!matches(current,page,now,g))return null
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
        private fun snapshot(session:String,pkg:String,page:DeviceObservation):Layout? {
            if(session.isBlank()||!AgentScreenPolicy.allowedPackage(pkg)||page.packageName!=pkg||page.windowId<0||
                page.id.isBlank()||page.fingerprint.isBlank()||!page.bounds.valid||page.multiWindow||page.keyboardVisible||page.protected||
                page.elements.size !in 1..220||page.elements.distinctBy{it.id}.size!=page.elements.size||
                page.elements.any{it.packageName!=pkg||it.windowId!=page.windowId||it.sensitive||
                    it.role in setOf("dialog","web_content","other_field","dropdown","progress")||
                    it.className=="android.widget.ProgressBar"||!it.id.startsWith(page.id+":")})return null
            fun inside(b:DeviceBounds)=b.valid&&b.left>=page.bounds.left&&b.top>=page.bounds.top&&
                b.right<=page.bounds.right&&b.bottom<=page.bounds.bottom
            val visible=page.elements.filter{it.visible}
            val controls=DeviceBrain.goals.mapNotNull{label->
                // A label shared by a disabled, private/foreign, unindexed or duplicate
                // control is not a unique nominated destination.
                val matching=visible.filter{DevicePublicNavigation.goal(it.label)==label}
                val el=matching.singleOrNull() ?: return@mapNotNull null
                if(!el.enabled||!inside(el.bounds)||el.source!="accessibility"||el.checked!=null||el.scrollable||
                    el.role!="button"||el.editable||(label=="Search"&&el.selected)||
                    (!el.selected&&(!el.clickable||"TAP" !in el.actions)))return@mapNotNull null
                if(visible.any{it.id!=el.id&&it.clickable&&it.role=="button"&&it.bounds.overlaps(el.bounds)})return@mapNotNull null
                Control(label,el.bounds,el.resourceId,el.role,el.selected,el.editable)
            }
            if(controls.isEmpty()||controls.size>DeviceBrain.goals.size)return null
            return Layout(session,pkg,page.windowId,page.rotation,page.widthPx,page.heightPx,page.bounds,page.fingerprint,controls)
        }
    }
}

/** A model nominates one independently observed public destination for a native review.
 * It cannot propose its own label, app, arguments, coordinate or device operation. */
internal class BuddyVoiceChoice(private val cohort:VoiceChoiceCohort,
    private val clock:java.util.function.LongSupplier) : AgentBrain.Device {
    private val labels = cohort.labels
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var choice: String? = null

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
        if (cancelled || owner != null || !eligible(goal) || !cohort.claimWorker(clock.asLong)) return null
        owner = session
        return AgentBrain.Frame("voice", "Current app", "voice", labels.map {
            AgentBrain.Option(it, AgentBrain.Tool.OPEN, it)
        })
    }

    override fun execute(request: AgentBrain.Request): AgentBrain.Receipt {
        val valid = !cancelled && request.session == owner && request.observation == "voice" &&
            choice == null && request.key in labels
        val accepted=valid&&cohort.nominate(request.key,clock.asLong)
        if(accepted)choice=request.key
        return AgentBrain.Receipt(request, if (accepted) AgentBrain.Outcome.CONFIRMATION_REQUIRED
            else AgentBrain.Outcome.BLOCKED)
    }

    fun proposed(result: AgentBrain.Result): String? =
        choice?.takeIf { !cancelled && result == AgentBrain.Result.REVIEW && cohort.proposed(it) }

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
        @JvmStatic fun eligible(goal: String) = goal.isNotBlank() && AgentScreenPolicy.permittedLabel(goal)&&
            !unresolved.containsMatchIn(goal)
    }
}
