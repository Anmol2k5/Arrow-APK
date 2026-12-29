package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentRuntime as Runtime
import dev.arrow.apk.AgentRuntime.SearchState as S

private val frame=P.Box(0,0,900,1200)
private fun button(label:String,y:Int=0)=P.Node("r/$y","android.widget.Button","item",P.Box(0,y,400,y+80),listOf(label),tap=true)
private fun heading(label:String)=button(label).copy(tap=false,heading=true,role="android.widget.TextView")
private class World(var nodes:List<P.Node>):Runtime.Port,AgentBrain.AdaptiveModel {
    val phases=mutableListOf<AgentBrain.Phase>()
    var onPhase:(AgentBrain.Phase)->Unit={}
    override fun phase(phase:AgentBrain.Phase){phases+=phase;onPhase(phase)}
    lateinit var runtime:Runtime
    lateinit var goal:Runtime.Goal
    var memory:Runtime.Hints?=null
    override fun hints()=memory
    var time=10L
    var window=33
    var live=true
    var result=""
    val recoveries=mutableListOf<Boolean>()
    var choice=1
    var onReview:()->Unit={}
    var onModel:()->Unit={}
    var onShare:()->Unit={}
    var onLocate:()->Unit={}
    val disclosures=mutableListOf<List<String>>()
    var captures=0
    var outcome:(AgentStep)->Unit={}
    var callback:(()->Unit)?=null
    val taps=mutableListOf<String>()
    val prompts=mutableListOf<String>()
    val reviews=mutableListOf<String>()
    val events=java.util.PriorityQueue<Pair<Long,()->Unit>>(compareBy{it.first})
    override fun active()=live
    override fun now()=time
    override fun read()=P.Page("io.example.unknown",window,frame,nodes,time)
    override fun later(ms:Long,run:()->Unit){events.add(time+ms to run)}
    override fun review(label:String,accept:()->Unit){reviews+=label;onReview();callback=accept;accept()}
    val states=ArrayDeque<S>()
    var edits=0
    var editorClosed=false
    override fun reviewSearch(prompt:String,accept:()->Unit){
        reviews+=prompt
        onReview()
        accept()
        accept()
    }
    override fun editor(input:VoiceAppSearch)=object:Runtime.Editor{
        override fun sample()=states.removeFirstOrNull() ?: S.STOP
        override fun confirm():Boolean{check(!editorClosed && live);edits++;return true}
        override fun close(){editorClosed=true}
    }
    override fun share(labels:List<String>,accept:()->Unit){disclosures+=labels;onShare();accept()}
    override fun locate(page:P.Page,label:String,reply:(Boolean)->Unit){
        captures++
        onLocate()
        reply(true)
    }
    override fun plan(work:()->Int,reply:(Int)->Unit){reply(work())}
    override fun choose(prompt:String)=error("unexpected")
    override fun chooseStep(prompt:String,recover:Boolean):String{
        recoveries+=recover
        prompts+=prompt
        onModel()
        return """{"choice":$choice}"""
    }
    override fun cancel(){}
    override fun perform(page:P.Page,index:Int,step:AgentStep):Boolean {
        check(page.resolveLabel(step.verb,step.label)==index && live)
        taps+=step.label.ifEmpty{step.verb}
        outcome(step)
        return true
    }
    override fun clear(){events.clear()}
    override fun finish(message:String){check(result=="");result=message}
    fun run(words:String,connected:Boolean=false):Boolean {
        goal=checkNotNull(Runtime.Goal.parse(words)){words}
        runtime=Runtime(goal,this,if(goal.ai || connected && !goal.localOnly)this else null)
        runtime.start()
        while(events.isNotEmpty()){
            val (at,step)=events.remove()
            time=at
            step()
        }
        check(result.isNotEmpty())
        return result.startsWith("Verified")
    }
}
private fun searchCases(){
    fun world(vararg states:S)=World(listOf(button("Cobalt"))).also{it.states.addAll(states.toList())}
    val draft=world(S.OPEN,S.WAIT,S.TYPE,S.TYPED)
    check(draft.run("type Red Pandas in the search box") && draft.edits==2 && draft.editorClosed)
    val journey=world(S.TYPE,S.WAIT,S.SUBMIT,S.WAIT,S.RESULTS)
    journey.outcome={journey.nodes=listOf(heading("Cobalt"))}
    check(journey.run("go to Cobalt then search for Red Pandas") && journey.edits==2 &&
        journey.prompts.isEmpty() && journey.taps==listOf("Cobalt"))
    check(journey.reviews.last().contains("Red Pandas"))
    check(world(S.TYPE,S.RESULTS).run("ab Red Pandas search karo"))
    check(world(S.TYPE,S.RESULTS).run("सर्च हिमालय"))
    val partial=world(S.TYPE,S.TYPED)
    check(!partial.run("search Ronnie Gaming") && partial.result.contains("submit in app"))
    val stop=world(S.TYPE,S.RESULTS)
    stop.onReview={stop.live=false}
    check(!stop.run("find Blue Lake") && stop.edits==0 && stop.editorClosed)
    val repeated=world(S.TYPE,S.TYPE,S.RESULTS)
    check(!repeated.run("search Blue Lake") && repeated.edits==1)
    val wrong=world(S.TYPE,S.SUBMIT)
    check(!wrong.run("type River in search box") && wrong.edits==1)
    check(!world(S.RESULTS).run("search Blue Lake"))
    check(Runtime.Goal.parse("use AI to select Cobalt then search Blue Lake")==null)
    check(Runtime.Goal.parse("search Blue Lake then select Cobalt")==null)
    check(Runtime.Goal.parse("go to Cobalt then search OTP 4421")==null)
    val pkg="org.example.catalog"
    val field=DeviceElement("edit",pkg,3,"search_field",DeviceBounds(0,0,150,70),label="Search",resourceId="search_input",editable=true,focused=true)
    val search=DeviceElement("go",pkg,3,"button",DeviceBounds(151,0,240,70),label="Search",resourceId="search_button",clickable=true,actions=setOf("TAP"))
    val page=DeviceObservation("snapshot",pkg,3,DeviceBounds(0,0,600,900),100,"revision",listOf(field,search),keyboardVisible=true)
    val input=checkNotNull(VoiceAppSearch.parse("search Blue Lake"))
    check(input.submitButton("s",page)?.targetElementId=="go")
    check(VoiceAppSearch.parse("type Rain in search box")!!.submitButton("s",page)==null)
    for(bad in listOf(page.copy(keyboardVisible=false),page.copy(multiWindow=true),page.copy(protected=true),
        page.copy(elements=listOf(field.copy(focused=false),search)),page.copy(elements=listOf(field,search,search.copy(id="other"))),
        page.copy(elements=listOf(field,search.copy(label="Send"))),page.copy(elements=listOf(field,search.copy(resourceId="other"))),
        page.copy(elements=listOf(field,search.copy(bounds=field.bounds))),page.copy(elements=listOf(field,search.copy(windowId=8)))))
        check(input.submitButton("s",bad)==null)
    println("V8 search drafts, verified results, submission scope, mixed navigation, duplicate callbacks and Stop passed.")
}
private fun continuationCases(){
    val field=P.Node("r/0","android.widget.EditText","search_input",P.Box(0,0,400,80),
        listOf("Search"),edit=true,value="Blue Lake",appOwnedId=true)
    val list=P.Node("r/1","androidx.recyclerview.widget.RecyclerView","search_results",P.Box(0,100,400,700),
        listOf("Search results"),collection=P.CollectionAxis.VERTICAL,appOwnedId=true)
    val item=button("Blue Lake",120).copy(path="r/1/0",row=0,column=0,visibleText="Blue Lake")
    val results=listOf(field,list,item)
    val title=heading("Blue Lake").copy(visibleText="Blue Lake")
    val chain="search Blue Lake then open the matching result then select Photos"
    val port=World(results)
    port.states.addAll(listOf(S.TYPE,S.SUBMIT,S.RESULTS))
    port.outcome={ step -> port.nodes=if(step.label=="Blue Lake")listOf(title,button("Photos",110)) else listOf(heading("Photos")) }
    check(port.run(chain) && port.edits==2 && port.editorClosed && port.taps==listOf("Blue Lake","Photos")){port.result+port.taps}
    val follow=World(results)
    follow.outcome={follow.nodes=listOf(title)}
    check(follow.run("open matching result") && follow.reviews==listOf("Blue Lake"))
    for(bad in listOf(results+item.copy(path="r/1/1",row=1),results.dropLast(1)+item.copy(visibleText="Blue Lake Park"),
        listOf(field.copy(value="Other"),list,item),listOf(field,list.copy(id="suggestions"),item),
        listOf(field,list,item.copy(path="r/2")),listOf(field.copy(appOwnedId=false),list,item))){
        val denied=World(bad)
        check(!denied.run("open matching result") && denied.taps.isEmpty())
    }
    val changed=World(results)
    changed.onReview={changed.nodes=listOf(field.copy(value="Other"),list,item)}
    check(!changed.run("open matching result") && changed.taps.isEmpty())
    val wrong=World(results)
    wrong.outcome={wrong.nodes=listOf(title.copy(visibleText="Blue Lake Park"))}
    check(!wrong.run("open matching result") && wrong.taps.size==1)
    val noProof=World(results)
    noProof.states.addAll(listOf(S.TYPE,S.TYPED))
    check(!noProof.run(chain) && noProof.taps.isEmpty())
    check(Runtime.Goal.parse("type Blue Lake in search box then open matching result")==null)
    check(Runtime.Goal.parse("use AI to open matching result")==null)
    val route=checkNotNull(InstalledSequence.route(arrayOf("open Atlas","search Blue Lake","open matching result","open Lantern","select Orbit")))
    check(route.goals.first().resultIndex==1 && route.goals.first().localOnly)
    val normal=World(listOf(button("Collections"),button("Favorites",100)))
    normal.outcome={step->normal.nodes=if(step.label=="Collections")listOf(button("Stone")) else listOf(heading("Stone"))}
    check(normal.run("go to Stone",true) && normal.prompts.size==1)
    val recover=World(listOf(button("Collections"),button("Favorites",100)))
    recover.outcome={step->when(step.label){
        "Favorites"->recover.nodes=listOf(button("Stone"))
        "Stone"->recover.nodes=listOf(heading("Stone"))
    }}
    check(recover.run("go to Stone",true) && recover.taps==listOf("Collections","Favorites","Stone") &&
        recover.recoveries==listOf(false,true)){recover.result+recover.taps+recover.recoveries}
    val unavailable=World(listOf(button("Menu")))
    unavailable.onModel={if(unavailable.prompts.size==1)throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.NETWORK)}
    unavailable.outcome={step->unavailable.nodes=if(step.label=="Menu")listOf(button("Stone")) else listOf(heading("Stone"))}
    check(unavailable.run("go to Stone",true) && unavailable.recoveries==listOf(false,true))
    val hints=Runtime.Hints()
    fun navigation()=World(listOf(button("Menu"),button("Explore",110))).apply{
        memory=hints
        outcome={step->nodes=if(step.label=="Menu")listOf(button("Photos")) else listOf(heading("Photos"))}
    }
    val learn=navigation()
    check(learn.run("go to Photos",true) && learn.prompts.size==1)
    val reuse=navigation().apply{time=5000}
    check(reuse.run("go to Photos",true) && reuse.prompts.isEmpty() && reuse.reviews.first()=="Menu")
    val expired=navigation().apply{time=75000}
    check(expired.run("go to Photos",true) && expired.prompts.size==1)
    val changedWindow=navigation().apply{time=80000;window++}
    check(changedWindow.run("go to Photos",true) && changedWindow.prompts.size==1)
    val meaning=World(listOf(button("Menu")))
    meaning.outcome={step->meaning.nodes=if(step.label=="Menu")listOf(button("Collections")) else listOf(heading("Collections"))}
    check(meaning.run("I want to see my saved exhibits",true) && meaning.taps==listOf("Menu","Collections") &&
        meaning.prompts.size==2 && meaning.reviews==meaning.taps && meaning.result=="Verified · Collections"){meaning.result+meaning.taps}
    val redirected=World(listOf(button("Collections")))
    redirected.onReview={
        redirected.onReview={}
        redirected.nodes=listOf(button("Favorites"))
    }
    redirected.outcome={redirected.nodes=listOf(heading("Favorites"))}
    check(redirected.run("help me find saved exhibits",true) && redirected.taps==listOf("Favorites"))
    check(redirected.prompts.size==2 && "Collections" !in redirected.prompts.last() &&
        "saved exhibits" in redirected.prompts.last() && redirected.disclosures.size==2)
    val offline=World(listOf(button("Menu")))
    check(!offline.run("help me find saved exhibits") && offline.taps.isEmpty())
    check(Runtime.Goal.parse("help me find passwords")==null)
    check(Runtime.Goal.parse("show me where to find Photos and delete them")==null)
    check(Runtime.Goal.parse("mujhe Observing logs par jao")?.labels==listOf("Observing logs"))
    check(Runtime.Goal.parse("मुझे प्रदर्शनी पर जाओ")?.labels==listOf("प्रदर्शनी"))
    val abstain=World(listOf(button("Menu"))).apply{choice=0}
    check(!abstain.run("go to Stone",true) && abstain.prompts.size==1 && abstain.taps.isEmpty())
    println("V9 automatic planner, alternate routes, result continuation, app sequence and stale query checks passed.")
}
private fun milestoneCases(){
    val start=listOf(heading("Landing"),button("Orbits",140))
    for(words in listOf("If I'm on Landing, go to Orbits","agar Landing par hoon toh go to Orbits",
        "अगर Landing पर हूँ तो Orbits पर जाओ")){
        val w=World(start); w.outcome={w.nodes=listOf(heading("Orbits"))}
        check(w.run(words) && w.taps==listOf("Orbits") && w.runtime.completed(w.goal))
        check(w.runtime.verifiedMilestones()==listOf(Runtime.Milestone(0,Runtime.Proof.STABLE_DESTINATION)))
        check(w.phases.last()==AgentBrain.Phase.COMPLETED && AgentBrain.Phase.VERIFYING in w.phases)
    }
    for(screen in listOf(listOf(button("Landing"),button("Orbits",140)),listOf(heading("Other"),button("Orbits",140)))){
        val w=World(screen)
        check(!w.run("If I'm on Landing, go to Orbits") && w.taps.isEmpty() &&
            !w.runtime.completed(w.goal) && w.runtime.verifiedMilestones().isEmpty())
    }
    val swapped=World(start)
    swapped.onReview={swapped.nodes=listOf(heading("Other"),button("Orbits",140))}
    check(!swapped.run("If I'm on Landing, go to Orbits") && swapped.taps.isEmpty())
    check(Runtime.Goal.parse("If I'm on Landing, search Blue Lake")==null)
    for(next in listOf(listOf(button("Peony").copy(tap=false)),listOf(button("Peony").copy(enabled=false)),
        listOf(button("Peony"),button("Peony",120)),listOf(button("Peony"),button("Juniper",12)))){
        val w=World(listOf(button("Larch"))); w.outcome={w.nodes=next}
        check(!w.run("tap Larch then tap Peony") && w.taps==listOf("Larch") && w.runtime.verifiedMilestones().isEmpty())
    }
    val chain=World(listOf(button("Larch"))); chain.outcome={step->
        chain.nodes=if(step.label=="Larch")listOf(button("Peony")) else listOf(heading("Peony"))
    }
    check(chain.run("tap Larch then tap Peony") && chain.runtime.verifiedMilestones().map{it.proof}==
        listOf(Runtime.Proof.NEW_CONTINUATION,Runtime.Proof.STABLE_DESTINATION))
    val routes=listOf(button("Library"),button("Explore",120))
    fun recovery(forged:Boolean):World=World(routes).apply{
        outcome={step->nodes=when(step.label){
            "Library"->listOf(heading("Library"),button("Back",100))
            "Back"->if(forged)listOf(button("Library"),button("Explore",140)) else routes
            "Explore"->listOf(button("Canyon"))
            else->listOf(heading("Canyon"))
        }}
    }
    val w=recovery(false)
    check(w.run("go to Canyon",true) && w.taps==listOf("Library","Back","Explore","Canyon") &&
        w.reviews.contains("Back · return to the previous screen") && AgentBrain.Phase.RECOVERING in w.phases){w.result+w.taps+w.reviews}
    val forged=recovery(true)
    check(!forged.run("go to Canyon",true) && forged.taps==listOf("Library","Back") && !forged.runtime.completed(forged.goal))
    val stopped=World(listOf(button("Larch")))
    stopped.onPhase={if(it==AgentBrain.Phase.EXECUTING)stopped.runtime.cancel()}
    val g=checkNotNull(Runtime.Goal.parse("tap Larch"))
    stopped.runtime=Runtime(g,stopped);stopped.runtime.start()
    check(stopped.taps.isEmpty() && stopped.phases.last()==AgentBrain.Phase.CANCELLED && !stopped.runtime.completed(g))
    // Waiting for OS-exposed loading is not a reasoning turn; repeated start cannot re-arm.
    val busy=World(listOf(P.Node("p","android.widget.ProgressBar","loading",frame,announcesLoading=true)))
    busy.later(8000){busy.nodes=listOf(heading("Larch"))}
    check(busy.run("go to Larch") && busy.taps.isEmpty())
    println("V12 runtime: guarded multilingual goals, typed verified milestones, dead-end return, loading and Stop checks passed.")
}
fun main(){
    milestoneCases()
    continuationCases()
    searchCases()
    for(s in listOf("tap Delete","tap Buy","tap Pay","tap A then call Bob","tap OTP","select if ready","tap Next and send","tap A\nB","go to open https://example.com"))
        check(Runtime.Goal.parse(s)==null){s}
    val route=checkNotNull(InstalledSequence.route(arrayOf("Open Atlas","go to Cobalt","open Lantern","tap Orchid")))
    check(route.launches.toList()==listOf("Open Atlas","open Lantern"))
    fun target(pkg:String,label:String)=DeviceVoiceLaunch.Target(DeviceInstalledApp(pkg,label,"$pkg/.Home"),10,1020)
    val a=target("org.example.atlas","Atlas")
    val b=target("org.example.lantern","Lantern")
    fun sequence()=checkNotNull(InstalledSequence.prepareRoute(listOf(a,b),route))
    val journey=sequence()
    check(journey.claim(0,a)!=null && journey.verified(0,a,33,33))
    val pending=checkNotNull(journey.goal(0))
    val port=World(listOf(heading("Cobalt")))
    val first=Runtime(pending,port)
    check(!journey.settle(0,first))
    first.start()
    check(!journey.settle(0,first))
    val event=port.events.remove()
    port.time=event.first
    event.second()
    check(!journey.settle(1,first) && journey.settle(0,first) && !journey.settle(0,first))
    check(journey.claim(1,b)!=null && journey.verified(1,b,52,52))
    check(!journey.settle(1,first))
    val early=sequence()
    check(early.claim(0,a)!=null && early.verified(0,a,33,33) && early.claim(1,b)==null)
    check(InstalledSequence.route(arrayOf("open Atlas","tap Pay","open Lantern","select Arc"))==null)
    check(InstalledSequence.route(arrayOf("open Atlas","tap Orbit","open Lantern"))==null)
    check(InstalledSequence.prepareRoute(listOf(a,a),route)==null)
    check(InstalledSequence.prepareRoute(listOf(a),route)==null)
    val wrongRole=World(listOf(button("Comets")))
    check(!wrongRole.run("select the Comets tab") && wrongRole.taps.isEmpty())
    val steps=listOf("Cobalt","Birch","Meadow","Orchid","Nightfall")
    val path=World(listOf(button(steps.first())))
    path.outcome={ step->
        val i=steps.indexOf(step.label)
        path.nodes=if(i==steps.lastIndex)listOf(heading(step.label)) else listOf(button(steps[i+1]))
    }
    check(path.run(steps.joinToString(" then "){"tap $it"}) && path.taps==steps && path.reviews==steps)
    path.callback?.invoke()
    check(path.taps==steps)
    val auto=World(listOf(P.Node("r","android.widget.TabWidget","tabs",frame),
        button("North").copy(selected=true),button("Orbits",100)))
    auto.outcome={auto.nodes=auto.nodes.map{it.copy(selected=it.labels==listOf("Orbits"))}}
    check(auto.run("Orbits tab kholo") && auto.reviews.isEmpty() && auto.taps==listOf("Orbits")){auto.result+auto.reviews}
    val list=P.Node("r","androidx.recyclerview.widget.RecyclerView","list",frame,forward=true)
    val scroll=World(listOf(list,button("First"),button("Second",100)))
    scroll.outcome={step->scroll.nodes=if(step.verb=="forward")
        listOf(list.copy(backward=true),button("Second"),button("Orbits",100)) else listOf(heading("Orbits"))}
    check(scroll.run("go to Orbits") && scroll.taps==listOf("forward","Orbits") && scroll.reviews==listOf("Orbits")){scroll.result}
    val ai=World(listOf(button("Menu"),button("Hidden Surname",100)))
    ai.outcome={step->ai.nodes=if(step.label=="Menu")listOf(button("Waterfall")) else listOf(heading("Waterfall"))}
    check(ai.run("use AI to navigate to Waterfall") && ai.reviews==listOf("Menu","Waterfall"))
    check(ai.prompts.size==1 && "Hidden" !in ai.prompts.single() && "io.example" !in ai.prompts.single())
    val unfamiliar=World(listOf(button("Collections"),button("Favorites",100)))
    unfamiliar.outcome={step->unfamiliar.nodes=if(step.label=="Collections")listOf(button("Stone")) else listOf(heading("Stone"))}
    check(unfamiliar.run("use AI to go to Stone"))
    check(unfamiliar.disclosures.single()==listOf("Collections","Favorites") && unfamiliar.taps==listOf("Collections","Stone"))
    val changedLabels=World(listOf(button("Collections")))
    changedLabels.onShare={changedLabels.window++}
    check(!changedLabels.run("use AI to select Stone") && changedLabels.prompts.isEmpty())
    val icon=button("Unknown").copy(labels=emptyList(),id="")
    val visual=World(listOf(icon))
    visual.onLocate={visual.nodes=listOf(heading("Orbit"))}
    check(visual.run("select Orbit") && visual.captures==1 && visual.taps.isEmpty())
    val owned=icon.copy(role="android.widget.ImageButton",id="nav_orbit",appOwnedId=true)
    val match=World(listOf(owned))
    match.outcome={ match.nodes=listOf(heading("Orbit")) }
    check(match.run("go to Orbit") && match.taps==listOf("Orbit") && match.reviews.single().contains("inferred"))
    val before=P.navigationIcon(P.Page("org.example.reader",4,frame,listOf(owned),10),"Orbit")
    val original=P.Page("org.example.reader",4,frame,listOf(owned),15)
    check(P.authorized(before,P.navigationIcon(original,"Orbit"),0,"tap",""))
    check(!P.authorized(before,P.Page("org.example.reader",4,frame,listOf(owned.copy(labels=listOf("Orbit"))),15),0,"tap",""))
    for(n in listOf(owned.copy(id="nav_orbit_pay"),owned.copy(appOwnedId=false),owned.copy(unsafe=true),
        owned.copy(checked=true),owned.copy(description="Send"),owned.copy(row=0),owned.copy(foreignResource=true))){
        check(!World(listOf(n)).run("go to Orbit"))
    }
    val duplicateIcons=World(listOf(owned,owned.copy(path="r/2",id="orbit_tab")))
    check(!duplicateIcons.run("go to Orbit") && duplicateIcons.taps.isEmpty())
    val unsupported=World(listOf(icon))
    check(!unsupported.run("select Orbit") && unsupported.captures==1 && unsupported.taps.isEmpty())
    val wrong=World(listOf(button("Menu"))).apply{choice=7}
    check(!wrong.run("use AI to navigate to Orbits") && wrong.taps.isEmpty())
    val stopped=World(listOf(button("Menu")))
    stopped.onModel={stopped.live=false}
    check(!stopped.run("use AI to select Orbits") && stopped.taps.isEmpty() && stopped.reviews.isEmpty())
    val changed=World(listOf(button("Orbits")))
    changed.onReview={changed.window++}
    check(!changed.run("tap Orbits") && changed.taps.isEmpty())
    val stale=World(listOf(button("Orbits")))
    stale.onReview={stale.nodes=listOf(button("Other"))}
    check(!stale.run("tap Orbits") && stale.taps.isEmpty())
    for(nodes in listOf(listOf(button("Orbits"),button("Orbits",100)),listOf(button("Orbits").copy(unsafe=true)),
        listOf(button("Orbits").copy(checked=false)),listOf(button("Orbits").copy(foreignResource=true)),
        listOf(button("Orbits"),heading("Password")))){
        val denied=World(nodes)
        check(!denied.run("tap Orbits") && denied.taps.isEmpty())
    }
    val unsure=World(listOf(button("Orbit")))
    check(!unsure.run("tap Orbit") && unsure.taps.size==1)
    val existing=World(listOf(heading("Orbit")))
    check(!existing.run("tap Orbit") && existing.taps.isEmpty())
    val noOp=World(listOf(heading("Orbit")))
    check(noOp.run("go to Orbit") && noOp.taps.isEmpty())
    println("V8 runtime passed dynamic five-step navigation, native tabs, verified scroll, model privacy, Stop and stale screens.")
}
