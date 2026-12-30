package dev.arrow.apk

/** Entirely local, user-authored steps. No coordinates, implicit selection or provider input. */
internal data class AgentStep(val verb: String, val label: String, val text: String) {
  init {
    require(listOf(label,text).all { s ->
      s.length <= 80 && s == s.trim() && s.none {
        it.isISOControl() || it.category == CharCategory.FORMAT ||
          it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR
      }
    })
    require(when(verb) {
      "tap" -> label.isNotEmpty() && text.isEmpty()
      "type" -> label.isNotEmpty() && text.isNotEmpty() &&
        !Regex("""(?i)password|passcode|verify code|otp|secret|bearer |sk-|https?://|@|\d{4,}""").containsMatchIn(text)
      "forward","backward" -> label.isEmpty() && text.isEmpty()
      else -> false
    })
  }
  fun matches(name:String, verbs:List<String>) =
    verb in verbs && (label.isEmpty() || label.equals(name,ignoreCase=true))
}

internal class AgentPlan(val steps:List<AgentStep>) {
  init { require(steps.size<=6) }
  var index=0
    private set
  val current get() = steps.getOrNull(index)
  val done get() = steps.isNotEmpty() && index==steps.size
  // Only verified goal steps can yield an inert parameterized shortcut.
  private var observedOnlyGoal = false
  private data class OpenedEntry(val app:String,val window:Int,val frame:AgentScreenPolicy.Box,val at:Long,val step:Int)
  private var entry:OpenedEntry?=null
  // A short-lived observation, not an approval. The proposed opener will be
  // resolved from scratch and separately reviewed before any dispatch.
  fun observedSearchEntry(page:AgentScreenPolicy.Page){
    entry=OpenedEntry(page.pkg,page.window,page.frame,page.time,index)
  }
  private fun seenEntry(page:AgentScreenPolicy.Page)=entry?.let{ it.app==page.pkg && it.step==index &&
      it.window==page.window && it.frame==page.frame && page.time-it.at in 0L..12_000L }==true
  private var learningEligible=true
  private var learned=false

  // No labels or typed text leave this class. Reopening a search box is
  // resolved by the planner against the new screen on every run.
  fun learnedShape(publicTabs:Boolean=false):String? = VerifiedRoute.shape(steps,publicTabs)
  fun consumeVerifiedRoute(publicTabs:Boolean=false):String? {
    if (!done || learned || !learningEligible || observedOnlyGoal) return null
    learned=true
    return learnedShape(publicTabs)
  }
  fun verifiedShortcutShape(): String? {
    if (!done || !learningEligible || observedOnlyGoal || steps.size !in 1..2 ||
        steps.first().verb != "type" || steps.first().label != "Search") return null
    return if (steps.size == 1) "search"
      else if (steps[1].verb == "forward") "search-scroll" else null
  }
  fun markNavigationOnlyGoal() { observedOnlyGoal = true }

