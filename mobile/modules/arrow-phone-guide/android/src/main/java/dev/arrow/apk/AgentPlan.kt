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
  data class Decision(val suggestion:AgentPlanner.Proposal?,val notice:String)
  fun evaluate(page:AgentScreenPolicy.Page,detours:Int):Decision {
    val goal=current ?: return Decision(null,"No active step.")
    if(budgetExhausted)return Decision(null,"Session action limit reached. Stop and review a shorter task.")
    if(uncertainStep==index)return Decision(null,"This step may already have run. Stop and check its result before creating another plan.")
    if(!AgentScreenPolicy.allowedPackage(page.pkg))return Decision(null,"App outside the supported scope.")
    val p=AgentPlanner.propose(goal,page,detours)
      ?: return Decision(null,if(detours>=3)"Navigation limit reached. Navigate manually and rescan." else
        "No unique safe match. Navigate manually and rescan.")
    if(visit(page,p) in tried)return Decision(null,"This layout and action were already tried. Navigate manually and rescan.")
    return Decision(p,"")
  }
  // Idempotent recovery: a previous attempt or the person may already have
  // entered the exact search. A different field, another app/window or an
  // unverified manual "done" never advances this step.
  fun alreadyMet(page:AgentScreenPolicy.Page):Boolean {
    val goal=current ?: return false
    if(goal.verb!="type" || goal.label!="Search" || !AgentScreenPolicy.allowedPackage(page.pkg) ||
      !AgentScreenPolicy.permittedQuery(goal.text))return false
    val field=page.nodes.filter{it.edit}.singleOrNull() ?: return false
    return !field.unsafe && field.value==goal.text && field.labels.any{it.equals("Search",ignoreCase=true)}
  }
  fun verifyExisting(before:AgentScreenPolicy.Page,after:AgentScreenPolicy.Page):Boolean{
    if(verifying || !alreadyMet(before) || !alreadyMet(after) ||
       before.pkg!=after.pkg || before.window!=after.window || before.frame!=after.frame ||
       before.nodes!=after.nodes || after.time-before.time !in 1L..12_000L)return false
    cancelReview()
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
    if(!verified && issued!=null && advance)uncertainStep=index
    issued=null
    if(verified && advance && current!=null)index++
  }
}

/** A missing goal may need navigation first. Never substitute a different final action. */
internal object AgentPlanner {
    private val searchLabels=setOf("search","open search","खोजें","खोज")
    fun openedSearch(before:AgentScreenPolicy.Page,after:AgentScreenPolicy.Page,index:Int,goal:AgentStep?):Boolean =
        goal?.verb=="type" && before.pkg==after.pkg && before.window==after.window &&
        before.frame==after.frame && after.time-before.time in 1L..12_000L &&
        before.targets.getOrNull(index)?.label?.lowercase(java.util.Locale.ROOT) in searchLabels &&
        before.nodes.none{it.edit} && AgentScreenPolicy.authorized(before,before,index,"tap","") &&
        propose(goal,after,1)?.advances==true

    data class Proposal(val index:Int,val step:AgentStep,val advances:Boolean)
    fun propose(goal:AgentStep,page:AgentScreenPolicy.Page,detours:Int):Proposal? {
        fun match(step:AgentStep,advance:Boolean):Proposal? {
            val index=page.targets.indices.singleOrNull {
                val t=page.targets[it]
                step.matches(t.label,t.verbs)
            } ?: return null
            return Proposal(index,step,advance)
        }
        match(goal,true)?.let{return it}
        if(detours>=3)return null
        if(goal.verb=="type"){
            if(detours>0 || page.nodes.any{it.edit})return null
            val options=listOf("Search","Open search","खोजें","खोज").mapNotNull{match(AgentStep("tap",it,""),false)}
            return options.singleOrNull()
        }
        if(goal.verb!="tap" || page.findText(goal.label))return null
        // If a single list is already at its end, offer backward navigation
        // instead of assuming the desired label is below. It is a new,
        // separately reviewed detour and counts against the same small cap.
        return match(AgentStep("forward","",""),false) ?: match(AgentStep("backward","",""),false)
    }
}
