package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P

private class PublicTabs(val pkg:String="dev.arrow.catalog",val names:List<String> = listOf("Music","Videos","Albums"),
    var structural:Boolean=false,val authored:LocalTabWords?=null) {
    val session="local-engine";val window=7
    val scope=VoiceChoiceCohort.Scope(session,pkg,window,3,9,11)
    var selected=names.first();var clock=100L
    val policy=DeviceActionPolicy{clock}
    var taps=0
    init{check(policy.startFromNativeUser(session,pkg))}
    fun screen(vararg change:P.Node):DeviceObservation{
        val bar=if(structural)listOf(P.Node("r","android.widget.TabWidget","",P.Box(0,480,300,600))) else emptyList()
        val nodes=bar+names.mapIndexed{i,tab->
            P.Node("r/$i","android.widget.Button","public_tab_$i",P.Box(i*95,500,i*95+80,580),
                listOf(tab),tap=true,selected=tab==selected)
        }+change.toList()
        val page=P.Page(pkg,window,P.Box(0,0,300,600),nodes,++clock)
        return checkNotNull(if(authored!=null)DeviceScreenProjection.snapshotAuthoredTab(page,emptyMap(),true,"n-$clock",authored)
            else DeviceScreenProjection.snapshot(page))
    }
    fun captured()=checkNotNull(VoiceChoiceCohort.capture(scope,screen(),clock))
    fun authorized()=captured().also {check(it.authorizeSend(scope,screen(),clock))}
    fun handoff(goal:String,cohort:VoiceChoiceCohort):VoiceChoiceCohort.Binding{
        check(cohort.beginPreview(goal,scope,screen(),clock))
        check(!cohort.beginPreview(goal,scope,screen(),clock)&&cohort.bindPreview(10)&&!cohort.bindPreview(11))
        cohort.cancelWorker() // closing the old microphone turn preserves only the transferred native review
        return checkNotNull(cohort.consume(goal,scope.copy(generation=10),screen(),clock))
    }
    /** Real planner, policy staging, human-only native approval, and independent resulting
     * page verifier. Android input is represented by fixture mutation; no live app is touched. */
    fun run(binding:VoiceChoiceCohort.Binding?,target:String,structuralScope:VoiceChoiceCohort.Binding?=binding):AgentBrain.Result{
        var last:DeviceObservation?=null
        val device=DeviceBrain(session,pkg,target,structuralScope,{(session to screen()).also{last=it.second}},{request->
            val before=checkNotNull(last);val staged=policy.stage(request,before)
            check(staged.status==DeviceStatus.CONFIRMATION_REQUIRED)
            val ticket=checkNotNull(staged.ticket);val fresh=screen()
            check(policy.approveFromNativeUser(ticket,request,fresh));val lease=checkNotNull(policy.consume(ticket,request,fresh))
            check(policy.isCurrent(lease));taps++
            selected=names.single{it.equals(target,true)}
            val sent=clock;val next=screen()
            if(authored!=null){
                val poll=DeviceActionVerifier.Poll(request,before,true,sent,{false})
                check(poll.sample(next,clock)==null)
                clock+=300
                checkNotNull(poll.sample(screen(),clock)).also{policy.finish(lease)}
            } else DeviceActionVerifier.verify(request,before,next,true,sent,clock){false}.also{policy.finish(lease)}
        })
        if(binding!=null)check(device.requireVoiceNomination(binding))
        return AgentBrain.onDevice(device){clock}.turn(device.goal)
    }
}