  private var revision=0L
  private var reviewAt:Long?=null
  private var verifying=false
  // Fingerprints are bounded, in-memory loop brakes, not proof of identity or
  // permission. Authorization still compares the actual page before executing.
  private data class Visit(val step:Int,val window:Int,val layout:Int,val target:Int,val verb:String)
  private val tried=mutableSetOf<Visit>()
  private var chosen:Visit?=null
  private var issued:Visit?=null
  private var uncertainStep:Int?=null
  private var issuedCount=0
  val budgetExhausted get() = issuedCount>=18
  private fun visit(page:AgentScreenPolicy.Page,p:AgentPlanner.Proposal)=
    Visit(index,page.window,31*page.frame.hashCode()+page.nodes.hashCode(),p.index,p.step.verb)
  enum class Block { NO_STEP, BUDGET, UNCERTAIN, APP_SCOPE, AMBIGUOUS, CONFLICTING_ENTRY, NEEDS_NAVIGATION, DETOUR_LIMIT, REPEAT }
  data class Decision(val suggestion:AgentPlanner.Proposal?,val notice:String,val block:Block?=null)
  fun evaluate(page:AgentScreenPolicy.Page,detours:Int):Decision {
    val goal=current ?: return Decision(null,"No active step.",Block.NO_STEP)
    if(budgetExhausted)return Decision(null,"Session action limit reached. Stop and review a shorter task.",Block.BUDGET)
    if(uncertainStep==index)return Decision(null,"This step may already have run. Stop and check its result before creating another plan.",Block.UNCERTAIN)
    if(!AgentScreenPolicy.allowedPackage(page.pkg) || page.context.multiWindow || page.nodes.any{it.kind==AgentScreenPolicy.Role.DIALOG})
      return Decision(null,"App, dialog or window outside the supported scope.",Block.APP_SCOPE)
    val p=AgentPlanner.propose(goal,page,detours,seenEntry(page)) ?: run {
      val editFields=page.nodes.filter { it.edit && !it.unsafe }
      if((goal.verb=="type" && editFields.size>1) || (goal.verb=="tap" && page.nodes.count {
        it.tap && !it.unsafe && it.labels.any { label -> label.equals(goal.label,true) }
      }>1))return Decision(null,"More than one control matches. Narrow the screen manually, then rescan.",Block.AMBIGUOUS)
      if(goal.verb=="type" && editFields.singleOrNull()?.value?.isNotEmpty()==true)
        return Decision(null,"Search already contains text. Review it or clear it yourself, then rescan.",Block.CONFLICTING_ENTRY)
      if(detours>=3)return Decision(null,"Navigation limit reached. Navigate manually and rescan.",Block.DETOUR_LIMIT)
      return Decision(null,"No unique safe match. Navigate manually and rescan.",Block.NEEDS_NAVIGATION)
    }
    if(visit(page,p) in tried)return Decision(null,"This layout and action were already tried. Navigate manually and rescan.",Block.REPEAT)
    return Decision(p,"")
  }
  // Idempotent recovery: a previous attempt or the person may already have
  // entered the exact search. A different field, another app/window or an
  // unverified manual "done" never advances this step.
  fun alreadyMet(page:AgentScreenPolicy.Page):Boolean {
    val goal=current ?: return false
    if(goal.verb!="type" || goal.label!="Search" || !AgentScreenPolicy.allowedPackage(page.pkg) ||
      !AgentScreenPolicy.permittedQuery(goal.text) || page.context.multiWindow ||
      page.nodes.any{it.kind==AgentScreenPolicy.Role.DIALOG || it.kind==AgentScreenPolicy.Role.WEB_CONTENT})return false
    val field=page.nodes.filter{it.edit}.singleOrNull() ?: return false
    return field.enabled && !field.unsafe && field.value==goal.text && field.labels.any{it.equals("Search",ignoreCase=true)}
  }
  fun verifyExisting(before:AgentScreenPolicy.Page,after:AgentScreenPolicy.Page):Boolean{
    if(verifying || !alreadyMet(before) || !alreadyMet(after) ||
       before.pkg!=after.pkg || before.window!=after.window || before.frame!=after.frame ||
       before.context!=after.context || before.nodes!=after.nodes || after.time-before.time !in 1L..12_000L)return false
    cancelReview()
    learningEligible=false // prefilled fields do not prove a fresh action
    index++
    return true
  }
  fun select(page:AgentScreenPolicy.Page,p:AgentPlanner.Proposal,detours:Int):Boolean {
    if(evaluate(page,detours).suggestion!=p)return false
    chosen=visit(page,p)
    return true
  }
  fun review(now:Long):Long {
    check(!done && !verifying && !budgetExhausted)
    reviewAt=now
    return ++revision
  }
  fun cancelReview(){reviewAt=null;chosen=null}
  fun consume(id:Long, now:Long):Boolean {
    val at=reviewAt ?: return false
    if(id!=revision)return false
    reviewAt=null
    if(now<at || now-at>=12000)return false
    val visit=chosen
    chosen=null
    if(visit!=null && !tried.add(visit))return false
    if(budgetExhausted)return false
    issued=visit
    issuedCount++
    verifying=true
    return true
  }
  fun observe(verified:Boolean,advance:Boolean=true) {
    check(verifying)
    verifying=false
    if(!verified) learningEligible=false
    if(!verified && issued!=null && advance)uncertainStep=index
    issued=null
    if(verified && advance && current!=null)index++
  }
}

/** A local Buddy draft is neither a request to run a search nor evidence of results.
 * Native SearchView structure + one real empty public editor are required, not a
 * button's label, OCR, a model's proposed coordinates or a known application ID. */