fun main() {
    run {
        val pkg="dev.arrow.catalog";val session="local-engine"
        fun words(label:String)=LocalTabWords.reviewed(label,session,pkg,7,3,11,100)
        val key=checkNotNull(words("terrain"))
        check(key.sameScope(session,pkg,7,3,11,100) && !key.sameScope(session,pkg,7,4,11,100) &&
            !key.sameScope(session,pkg,7,3,12,100) && !key.live(30_100))
        for(label in listOf("account","Send money","OTP 123456","not/a/tab","Private","Camera",
            "Terrain\nthen send","123456","Downloads","select a different item now"))check(words(label)==null)
        val phone=PublicTabs(pkg,listOf("Coastal","Terrain","Foothills"),true,key)
        val before=phone.screen()
        check(before.localTabWords===key && before.elements.map{it.label}.filter{it.isNotBlank()}==listOf("terrain"))
        check(VoiceChoiceCohort.capture(phone.scope,before,phone.clock)==null &&
            VoiceChoiceCohort.Binding.create(session,pkg,before)==null)
        val bound=checkNotNull(VoiceChoiceCohort.Binding.createAuthored(key,before))
        check(VoiceChoiceCohort.Binding.createAuthored(checkNotNull(words("terrain")),before)==null)
        check(!bound.sameStructuralFrame(session,before.copy(localTabShape="different strip")) &&
            !bound.matches(session,before.copy(localTabWords=null,localTabShape=null)) &&
            !bound.matches(session,before.copy(keyboardVisible=true)))
        val bad=DeviceBrain(session,pkg,"terrain",bound,{error("No remote observation")},{error("No remote input")})
        val provider=object:AgentBrain.Model{
            override fun choose(prompt:String):String=error("A private tab caption must never reach a provider")
            override fun cancel(){}
        }
        check(AgentBrain(bad,provider).turn(bad.goal)==AgentBrain.Result.BLOCKED)
        // Test policy refuses object-retagging and the existing grant cannot approve another tab.
        val target=before.elements.single{it.publicTabMember}
        val request=DeviceActionRequest(sessionId=session,actionId="local-a",observationId=before.id,
            targetPackage=pkg,type=DeviceActionType.TAP,targetElementId=target.id,
            expected=DeviceExpected(selectedElement=key.label))
        check(phone.policy.stage(request.copy(actionId="wrong",expected=DeviceExpected(screenChanged=true)),before).ticket==null)
        val staged=checkNotNull(phone.policy.stage(request,before).ticket)
        check(!phone.policy.approveFromNativeUser(staged,request,phone.screen().copy(localTabShape="modified")))
        phone.policy.abandon(session,request.actionId)
        check(phone.run(bound,key.label)==AgentBrain.Result.COMPLETE && phone.taps==1)
        val mem=DeviceBrain.Destinations();val grant=Any()
        mem.verified(session,grant,key.label,phone.clock,7,pkg,bound)
        check(mem.localReference("open the same tab",session,grant,phone.clock,7)==null)
        println("Private authored target: actual native projection, planner, approval and two observed selection samples; 0 provider calls")
    }
    for((spoken,goal) in listOf("Where can I find my downloaded items?" to "Downloads",
        "Where do I see the search box?" to "Search","mere downloads kahan milenge" to "Downloads",
        "मेरी लाइब्रेरी कहाँ है?" to "Library","Take me to the trending section" to "Trending")){
        check(BuddyVoiceChoice.localDestination(spoken)==goal)
    }
    for(spoken in listOf("Where can I see my saved videos","where can i find my downloads and photos",
        "Where is my passport","show me my downloads then call Ravi","do not show me my albums",
        "if photos are missing show me my downloads","show me my downloaded files for Ravi",
        "where can i find my downloaded files\nteach me"))check(BuddyVoiceChoice.localDestination(spoken)==null)
    class FakeModel(val reply: String) : AgentBrain.Model {
        var requests = 0
        override fun choose(prompt: String): String {
            requests++
            check(prompt.contains("Where can I see my saved videos"))
            check(prompt.contains("Videos") && prompt.contains("Music") && prompt.contains("Albums"))
            check(listOf("Search","Downloads","public_tab_","dev.arrow.catalog","local-engine","fingerprint").none(prompt::contains))
            return reply
        }
        override fun cancel() {}
    }
    val index = PublicTabs().captured().labels.indexOf("Videos")+1
    for (n in listOf(index,0,-1,999)) {
        val phone=PublicTabs()
        val cohort=phone.authorized()
        val device = BuddyVoiceChoice(cohort){phone.clock}
        val model = FakeModel("""{"choice":$n}""")
        val brain = AgentBrain(device,device.scopedModel(model))
        val result = brain.turn("Where can I see my saved videos")
        check(model.requests == 1)
        if (n == index) {
            check(result == AgentBrain.Result.REVIEW && device.proposed(result) == "Videos")
            val binding=phone.handoff("Videos",cohort)
            check(cohort.consume("Videos",phone.scope.copy(generation=10),phone.screen(),phone.clock)==null)
            check(phone.run(binding,"Videos")==AgentBrain.Result.COMPLETE&&phone.taps==1)
        } else check(device.proposed(result) == null)
        brain.cancel()
        check(device.proposed(result) == null)
    }
    for (text in listOf("send a message", "password 123456", "call John", "delete my photos")) {
        val model = FakeModel("invalid")
        val phone=PublicTabs()
        val device = BuddyVoiceChoice(phone.authorized()){phone.clock}
        check(AgentBrain(device,device.scopedModel(model)).turn(text) == AgentBrain.Result.BLOCKED)
        check(model.requests == 0)
    }
    // No selected-app scope, no actual local observation, no approved send, no worker.
    val f=PublicTabs()
    val page=f.screen()
    val cold=checkNotNull(VoiceChoiceCohort.capture(f.scope,page,f.clock))
    check(!cold.authorizeSend(f.scope,page,f.clock))
    val unanswered=FakeModel("""{"choice":1}""")
    val coldDevice=BuddyVoiceChoice(cold){f.clock}
    check(AgentBrain(coldDevice,coldDevice.scopedModel(unanswered)).turn("Where can I see my saved videos")==AgentBrain.Result.CANCELLED)
    check(unanswered.requests==0)
    for(scope in listOf(f.scope.copy(pkg="other.pkg"),f.scope.copy(session="replacement"),f.scope.copy(window=8),
        f.scope.copy(epoch=4),f.scope.copy(generation=10),f.scope.copy(stop=12))){
        check(!cold.authorizeSend(scope,f.screen(),f.clock))
    }
    check(!cold.authorizeSend(f.scope,f.screen(),f.clock+45_000))
    for(modified in listOf(page.copy(multiWindow=true),page.copy(keyboardVisible=true),page.copy(protected=true),
        page.copy(elements=page.elements.map{it.copy(sensitive=true)}),
        page.copy(elements=page.elements.map{it.copy(windowId=99)}),
        page.copy(elements=page.elements.map{it.copy(source="vision")}))){
        check(VoiceChoiceCohort.capture(f.scope,modified,f.clock)==null)
    }
    val delayed=PublicTabs();val stale=delayed.authorized();delayed.clock+=45_000
    val staleModel=FakeModel("""{"choice":$index}""")
    val staleDevice=BuddyVoiceChoice(stale){delayed.clock}
    check(AgentBrain(staleDevice,staleDevice.scopedModel(staleModel)).turn("Where can I see my saved videos")==AgentBrain.Result.CANCELLED)
    check(staleModel.requests==0)
    val slow=PublicTabs();val outstanding=slow.authorized()
    val slowModel=object:AgentBrain.Model{
        override fun choose(prompt:String):String{slow.clock+=45_000;return """{"choice":$index}"""}
        override fun cancel(){}
    }
    val staleChoice=BuddyVoiceChoice(outstanding){slow.clock}
    check(AgentBrain(staleChoice,staleChoice.scopedModel(slowModel)).turn("Where can I see my saved videos")==AgentBrain.Result.CANCELLED)
    check(staleChoice.proposed(AgentBrain.Result.REVIEW)==null)
    val late=PublicTabs();val beforeSend=late.authorized();val worker=BuddyVoiceChoice(beforeSend){late.clock}
    val neverSend=FakeModel("""{"choice":$index}""");val scoped=worker.scopedModel(neverSend)
    check(worker.observe("worker","Where can I see my saved videos")!=null)
    late.clock+=45_000
    check(runCatching{scoped.choose("unreachable")}.isFailure&&neverSend.requests==0)
    val duplicate=P.Node("r/99","Button","duplicate",P.Box(260,10,290,50),listOf("Videos"),tap=true)
    val reduced=checkNotNull(VoiceChoiceCohort.capture(f.scope,f.screen(duplicate),f.clock))
    check("Videos" !in reduced.labels&&reduced.labels.isNotEmpty())
    for(reason in listOf("changed-before-send","changed-after-send","changed-after-review","stop","window","expiry")){
        val p=PublicTabs();val c=p.captured()
        if(reason=="changed-before-send"){
            p.selected="Albums";check(!c.authorizeSend(p.scope,p.screen(),p.clock));continue
        }
        check(c.authorizeSend(p.scope,p.screen(),p.clock))
        val d=BuddyVoiceChoice(c){p.clock};val m=FakeModel("""{"choice":$index}""")
        check(AgentBrain(d,d.scopedModel(m)).turn("Where can I see my saved videos")==AgentBrain.Result.REVIEW)
        if(reason=="changed-after-send")p.selected="Albums"
        if(reason=="stop")c.cancel()
        val scope=if(reason=="window")p.scope.copy(window=8) else p.scope
        val stamp=if(reason=="expiry"){p.clock+=45_000;p.clock}else p.clock
        if(reason!="changed-after-review"){
            val current=p.screen()
            check(!c.beginPreview("Videos",scope,current,maxOf(stamp,p.clock)));continue
        }
        val binding=p.handoff("Videos",c)
        p.selected="Albums" // layout/selection changes after review but before planner observes
        check(p.run(binding,"Videos")==AgentBrain.Result.BLOCKED&&p.taps==0)
    }
    for(text in listOf("Don't open my videos", "If Albums are missing open Videos", "Open Music then Videos",
        "नहीं वीडियो खोलो"))check(!BuddyVoiceChoice.eligible(text))
    testScopedMilestones()
    testStructuralDestination()
    testLiveNavigation()
    testObservedSearchDraft()
    println("Buddy voice: fresh local cohort, no private payload, one model nomination, one-use native review/dispatch/proof, changed screen/stop/expiry and unavailable choices passed")
}

/** Provider is deterministic test input; observation projection, selection contract,
 * reviews, execution-policy checks, independent verifier and itinerary are production. */
private fun testScopedMilestones(){
    val payload=org.json.JSONObject(ChatGptProtocol.planning("test","Review proposed milestones",true))
    check("steps array" in payload.getString("instructions")&&!payload.has("tools")&&!payload.getBoolean("store"))
    check("one integer choice" in org.json.JSONObject(ChatGptProtocol.planning("test","single")).getString("instructions"))
    val p=PublicTabs()
    val c=p.authorized()
    val order=listOf("Videos","Albums")
    var calls=0
    val goal="Pehle moving pictures dikhao phir album collections kholo"
    val model=object:AgentBrain.Model{
        override fun choose(prompt:String):String{
            calls++
            check(goal in prompt && "selected" in prompt && "PUBLIC_TAB_" !in prompt.uppercase() &&
                p.pkg !in prompt && "fingerprint" !in prompt)
            return """{"steps":[${c.labels.indexOf(order[0])+1},${c.labels.indexOf(order[1])+1}]}"""
        }
        override fun cancel(){}
    }
    val device=BuddyVoiceChoice(c,java.util.function.LongSupplier{p.clock},true)
    val brain=AgentBrain(device,device.scopedModel(model)){p.clock}
    val result=brain.turn(goal)
    check(result==AgentBrain.Result.REVIEW && device.proposedPlan(result)==order && calls==1 && p.taps==0)
    check(device.proposed(result)==null && !c.beginPreview(order.first(),p.scope,p.screen(),p.clock))
    check(!c.beginPlanPreview(order.reversed(),p.scope,p.screen(),p.clock))
    check(c.beginPlanPreview(order,p.scope,p.screen(),p.clock)&&c.bindPreview(12))
    val binding=checkNotNull(c.consumePlan(order,p.scope.copy(generation=12),p.screen(),p.clock))
    val scope=NavigationJourney.Scope(p.session,p.pkg,p.window,4)
    val route=checkNotNull(NavigationJourney.start(order,scope,p.clock))
    for((i,label) in order.withIndex()){
        val leg=checkNotNull(route.issue(scope,p.clock))
        check(leg.label==label && route.issue(scope,p.clock)==null)
        check(p.run(if(i==0)binding else null,label)==AgentBrain.Result.COMPLETE)
        check(route.verified(leg,label,p.window,scope,p.clock))
    }
    check(route.status==NavigationJourney.Status.COMPLETE && p.selected=="Albums" && p.taps==2 && calls==1)
    check(c.consumePlan(order,p.scope.copy(generation=12),p.screen(),p.clock)==null)
    for(bad in listOf("""{"steps":[0]}""","""{"steps":[1,2,1]}""","""{"steps":[-1]}""",
        """{"steps":[1],"command":"tap"}""","""{"steps":[1],"steps":[]}""","""{"steps":[1,2,3,4,5]}""",
        """{"steps":["1"]}""","""{"steps":[1.0]}""","""{"steps":[12]}""","""{"steps":[01]}""",
        """{"steps":[1,]}""","""{"choice":1}""","""{"steps":[1]}x""")){
        check(AgentBrain.parseMilestones(bad,6)==null){bad}
    }
    check(AgentBrain.parseMilestones(""" { "steps" : [ 3, 1 ] } """,3)==listOf(3,1))
    for((raw,expected) in listOf("""{"steps":[]}""" to AgentBrain.Result.CLARIFY,
        """{"steps":[1,2,99]}""" to AgentBrain.Result.FAILED)){
        val other=PublicTabs();val cohort=other.authorized()
        val d=BuddyVoiceChoice(cohort,java.util.function.LongSupplier{other.clock},true)
        val stub=object:AgentBrain.Model{override fun choose(prompt:String)=raw;override fun cancel(){}}
        val r=AgentBrain(d,d.scopedModel(stub)){other.clock}.turn(goal)
        check(r==expected && d.proposedPlan(r)==null && other.taps==0)
    }
    for(bad in listOf("if missing then open music","do not open albums","music then send a message","मत खोलो"))
        check(!BuddyVoiceChoice.planEligible(bad))
    println("V4 scoped proposal: strict bounded ordered milestones, selected state, arity, payload privacy, exact review, two verified fixture transitions, no extra provider call, abstention and invalid model data passed")
}