internal object ObservedSearchDraft {
    private val english=Regex("""(?:prepare|draft) a search for (.+?) (?:in|on) this app""",RegexOption.IGNORE_CASE)
    private val hindi=Regex("""(?:is app (?:mein|me)|इस ऐप में) (.+?) (?:search ke liye likho|सर्च के लिए लिखो)""",RegexOption.IGNORE_CASE)
    @JvmStatic fun matches(raw:String)=(english.matches(raw.trim()) || hindi.matches(raw.trim()))
    fun authored(raw:String):AgentStep?{
        if(raw.length !in 1..140 || raw.any{it.isISOControl() || it.category==CharCategory.FORMAT})return null
        val text=(english.matchEntire(raw.trim()) ?: hindi.matchEntire(raw.trim()))?.groupValues?.get(1) ?: return null
        if(!AgentScreenPolicy.permittedQuery(text)||!AgentScreenPolicy.permittedLabel(text))return null
        return runCatching{AgentStep("type","Search",text)}.getOrNull()
    }
    private val editors=setOf("android.widget.EditText","android.widget.AutoCompleteTextView",
        "android.widget.SearchView\$SearchAutoComplete","androidx.appcompat.widget.SearchView\$SearchAutoComplete")
    fun proposal(step:AgentStep,page:AgentScreenPolicy.Page):AgentPlanner.Proposal?{
        if(step.verb!="type" || step.label!="Search" || !AgentScreenPolicy.permittedQuery(step.text) ||
            !AgentScreenPolicy.permittedLabel(step.text) || page.context.multiWindow || page.context.keyboardVisible ||
            page.nodes.any{it.unsafe || it.foreignResource} || page.scene.role!=AgentScreenPolicy.ScreenRole.SEARCH ||
            AgentScreenPolicy.Basis.NATIVE_SEARCH_CONTAINER !in page.scene.evidence)return null
        val node=page.nodes.singleOrNull{it.edit} ?: return null
        if(node.kind!=AgentScreenPolicy.Role.SEARCH_FIELD || node.role !in editors || node.value!="" ||
            !node.enabled || node.clippedAtWindow || !page.readable(node))return null
        val proposal=AgentPlanner.propose(step,page,0)?.takeIf{it.advances && it.step==step} ?: return null
        val target=page.targets.getOrNull(proposal.index) ?: return null
        return proposal.takeIf{page.nodes[target.index]===node &&
            AgentScreenPolicy.authorized(page,page,proposal.index,step.verb,step.text)}
    }
}

/** One narrowly scoped, local-ASR inference handoff. The only model-visible
 * data is the explicitly disclosed user utterance and the existence of an empty
 * Search editor. A model can quote a contiguous span or abstain, never mint a
 * destination, text, operation or authority. */
internal class VoiceSearchDraft private constructor(private val scope:VoiceChoiceCohort.Scope,
    private val fingerprint:String,val words:String,private val capturedAt:Long,
    private var lastRevision:Long,private var lastTime:Long) {
    private enum class State { CAPTURED, AUTHORIZED, REQUESTED, ACCEPTED, CLOSED }
    private var state=State.CAPTURED
    private fun sameField(current:VoiceChoiceCohort.Scope,page:AgentScreenPolicy.Page,now:Long):Boolean {
        if(current.copy(generation=scope.generation)!=scope || page.window!=scope.window || page.pkg!=scope.pkg ||
            page.revision<=lastRevision || page.time<lastTime || now-page.time !in 0L..750L ||
            observation(page)!=fingerprint)return false
        lastRevision=page.revision;lastTime=page.time;return true
    }
    @Synchronized fun authorize(current:VoiceChoiceCohort.Scope,page:AgentScreenPolicy.Page,now:Long):Boolean{
        if(state!=State.CAPTURED||current!=scope||now-capturedAt !in 0L until 15_000L||!sameField(current,page,now))return false
        state=State.AUTHORIZED;return true
    }
    @Synchronized fun claimSend():Boolean{
        if(state!=State.AUTHORIZED)return false
        state=State.REQUESTED;return true
    }
    @Synchronized fun result(raw:String,current:VoiceChoiceCohort.Scope,page:AgentScreenPolicy.Page,now:Long):AgentStep? {
        if(state!=State.REQUESTED)return null
        state=State.CLOSED
        if(current!=scope || now-capturedAt !in 0L until 40_000L || !sameField(current,page,now))return null
        val step=extract(words,raw) ?: return null
        state=State.ACCEPTED;return step
    }
    @Synchronized fun ready(current:VoiceChoiceCohort.Scope,page:AgentScreenPolicy.Page,now:Long):Boolean{
        if(state!=State.ACCEPTED)return false
        state=State.CLOSED
        return current.generation!=scope.generation && now-capturedAt in 0L until 52_000L && sameField(current,page,now)
    }
    @Synchronized fun cancel(){if(state!=State.ACCEPTED)state=State.CLOSED}
    companion object {
        private val response=Regex("""[ \t\r\n]*\{[ \t\r\n]*"query"[ \t\r\n]*:[ \t\r\n]*"([\p{L}\p{M}\p{N} .,+&()'-]{0,80})"[ \t\r\n]*\}[ \t\r\n]*""")
        private fun word(c:Char)=c.isLetterOrDigit() || c.category in setOf(CharCategory.NON_SPACING_MARK,CharCategory.COMBINING_SPACING_MARK)
        fun eligible(words:String)=words.length in 1..80 && BuddyVoiceChoice.eligible(words) &&
            !Regex("""(?i)(?:^|[ ,])(?:and then|actually|instead|rather|correct|except|but|lekin|बल्कि)(?:[ ,]|$)""").containsMatchIn(words)
        fun extract(words:String,raw:String):AgentStep?{
            if(!eligible(words)||raw.length>128)return null
            val query=response.matchEntire(raw)?.groupValues?.get(1)?.takeIf{it.isNotEmpty()} ?: return null
            if(!AgentScreenPolicy.permittedQuery(query)||!AgentScreenPolicy.permittedLabel(query))return null
            var index=words.indexOf(query)
            while(index>=0){
                val end=index+query.length
                if((index==0||!word(words[index-1]))&&(end==words.length||!word(words[end])))
                    return runCatching{AgentStep("type","Search",query)}.getOrNull()
                index=words.indexOf(query,index+1)
            }
            return null
        }
        private fun observation(page:AgentScreenPolicy.Page):String? {
            // Never send or retain raw query fields. Existing strict native
            // safe empty editor predicate must pass on every fresh observation.
            if(ObservedSearchDraft.proposal(AgentStep("type","Search","Example"),page)==null)return null
            return DeviceScreenProjection.snapshot(page)?.fingerprint
        }
        fun capture(scope:VoiceChoiceCohort.Scope,page:AgentScreenPolicy.Page,words:String,now:Long):VoiceSearchDraft? {
            if(!eligible(words)||page.pkg!=scope.pkg||page.window!=scope.window||now-page.time !in 0L..750L)return null
            return observation(page)?.let{VoiceSearchDraft(scope,it,words,now,page.revision,page.time)}
        }
    }
}

/** A missing goal may need navigation first. Never substitute a different final action. */
internal object AgentPlanner {
    private val searchLabels=setOf("search","open search","खोजें","खोज","सर्च")
    // Only navigation controls. Never infer submission from a query or a resource ID.
    private fun searchButtons(pkg:String)=searchLabels + when(pkg){
        "com.google.android.youtube" -> setOf("search youtube","search videos")
        "com.google.android.apps.youtube.music" -> setOf("search music","search youtube music")
        "com.spotify.music" -> setOf("search music","search spotify")
        "com.google.android.apps.photos" -> setOf("search photos")
        "com.google.android.apps.maps" -> setOf("search here","search google maps")
        "com.google.android.gm" -> setOf("search in mail")
        "com.google.android.keep" -> setOf("search your notes")
        "com.google.android.apps.docs" -> setOf("search in drive")
        "org.wikipedia" -> setOf("search wikipedia")
        else -> emptySet()
    }
    // A public navigation label is a hint, never an authorization. These optional
    // search detours are reviewed even in a previously enabled automatic session.
    // No result titles, accounts, previous queries or app-provided instructions.
    private val searchSurfaces = mapOf(
        "com.instagram.android" to setOf("explore","explore tab","एक्सप्लोर"),
        "com.google.android.youtube" to setOf("more options","menu","मेन्यू"),
        "com.google.android.apps.youtube.music" to setOf("more options","menu","मेन्यू"),
        "com.spotify.music" to setOf("browse","explore"),
        "org.wikipedia" to setOf("explore","menu")
    )
    private fun word(label:String)=label.lowercase(java.util.Locale.ROOT)
    private fun safeNavigationPage(p:AgentScreenPolicy.Page) = !p.context.multiWindow &&
        !p.context.keyboardVisible && p.nodes.none {
            it.edit || it.kind==AgentScreenPolicy.Role.DIALOG || it.kind==AgentScreenPolicy.Role.WEB_CONTENT
        }
    private fun navigationButton(page:AgentScreenPolicy.Page, names:Set<String>):Proposal? {
        // Count all matching nodes including disabled, nested or duplicated names;
        // do not select the last survivor after Page.targets has filtered ambiguity.
        val target=page.targets.singleOrNull { "tap" in it.verbs && word(it.label) in names } ?: return null
        val node=page.nodes[target.index]
        if(node.unsafe || !node.enabled || node.selected || node.checked!=null ||
            node.kind!=AgentScreenPolicy.Role.BUTTON || !node.tap)return null
        if(page.nodes.any { other -> other.path!=node.path && !other.path.startsWith(node.path+"/") &&
                other.labels.any { word(it) in names } })return null
        val index=page.resolveLabel("tap",target.label) ?: return null
        if(page.targets[index]!=target || !AgentScreenPolicy.authorized(page,page,index,"tap",""))return null
        return Proposal(index,AgentStep("tap",target.label,""),false)
    }
    fun opensSearchDirectly(page:AgentScreenPolicy.Page,p:Proposal):Boolean =
        !p.advances && p.step.verb=="tap" && word(p.step.label) in searchButtons(page.pkg)
    fun searchIcon(page:AgentScreenPolicy.Page,goal:AgentStep):AgentScreenPolicy.Node? {
        if(goal.verb!="type" || !AgentScreenPolicy.allowedPackage(page.pkg) ||
           page.context.multiWindow || page.context.keyboardVisible ||
           page.nodes.any{it.edit || it.kind==AgentScreenPolicy.Role.DIALOG ||
               it.kind==AgentScreenPolicy.Role.WEB_CONTENT || it.labels.any{l->l.lowercase(java.util.Locale.ROOT) in searchButtons(page.pkg)}})return null
        val icon=page.nodes.singleOrNull{it.id in setOf("action_search","search_button","menu_search","search_icon","open_search")} ?: return null
        return icon.takeIf{ it.kind==AgentScreenPolicy.Role.BUTTON && it.enabled && it.tap &&
            !it.selected && !it.unsafe && it.labels.isEmpty() && it.checked==null &&
            page.nodes.none{child->child.path.startsWith(it.path+"/")} }
    }
    fun openedSearch(before:AgentScreenPolicy.Page,after:AgentScreenPolicy.Page,index:Int,goal:AgentStep?):Boolean {
        if(goal?.verb!="type" || before.pkg!=after.pkg || before.window!=after.window || before.frame!=after.frame ||
            before.context.multiWindow || after.context.multiWindow ||
            after.time-before.time !in 1L..12_000L || !safeNavigationPage(before) ||
            after.nodes.any { it.kind==AgentScreenPolicy.Role.DIALOG || it.kind==AgentScreenPolicy.Role.WEB_CONTENT } ||
            !AgentScreenPolicy.authorized(before,before,index,"tap",""))return false
        val names=searchButtons(before.pkg)
        val target=before.targets.getOrNull(index) ?: return false
        val direct=word(target.label) in names
        val intermediate=word(target.label) in searchSurfaces[before.pkg].orEmpty()
        if(!direct && !intermediate)return false
        val next=propose(goal,after,1,intermediate) ?: return false
        if(next.advances)return next.step==goal
        // The reviewed intermediate screen must have exposed a *new* direct
        // search affordance. An ad, permission dialog or unrelated page change
        // isn't progress, and can never cause a blind replay.
        return intermediate && before.nodes.none { n -> n.labels.any { word(it) in names } } &&
            opensSearchDirectly(after,next)
    }