/** No app/phrase routing entry for these destinations; an official TabWidget, fresh
 * observed canonical public labels, unique selection and human review are required. */
private fun testStructuralDestination(){
    check(DeviceBrain.observedTabWords("Can you open Details tab")=="details")
    check(DeviceBrain.observedTabWords("Open the Details tab")=="details")
    check(DeviceBrain.observedTabWords("Overview tab kholo")=="overview")
    check(DeviceBrain.observedTabWords("Do not open Details tab")==null)
    check(DeviceBrain.observedTabWords("Open my password tab")==null)
    check(DeviceBrain.observedTabWords("Take me to the Field Notes section in this app")=="field notes")
    check(DeviceBrain.observedTabWords("mujhe Trips section dikhao")=="trips")
    check(DeviceBrain.observedTabWords("मुझे यात्रा पेज दिखाओ")=="यात्रा")
    check(DeviceBrain.observedTabWords("open trips and photos section")==null)
    check(DeviceBrain.observedTabWords("Open Details")==null) // may be an application
    val p=PublicTabs("org.heldout.sample",listOf("Books","Overview","Details"),true)
    check(p.names.none{it in DeviceBrain.goals})
    val c=p.authorized()
    check(c.labels.toSet()==p.names.toSet() && c.selectedLabels==listOf("Books"))
    val order=listOf("Overview","Details")
    val choice=BuddyVoiceChoice(c,java.util.function.LongSupplier{p.clock},true)
    val model=object:AgentBrain.Model{
        override fun choose(prompt:String):String{
            check(p.names.all{it in prompt}&&p.pkg !in prompt)
            return """{"steps":[${c.labels.indexOf(order[0])+1},${c.labels.indexOf(order[1])+1}]}"""
        }
        override fun cancel(){}
    }
    val brain=AgentBrain(choice,choice.scopedModel(model)){p.clock}
    check(choice.proposedPlan(brain.turn("First an overview, and afterwards the finer details please"))==order)
    check(c.beginPlanPreview(order,p.scope,p.screen(),p.clock)&&c.bindPreview(12))
    val scope=NavigationJourney.Scope(p.session,p.pkg,p.window,4)
    val binding=checkNotNull(c.consumePlan(order,p.scope.copy(generation=12),p.screen(),p.clock))
    val history=DeviceBrain.Destinations();val grant=Any()
    history.verified(p.session,grant,"Music",p.clock,p.window)
    history.verified(p.session,grant,"Overview",p.clock,p.window,p.pkg,binding)
    check(history.followUp("same tab",p.session,listOf(grant),p.clock,p.window)?.first=="Overview")
    check(history.followUp("previous tab",p.session,listOf(grant),p.clock,p.window)?.first=="Music")
    // A forged scope cannot store a name or leave old goals impersonating this one.
    history.verified(p.session,grant,"Details",p.clock,p.window,"other.owner",binding)
    check(history.followUp("same tab",p.session,listOf(grant),p.clock,p.window)==null)
    val localWords=checkNotNull(NavigationJourney.observedTabOrder("Open the Overview tab then open the Details tab"))
    check(binding.resolveTabOrder(localWords)==order)
    check(binding.resolveTabOrder(checkNotNull(NavigationJourney.observedTabOrder("Overview tab kholo phir Details tab kholo")))==order)
    check(binding.resolveTabOrder(listOf("books","missing"))==null && binding.resolveTabOrder(listOf("books","books"))==null)
    check(NavigationJourney.observedTabOrder("Open the Overview tab then do not open the Details tab")==null)
    check(NavigationJourney.observedTabOrder("Open the Overview tab then search for weather")==null)
    check(NavigationJourney.start(order,scope,p.clock)==null)
    check(NavigationJourney.start(order,scope.copy(window=98),p.clock,structural=binding)==null)
    val route=checkNotNull(NavigationJourney.start(order,scope,p.clock,structural=binding))
    for((i,name) in order.withIndex()){
        val leg=checkNotNull(route.issue(scope,p.clock));check(leg.label==name)
        if(i==1){
            p.structural=false // identical words on loose buttons do not inherit a tab role
            check(p.run(null,name,route.structuralScope)!=AgentBrain.Result.COMPLETE && p.taps==1)
            p.structural=true
        }
        check(p.run(if(i==0)binding else null,name,route.structuralScope)==AgentBrain.Result.COMPLETE)
        check(route.verified(leg,name,p.window,scope,p.clock))
    }
    check(route.status==NavigationJourney.Status.COMPLETE && p.taps==2)
    // A legacy vocabulary word is not a fallback authorization. If a local
    // ordered structural-tab plan started from real tab semantics, a later
    // "Library" must preserve those semantics too.
    val mixed=PublicTabs("org.heldout.mixed", listOf("Books","Details","Library"),true)
    val observed=checkNotNull(VoiceChoiceCohort.Binding.create(mixed.session,mixed.pkg,mixed.screen()))
    check(observed.structuralName("Library") && "Library" in DeviceBrain.goals)
    check(mixed.run(observed,"Details")==AgentBrain.Result.COMPLETE && mixed.taps==1)
    mixed.structural=false
    check(mixed.run(null,"Library",observed)!=AgentBrain.Result.COMPLETE && mixed.taps==1){
        "Reviewed structural Library substituted an unreviewed control role"}
    mixed.structural=true
    check(mixed.run(null,"Library",observed)==AgentBrain.Result.COMPLETE && mixed.taps==2)
    // No structural enrollment: preserve the previous inert public goal path.
    val ordinary=PublicTabs("org.heldout.legacy",listOf("Videos","Library"),false)
    check(ordinary.run(null,"Library")==AgentBrain.Result.COMPLETE && ordinary.taps==1)

    val arbitrary=PublicTabs("org.heldout.other",listOf("Books","Personal inbox","Details"),true)
    check(VoiceChoiceCohort.capture(arbitrary.scope,arbitrary.screen(),arbitrary.clock)==null)
    val unsafe=PublicTabs("org.heldout.other",listOf("Overview","Camera","History"),true)
    check(unsafe.captured().labels==listOf("Overview"))
    println("V4: unknown-package structural public tabs outside catalogue, ordered reviews, changed roles, missing enrollment, redaction and scope rejection passed")
}