    data class Proposal(val index:Int,val step:AgentStep,val advances:Boolean)
    // Count only allowed actionable affordances. Never include labels, values,
    // package, IDs, coordinates, screenshots or untrusted display strings.
    fun publicSummary(page:AgentScreenPolicy.Page): String? {
        if(!AgentScreenPolicy.allowedPackage(page.pkg))return null
        val supported=page.targets.filter { target ->
            page.nodes.getOrNull(target.index)?.unsafe==false
        }
        val tap=supported.count { "tap" in it.verbs }
        val edit=supported.count { "type" in it.verbs }
        val scroll=supported.count { "forward" in it.verbs || "backward" in it.verbs }
        return "Supported controls on this screen: buttons $tap; empty search fields $edit; scroll areas $scroll. Other controls may be unavailable."
    }
    private fun resolveTarget(page:AgentScreenPolicy.Page,step:AgentStep):Int? =
        page.resolveLabel(step.verb,step.label)
    fun propose(goal:AgentStep,page:AgentScreenPolicy.Page,detours:Int,seenEntry:Boolean=false):Proposal? {
        // A single empty Search is not unique if a second supported Search
        // already contains text. Never select the convenient empty field.
        if(goal.verb=="type" && page.nodes.count { it.edit && !it.unsafe }>1)return null
        fun match(step:AgentStep,advance:Boolean):Proposal? =
            resolveTarget(page,step)?.let { Proposal(it,step,advance) }
        match(goal,true)?.let{return it}
        if(detours>=3)return null
        if(goal.verb=="type"){
            if(!safeNavigationPage(page) || (detours!=0 && !(detours==1 && seenEntry)))return null
            val names=searchButtons(page.pkg)
            // Never work around an ambiguous or inaccessible direct control.
            if(page.nodes.any{n -> n.labels.any{word(it) in names}})
                return navigationButton(page,names)
            if(detours!=0)return null
            return navigationButton(page,searchSurfaces[page.pkg] ?: return null)
        }
        if(goal.verb!="tap" || page.findText(goal.label))return null
        // If a single list is already at its end, offer backward navigation
        // instead of assuming the desired label is below. It is a new,
        // separately reviewed detour and counts against the same small cap.
        return match(AgentStep("forward","",""),false) ?: match(AgentStep("backward","",""),false)
    }
}

/** One approved app and plan. Only deterministic search entry and list navigation
 * can run without a separate tap review. No model, text or image grants authority. */
internal class AgentAutomation(private val app:String,private val plan:AgentPlan) {
    private var window:Int?=null
    private var frame:AgentScreenPolicy.Box?=null
    private var active=true
    fun stop(){active=false}
    private fun matchesWindow(page:AgentScreenPolicy.Page):Boolean {
        if(!active || page.pkg!=app || page.context.multiWindow || page.nodes.any {
            it.kind==AgentScreenPolicy.Role.DIALOG || it.kind==AgentScreenPolicy.Role.WEB_CONTENT
        })return false
        if(window==null){window=page.window;frame=page.frame}
        return window==page.window && frame==page.frame
    }
    fun canReuse(page:AgentScreenPolicy.Page):Boolean =
        matchesWindow(page) && plan.alreadyMet(page) &&
        plan.evaluate(page,0).block==AgentPlan.Block.CONFLICTING_ENTRY &&
        page.nodes.single{it.edit}.let{it.enabled && it.kind==AgentScreenPolicy.Role.SEARCH_FIELD}
    fun candidate(page:AgentScreenPolicy.Page,detours:Int):AgentPlanner.Proposal? {
        if(!matchesWindow(page))return null
        val goal=plan.current ?: return null
        val proposal=plan.evaluate(page,detours).suggestion ?: return null
        val target=page.targets.getOrNull(proposal.index) ?: return null
        val node=page.nodes[target.index]
        val step=proposal.step
        if(node.unsafe || node.checked!=null || !node.enabled ||
            !AgentScreenPolicy.authorized(page,page,proposal.index,step.verb,step.text))return null
        return proposal.takeIf { when(step.verb) {
            "tap" -> AgentPlanner.opensSearchDirectly(page,proposal) && goal.verb=="type" && node.kind==AgentScreenPolicy.Role.BUTTON &&
                node.labels.singleOrNull()?.equals(step.label,true)==true
            "type" -> goal==step && node.kind==AgentScreenPolicy.Role.SEARCH_FIELD &&
                page.nodes.count{it.edit}==1 && node.value==""
            "forward","backward" -> node.kind==AgentScreenPolicy.Role.LIST &&
                page.nodes.count{it.scrollable}==1 && !page.context.keyboardVisible
            else -> false
        } }
    }
}

/** A saved shape has no arguments and is invalid after update, expiry or clock rollback. */
internal object AgentShortcutProof {
  private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
  fun fromRecord(record:String, version:Long, now:Long):String? {
    if (record.length > 80) return null
    val parts=record.split(':')
    if (parts.size!=3 || parts[0].toLongOrNull()!=version) return null
    val created=parts[1].toLongOrNull() ?: return null
    if (created<=0 || created>now || now-created>=MAX_AGE_MS) return null
    return when(parts[2]) { "search" -> "v1:search"; "search-scroll" -> "v1:search-scroll"; else -> null }
  }
}


/** A local replay template, not a stored action. Public tab tokens are a separately enabled
 * capability; no arbitrary observed labels, search words, element IDs or coordinates may enter it. */
internal object VerifiedRoute {
    data class Snapshot(val stamp:String,val routes:List<VerifiedRoute.Entry>){
        val publicTabs get()=stamp.endsWith(":tabs")
    }
    /** Migration ordering matters: an existing encrypted record is authoritative even
     * when opening it fails. Commit and independently read back sanitized data before
     * discarding the old record. IO/key failure never silently creates a new enrollment. */
    fun restore(readSealed:()->ByteArray?,readLegacy:()->ByteArray?,version:()->String,now:Long,
                persist:(Snapshot)->Unit,eraseAll:()->Boolean,eraseLegacy:()->Unit):Snapshot? {
        val encrypted=readSealed()
        val plain=encrypted ?:readLegacy() ?:return null
        val rows=try {require(plain.size in 1..512);plain.decodeToString(throwOnInvalidSequence=true).lines()}finally{plain.fill(0)}
        val prefix=version();val stamp=rows.first()
        if(!stamp.startsWith(prefix)||stamp.removePrefix(prefix).removeSuffix(":tabs").toLongOrNull()==null){
            check(eraseAll()){"Could not remove obsolete workflow data"};return null
        }
        val result=Snapshot(stamp,VerifiedRoute.read(rows.drop(1),now,stamp.endsWith(":tabs")))
        if(encrypted==null||rows.drop(1)!=result.routes.map{it.record()})persist(result)
        eraseLegacy()
        return result
    }