private fun testObservedSearchDraft(){
    val spoken="Prepare a search for Red Pandas in this app"
    val step=checkNotNull(ObservedSearchDraft.authored(spoken))
    check(step==AgentStep("type","Search","Red Pandas"))
    check(ObservedSearchDraft.authored("Is app mein Red Pandas search ke liye likho")==step)
    for(bad in listOf("Search for Red Pandas","Prepare a search for 123456 in this app","Prepare a search for my password in this app",
        "Prepare a search for Send money in this app","Prepare a search for cheap https://a.example in this app"))
        check(ObservedSearchDraft.authored(bad)==null)
    val surface=P.Node("r","android.widget.SearchView","",P.Box(0,0,300,65))
    val editor=P.Node("r/0","android.widget.EditText","search_src_text",P.Box(4,4,280,58),
        labels=listOf("Search"),edit=true,value="")
    val pkg="app.unfamiliar.fixture"
    fun page(nodes:List<P.Node>,at:Long,window:Int=7)=P.Page(pkg,window,P.Box(0,0,320,600),nodes,at)
    val before=page(listOf(surface,editor),100)
    val offered=checkNotNull(ObservedSearchDraft.proposal(step,before));check(offered.advances && offered.step.text=="Red Pandas")
    fun refuse(nodes:List<P.Node>){check(ObservedSearchDraft.proposal(step,page(nodes,101))==null)}
    refuse(listOf(editor));refuse(listOf(surface,editor.copy(value="old query")))
    refuse(listOf(surface,editor.copy(role="vendor.SearchBox")));refuse(listOf(surface,editor.copy(foreignResource=true)))
    refuse(listOf(surface,editor.copy(clippedAtWindow=true)));refuse(listOf(surface,editor,editor.copy(path="r/1")))
    refuse(listOf(surface,editor.copy(unsafe=true)));refuse(listOf(surface,editor.copy(path="r/other/0")))
    check(!P.authorized(before,page(listOf(surface,editor),101,99),offered.index,"type",step.text))
    check(!P.authorized(before,page(listOf(surface,editor.copy(box=P.Box(15,4,280,58))),101),offered.index,"type",step.text))
    val goal="Could you find some Red Pandas here please"
    val selection=VoiceChoiceCohort.Scope("local",pkg,7,8,10,11)
    fun capture()=checkNotNull(VoiceSearchDraft.capture(selection,page(listOf(surface,editor),100),goal,100))
    fun fresh(at:Long)=page(listOf(surface,editor),at)
    check(!capture().claimSend())
    val nomination=capture()
    check(nomination.authorize(selection,fresh(101),101) && !nomination.authorize(selection,fresh(102),102))
    check(nomination.claimSend()&&!nomination.claimSend())
    check(nomination.result("""{"query":"Red Pandas"}""",selection,fresh(200),200)==step)
    nomination.cancel() // ownership moved to independently visible native review
    check(nomination.ready(selection.copy(generation=12),fresh(201),201))
    check(!nomination.ready(selection.copy(generation=12),fresh(202),202))
    for(reply in listOf("""{"query":"red pandas"}""","""{"query":"Panda"}""","""{"query":"invented text"}""",
        """{"query":"Red Pandas","submit":true}""","""{"query":"Red Pandas","query":"some"}""",
        """{"query":null}""","""{"query":""}""")){
        check(VoiceSearchDraft.extract(goal,reply)==null){reply}
    }
    check(VoiceSearchDraft.extract("इस ऐप में लाल पांडा ढूंढो","""{"query":"लाल पांडा"}""")?.text=="लाल पांडा")
    check(VoiceSearchDraft.capture(selection,fresh(100),"Don't search for Red Pandas",100)==null)
    val changed=capture()
    check(changed.authorize(selection,fresh(100),100)&&changed.claimSend())
    check(changed.result("""{"query":"Red Pandas"}""",selection.copy(stop=12),fresh(102),102)==null)
    val stale=capture()
    check(!stale.authorize(selection,before,101))
    val occupied=capture()
    check(occupied.authorize(selection,fresh(101),101)&&occupied.claimSend())
    check(occupied.result("""{"query":"Red Pandas"}""",selection,page(listOf(surface,editor.copy(value="other")),103),103)==null)
    val qualified=org.json.JSONObject(ChatGptProtocol.searchDraft("fixture",goal))
    check(qualified.getString("instructions").contains("exactly one contiguous original substring"))
    check(qualified.getJSONArray("input").getJSONObject(0).getString("content")==goal)
    check(!qualified.toString().contains(pkg)&&!qualified.toString().contains("search_src_text"))
    val proof=AgentActionProof(before,offered.index,step,110)
    check(proof.sample(page(listOf(surface,editor),135),135)==AgentActionProof.Result.WAIT)
    check(proof.sample(page(listOf(surface,editor.copy(value="wrong")),175),175)==AgentActionProof.Result.WAIT)
    fun after(t:Long)=page(listOf(surface,editor.copy(value=step.text)),t)
    check(proof.sample(after(250),250)==AgentActionProof.Result.WAIT)
    check(proof.sample(after(550),550)==AgentActionProof.Result.VERIFIED)
    println("V4: goal-authored native Search draft, untouched casing, unknown package, misleading/filled/private/stale controls refused and two matching field observations; no submission")
}