    private const val lifetime=30L*24*60*60*1000
    private const val capacity=4
    private val tabs=mapOf("Videos" to 'V',"Library" to 'L',"Photos" to 'P',"Albums" to 'A',
        "Music" to 'M',"Explore" to 'E',"Trending" to 'T',"Downloads" to 'D')
    fun valid(shape:String,publicTabs:Boolean=false)=shape.length in 2..6 &&
        shape.all { it in "QFB" || publicTabs && it in tabs.values } && shape.count{it=='Q'}<=1
    /** Deliberately refuses query, scroll and mixed templates on the voice itinerary path. */
    fun tabOrder(shape:String):List<String>? {
        if(!valid(shape,true))return null
        return shape.map { token -> tabs.entries.singleOrNull { it.value==token }?.key ?: return null }
    }
    fun shape(steps:List<AgentStep>,publicTabs:Boolean=false):String? {
        val result=StringBuilder()
        for(step in steps) result.append(when(step.verb){
            "forward" -> 'F'
            "backward" -> 'B'
            "type" -> if(step.label=="Search" && AgentScreenPolicy.permittedQuery(step.text)) 'Q' else return null
            "tap" -> if(publicTabs && step.text.isEmpty())tabs[step.label] ?: return null else return null
            else -> return null
        })
        return result.toString().takeIf {valid(it,publicTabs)}
    }
    // Closed, user-chosen nicknames. Never persist arbitrary input or free text from an app.
    private val prefixes=mapOf("Morning" to "सुबह","Evening" to "शाम","Daily" to "दैनिक","Quick" to "त्वरित","Weekend" to "सप्ताहांत","Project" to "प्रोजेक्ट","My" to "मेरा")
    private val names=mapOf("Study" to "पढ़ाई","Music" to "संगीत","Browse" to "ब्राउज़","Research" to "शोध","Search" to "खोज","Review" to "समीक्षा","Routine" to "दिनचर्या","Practice" to "अभ्यास")
    /** A language-independent key used only for disambiguating a local, reviewed name.
     * Keep the exact approved spelling for display. No arbitrary personal text or code. */
    fun nameKey(name:String?):String? {
        if(name==null||name.length !in 3..28)return null
        val words=name.split(' ');if(words.size!=2)return null
        if(words[0] in prefixes.keys && words[1] in names.keys)return name
        val p=prefixes.entries.singleOrNull{it.value==words[0]}?.key ?: return null
        val n=names.entries.singleOrNull{it.value==words[1]}?.key ?: return null
        return "$p $n"
    }
    fun validName(name:String)=nameKey(name)!=null
    // Speech recognition can transliterate one token but keep the other in Hindi.
    // These are aliases ONLY for the fixed user-chosen nickname vocabulary. This
    // method does not name, retain, execute, or learn anything from speech.
    private val spokenPrefixes=mapOf("subah" to "Morning","shaam" to "Evening","sham" to "Evening",
        "dainik" to "Daily","tvarit" to "Quick","saptahant" to "Weekend","mera" to "My","meri" to "My")
    private val spokenNames=mapOf("padhai" to "Study","padhayi" to "Study","sangeet" to "Music",
        "sangit" to "Music","shodh" to "Research","khoj" to "Search","samiksha" to "Review",
        "dincharya" to "Routine","abhyas" to "Practice")
    fun spokenName(name:String):String? {
        val terms=name.split(' ');if(terms.size!=2 || name.length !in 3..28)return null
        fun key(word:String,names:Map<String,String>,aliases:Map<String,String>)=
            names.entries.singleOrNull{it.key.equals(word,true)||it.value==word}?.key ?:aliases[word]
        val prefix=key(terms[0],prefixes,spokenPrefixes) ?:return null
        val noun=key(terms[1],names,spokenNames) ?:return null
        return "$prefix $noun".takeIf(::validName)
    }
    data class Entry(val shape:String,val created:Long,val name:String?=null,
            val successes:Int=1,val misses:Int=0,val consecutiveMisses:Int=0) {
        val suspended get()=consecutiveMisses>=2
        // The initial V9-compatible record already represents one independently verified use.
        fun record():String {
            val old=if(name==null)"$shape:$created" else "$shape:$created:$name"
            return if(successes==1&&misses==0&&consecutiveMisses==0)old
                else "$shape:$created:${name.orEmpty()}:$successes:$misses:$consecutiveMisses"
        }
        fun outcome(success:Boolean,now:Long):Entry {
            require(now>=created)
            // Age large samples by halving both counters. The number is evidence, not
            // a probability or guarantee of success on the next app layout.
            val aging=successes+misses>=32
            val good=if(aging)(successes+1)/2 else successes
            val bad=if(aging)misses/2 else misses
            return if(success)copy(created=now,successes=good+1,misses=bad,consecutiveMisses=0)
                else copy(successes=good,misses=bad+1,consecutiveMisses=minOf(2,consecutiveMisses+1))
        }
    }
    fun read(rows:List<String>,now:Long,publicTabs:Boolean=false):List<Entry> {
        if(rows.size>capacity)return emptyList()
        return rows.mapNotNull { row ->
            val fields=row.split(':')
            if(fields.size !in setOf(2,3,6))return@mapNotNull null
            val shape=fields[0]; val created=fields[1].toLongOrNull()
            val name=fields.getOrNull(2)?.takeUnless{fields.size==6&&it.isEmpty()}
            val good=if(fields.size==6)fields[3].toIntOrNull() else 1
            val bad=if(fields.size==6)fields[4].toIntOrNull() else 0
            val streak=if(fields.size==6)fields[5].toIntOrNull() else 0
            if(!valid(shape,publicTabs) || created==null || created<=0 || created>now || now-created>=lifetime ||
                (name!=null && !validName(name)) || good==null||bad==null||streak==null||
                good !in 1..32||bad !in 0..31||good+bad>32||streak !in 0..minOf(2,bad))null
            else Entry(shape,created,name,good,bad,streak)
        }.distinctBy{it.shape}
    }
    fun rename(routes:List<Entry>,shape:String,name:String?):List<Entry>? {
        if(routes.count{it.shape==shape}!=1 || (name!=null && (!validName(name) ||
            routes.any { it.shape!=shape && nameKey(it.name)==nameKey(name) }))) return null
        return routes.map { if(it.shape==shape) it.copy(name=name) else it }
    }
    /** Repair a nickname using an independently demonstrated alternative tab route.
     * Never invents steps/verification time, never discards the original demonstration,
     * and cannot silently repurpose another named shortcut. */
    /** One use. The only mutation payload is a rename between already observed routes.
     * No approval token from this type can execute an Android action. */
    class RepairReview private constructor(private val stamp:String,initial:List<Entry>,
            private val from:String,private val to:String,private val epoch:Long,private val at:Long){
        private val snapshot=initial.toList()
        private var spent=false
        fun consume(liveStamp:String,routes:List<Entry>,stop:Long,now:Long):List<Entry>? {
            if(spent)return null
            spent=true
            if(liveStamp!=stamp || snapshot!=routes || epoch!=stop || now<at || now-at>=30_000L)return null
            return repair(routes,from,to)
        }
        companion object {
            fun prepare(stamp:String,initial:List<Entry>,from:String,to:String,stop:Long,now:Long):RepairReview? {
                if(stamp.isBlank()||stop<0||now<0||repair(initial,from,to)==null)return null
                return RepairReview(stamp,initial,from,to,stop,now)
            }
        }
    }
    fun repair(routes:List<Entry>,from:String,to:String):List<Entry>? {
        if(from==to || routes.size !in 2..capacity)return null
        val before=routes.singleOrNull{it.shape==from} ?: return null
        val after=routes.singleOrNull{it.shape==to && !it.suspended} ?: return null
        val name=before.name ?:return null
        if(!validName(name)||after.name!=null||routes.count{nameKey(it.name)==nameKey(name)}!=1)return null
        for(shape in listOf(from,to)){
            val tabs=tabOrder(shape) ?:return null
            if(tabs.zipWithNext().any{(a,b)->a==b})return null
        }
        return routes.map { if(it===before)it.copy(name=null) else if(it===after)it.copy(name=name) else it }
    }
    fun remember(routes:List<Entry>,shape:String,now:Long,publicTabs:Boolean=false):List<Entry> {
        require(valid(shape,publicTabs) && now>0)
        val existing=routes.singleOrNull{it.shape==shape}
        val updated=if(existing!=null&&now>=existing.created)existing.outcome(true,now) else Entry(shape,now)
        return (listOf(updated)+routes.filter{it.shape!=shape}).take(capacity)
    }
}