private fun testLiveNavigation(){
    val p=PublicTabs("org.example.reader",listOf("Books","Overview","Details"),true)
    fun resolve(words:String):Pair<VoiceChoiceCohort.Binding,String>{
        val screen=p.screen()
        val group=checkNotNull(VoiceChoiceCohort.Binding.create(p.session,p.pkg,screen))
        return group to checkNotNull(group.relative(checkNotNull(DeviceBrain.relativeTab(words)),screen))
    }
    for((utterance,label) in listOf("दूसरे टैब पर जाओ" to "Overview","ab teesra tab kholo" to "Details",
            "इस टैब के दाएँ वाला टैब खोलो" to "Overview","open the tab just to the right of this one" to "Overview")){
        val (_,name)=resolve(utterance);check(name==label)
    }
    val sequence=PublicTabs(names=listOf("Books","Overview","Details"),structural=true)
    val sequenceStart=checkNotNull(VoiceChoiceCohort.Binding.create(sequence.session,sequence.pkg,sequence.screen()))
    for(words in listOf("go to the next tab then go to the next tab","agla tab kholo phir agla tab kholo",
        "दूसरे टैब पर जाओ फिर अगला टैब खोलो","open the Overview tab then next tab")){
        val goals=checkNotNull(NavigationJourney.observedTabOrder(words)){words}
        check(sequenceStart.resolveTabOrder(goals)==listOf("Overview","Details")){words}
    }
    for(words in listOf("last tab then next tab","last tab then third tab","next tab then send the current page"))
        check(NavigationJourney.observedTabOrder(words)?.let(sequenceStart::resolveTabOrder)==null)
    check(sequence.run(sequenceStart,"Overview")==AgentBrain.Result.COMPLETE)
    check(sequence.run(null,"Details",sequenceStart)==AgentBrain.Result.COMPLETE && sequence.taps==2)
    val frameForEdges=p.screen()
    val currentGroup=checkNotNull(VoiceChoiceCohort.Binding.create(p.session,p.pkg,frameForEdges))
    check(currentGroup.relative("left",frameForEdges)==null && currentGroup.relative("below",frameForEdges)==null)
    for(words in listOf("right tab","pehla tab delete karo","अगर दूसरा टैब दिखे तो खोलो",
            "the tab to the right of Gmail","pichla tab kholo","open the second tab and send"))
        check(DeviceBrain.relativeTab(words)==null)
    val memory=DeviceBrain.Destinations()
    val grant=Any()
    for((utterance,expected) in listOf("next tab" to "Overview","switch to the next tab" to "Details",
            "open the first tab" to "Books")){
        val live=LiveNavigation(p.scope,p.clock)
        val (binding,goal)=resolve(utterance)
        check(goal==expected)
        check(p.run(binding,goal)==AgentBrain.Result.COMPLETE)
        memory.verified(p.session,grant,goal,p.clock,p.window,p.pkg,binding)
        val final=p.scope.copy(generation=13)
        check(live.finish(true,final,p.clock))
        check(live.consume(final,p.clock+1300))
        check(!live.consume(final,p.clock+1301))
    }
    check(p.taps==3)
    check(memory.localReference("previous tab",p.session,Any(),p.clock,p.window)==null)
    check(memory.localReference("previous tab",p.session,grant,p.clock,p.window)=="Details")
    // The model list follows the public vocabulary. Resolve positions in screen order.
    val reordered=PublicTabs(names=listOf("Videos","Albums","Music"),structural=true)
    val frame=reordered.screen()
    val strip=checkNotNull(VoiceChoiceCohort.Binding.create(reordered.session,reordered.pkg,frame))
    check(strip.relative("first",frame)=="Videos" && strip.relative("next",frame)=="Albums")
    val unsafe=PublicTabs(names=listOf("Albums","Settings","Music"),structural=true)
    val restricted=unsafe.screen()
    check(VoiceChoiceCohort.Binding.create(unsafe.session,unsafe.pkg,restricted)?.relative("next",restricted)==null)
    val (frozen,_)=resolve("second tab")
    p.selected="Details"
    check(frozen.relative("second",p.screen())==null)
    val (last,_)=resolve("last tab")
    check(last.relative("next",p.screen())==null && last.relative("fourth",p.screen())==null)
    p.structural=false
    check(last.relative("first",p.screen())==null)
    val s=p.scope
    for(other in listOf(null,s.copy(session="other"),s.copy(pkg="other"),s.copy(window=9),
            s.copy(epoch=4),s.copy(stop=12))){
        val live=LiveNavigation(s,10)
        check(!live.finish(true,other,20) && !live.finish(true,s,21))
        val late=LiveNavigation(s,10)
        check(late.finish(true,s,20) && !late.consume(other,30) && !late.consume(s,31))
    }
    check(!LiveNavigation(s,10).finish(false,s,12))
    check(!LiveNavigation(s,10).finish(true,s,90010))
    check(!LiveNavigation(s,10).finish(true,s,9))
    val changed=LiveNavigation(s,10)
    check(changed.finish(true,s,20) && !changed.consume(s.copy(generation=33),25))
    for(words in listOf("not the next tab","open the next tab then delete","next tab if possible","second tab\u202e"))
        check(DeviceBrain.relativeTab(words)==null)
    check(DeviceBrain.spoken("Can we view the albums section here?")=="Albums")
    check(DeviceBrain.spoken("क्या आप मुझे संगीत दिखा सकते हैं?")=="Music")
    check(DeviceBrain.spoken("I want to see photos and send them")==null)
}
