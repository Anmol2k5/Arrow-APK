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
    var repeatReply=false
    var delayReview=false
    var onShare:()->Unit={}
    var onLocate:()->Unit={}
    val disclosures=mutableListOf<List<String>>()
    var captures=0
    var rejectFirst=false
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
    override fun review(label:String,accept:()->Unit){reviews+=label;onReview();callback=accept;if(delayReview)later(30,accept) else accept()}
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
    override fun plan(work:()->Int,reply:(Int)->Unit){
        val answer=work()
        reply(answer)
        if(repeatReply)reply(0) // asynchronous duplicate cannot retract a proposed review
    }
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
        return !(rejectFirst && taps.size==1)
    }
    var ring=false
    val highlights=mutableListOf<String>()
    var onHighlight:(String)->Unit={}
    override fun spotlight(page:P.Page,index:Int,cue:Runtime.Cue):Boolean{
        ring=true
        val name=page.targets[index].label
        highlights+=name
        later(400){onHighlight(name)}
        return true
    }
    override fun hideSpotlight(){ring=false}
    override fun clear(){hideSpotlight();events.clear()}
    override fun finish(message:String){check(result=="");result=message}
    fun run(words:String,connected:Boolean=false):Boolean {
        val goal=checkNotNull(Runtime.Goal.parse(words)){words}
        return runGoal(goal,connected)
    }
    fun runGoal(goal:Runtime.Goal,connected:Boolean=false):Boolean {
        this.goal=goal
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
    val source=Runtime.SearchScope("io.example.unknown",33,7,10)
    val recall=Runtime.SearchFollowUp()
    fun record(){check(recall.verified(source,"Blue Lake",100))}
    for(phrase in listOf("open it","now open that result","ab isko kholo","इसे खोलो")){
        record()
        check(Runtime.SearchFollowUp.requested(phrase))
        val goal=checkNotNull(recall.take(phrase,source,101)?.result)
        check(goal.localOnly && !goal.startsWithSearch && goal.expectedResult=="Blue Lake")
        check(recall.take(phrase,source,102)==null)
        val linked=World(results)
        linked.outcome={linked.nodes=listOf(title)}
        check(linked.runGoal(goal,true) && linked.taps==listOf("Blue Lake") && linked.prompts.isEmpty())
        val swapped=World(listOf(field.copy(value="Other"),list,item.copy(labels=listOf("Other"),visibleText="Other")))
        check(!swapped.runGoal(goal,true) && swapped.taps.isEmpty())
    }
    for(phrase in listOf("search the same in Atlas","search it on Atlas","Atlas mein bhi wahi search karo","Atlas में वही सर्च करो")){
        record()
        val transfer=checkNotNull(recall.take(phrase,source,130)?.transfer){phrase}
        check(transfer.launch=="open Atlas" && transfer.words=="Blue Lake" && !transfer.draft)
    }
    for(scope in listOf(null,Runtime.SearchScope("io.example.other",33,7,10),Runtime.SearchScope(source.pkg,34,7,10),
        Runtime.SearchScope(source.pkg,33,8,10),Runtime.SearchScope(source.pkg,33,7,11))){
        record()
        check(recall.take("open it",scope,120)==null && recall.take("open it",source,121)==null)
    }
    for(t in listOf(99L,60100L)){record();check(recall.take("open it",source,t)==null)}
    record();recall.clear();check(recall.take("open it",source,110)==null)
    for(text in listOf("open it then tap Pay","search it in Atlas then open Notes","open the first result")){
        record();check(recall.take(text,source,120)==null)
    }
    println("Local verified search context, single-use result matching, app transfer and stale scope checks passed.")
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
    // An app reveals a nested collection without any heading or selected state.
    val nested=World(listOf(button("Menu"),button("Personal Notes",300)))
    nested.outcome={step->nested.nodes=when(step.label){
        "Menu"->nested.nodes+button("Collections",100)
        "Collections"->listOf(button("Favorites"))
        "Favorites"->listOf(button("Stone"))
        else->listOf(heading("Stone"))
    }}
    check(nested.run("go to Stone",true)){nested.result+nested.taps+nested.prompts}
    check(nested.taps==listOf("Menu","Collections","Favorites","Stone") && nested.reviews==nested.taps)
    check(nested.disclosures==listOf(listOf("Collections"),listOf("Favorites")))
    check(nested.prompts.none{"Personal Notes" in it} && "Collections" !in nested.prompts.last())
    fun offline()=World(listOf(button("Explore"),button("Menu",100))).apply{
        rejectFirst=true
        outcome={step->when(step.label){
            "Explore"->nodes=listOf(button("Stone"))
            "Stone"->nodes=listOf(heading("Stone"))
        }}
    }
    val local=offline()
    check(local.run("go to Stone") && local.taps==listOf("Menu","Explore","Stone") &&
        local.reviews==local.taps && local.prompts.isEmpty()){local.result+local.taps}
    val cancelled=offline()
    cancelled.later(1500){cancelled.live=false}
    check(!cancelled.run("go to Stone") && cancelled.taps==listOf("Menu"))
    val shifted=offline()
    shifted.later(3000){shifted.nodes=listOf(button("Explore"))}
    check(!shifted.run("go to Stone") && shifted.taps==listOf("Menu"))
    val unsure=World(listOf(button("Menu"),button("Open menu",100)))
    check(!unsure.run("go to Stone") && unsure.taps.isEmpty())
    val refused=World(listOf(button("Collections"),button("Favorites",100)))
    refused.rejectFirst=true
    refused.outcome={step->if(step.label=="Favorites")refused.nodes=listOf(button("Stone"))
        else if(step.label=="Stone")refused.nodes=listOf(heading("Stone"))}
    check(refused.run("go to Stone",true) && refused.taps==recover.taps && refused.recoveries==listOf(false,true))
    val late=World(listOf(button("Menu"),button("Explore",100)))
    late.rejectFirst=true
    late.outcome={late.later(500){late.nodes=listOf(button("Stone"))}}
    check(!late.run("go to Stone",true) && late.taps==listOf("Menu") && late.prompts.size==1)
    val delayed=World(listOf(button("Menu"),button("Explore",100)))
    delayed.rejectFirst=true
    delayed.outcome={delayed.later(3000){delayed.nodes=listOf(button("Stone"))}}
    check(!delayed.run("go to Stone",true) && delayed.taps==listOf("Menu") && delayed.prompts.size==1)
    val ambiguous=World(listOf(button("Menu")))
    ambiguous.outcome={ambiguous.nodes=listOf(button("Collections"),button("Collections",120))}
    check(!ambiguous.run("go to Stone",true) && ambiguous.taps==listOf("Menu") && ambiguous.disclosures.isEmpty())
    val stoppedPanel=World(listOf(button("Menu")))
    stoppedPanel.outcome={stoppedPanel.nodes=listOf(button("Collections"))}
    stoppedPanel.onShare={stoppedPanel.live=false}
    check(!stoppedPanel.run("go to Stone",true) && stoppedPanel.taps==listOf("Menu") && stoppedPanel.prompts.size==1)
    println("Nested unfamiliar panels, rejected actions, late changes, duplicate labels and Stop passed.")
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
private fun guideCases(){
    val guide=World(listOf(button("Collections")))
    guide.onHighlight={name->
        guide.nodes=if(name=="Collections")listOf(heading(name),button("Photos",120)) else listOf(heading(name))
    }
    check(guide.run("show me Collections then Photos") && guide.taps.isEmpty() && guide.edits==0 &&
        guide.highlights==listOf("Collections","Photos") && guide.reviews.isEmpty() && !guide.ring){guide.result}
    val idle=World(listOf(button("Photos")))
    check(!idle.run("Show me Photos") && idle.taps.isEmpty() && !idle.ring)
    val wrong=World(listOf(button("Photos")))
    wrong.onHighlight={wrong.nodes=listOf(heading("Different"))}
    check(!wrong.run("Guide me to Photos") && !wrong.ring && wrong.taps.isEmpty())
    val stopped=World(listOf(button("Photos")))
    stopped.onHighlight={stopped.live=false}
    check(!stopped.run("mujhe dikhao Photos") && !stopped.ring && stopped.taps.isEmpty())
    check(Runtime.Goal.parse("मुझे दिखाओ Photos")!!.cue(false)==Runtime.Cue.TAP_HI)
    check(Runtime.Goal.parse("mujhe dikhao Photos")!!.cue(true)==Runtime.Cue.SCROLL_MIX)
    for(text in listOf("show me Delete","show me Photos then tap Pay","do it for me send money","show me Photos then type Lake in search box"))
        check(Runtime.Goal.parse(text)==null){text}
    val photo=button("Photos").copy(id="nav_photos",appOwnedId=true)
    val direct=World(listOf(photo))
    direct.outcome={direct.nodes=listOf(heading("Photos"))}
    check(direct.run("do it for me, open Photos") && direct.taps==listOf("Photos") && direct.reviews.isEmpty())
    val ambiguous=World(listOf(photo.copy(id="other")))
    ambiguous.outcome={ambiguous.nodes=listOf(heading("Photos"))}
    check(ambiguous.run("mere liye karo Photos") && ambiguous.reviews==listOf("Photos"))
    val normal=World(listOf(photo))
    normal.outcome={normal.nodes=listOf(heading("Photos"))}
    check(normal.run("go to Photos") && normal.reviews==listOf("Photos"))
    println("Buddy Show Me, manual progress, Stop, localized cues and scoped Do It checks passed.")
}
private fun unknownDestinations(){
    fun group()=World(listOf(button("Marbles"),button("Quartz",100),button("Granite",200)))
    val request="switch to the Quartz tab"
    val ok=group()
    ok.outcome={ok.nodes=ok.nodes.map{it.copy(selected=it.labels.single()=="Quartz")}}
    check(ok.run(request) && ok.reviews.size==1 && ok.taps==listOf("Quartz"))
    val wrong=group()
    wrong.outcome={wrong.nodes=wrong.nodes.map{it.copy(selected=it.labels.single()=="Granite")}}
    check(!wrong.run(request) && wrong.taps.size==1)
    val replaced=group()
    replaced.outcome={replaced.nodes=listOf(button("Quartz").copy(selected=true),button("Other",100))}
    check(!replaced.run(request))
    val rebound=group()
    rebound.outcome={rebound.nodes=rebound.nodes.map{it.copy(id="newgroup",selected=it.labels.single()=="Quartz")}}
    check(!rebound.run(request))
    for(other in listOf(button("Quartz"),button("Delete"),button("Other").copy(id="different"),
        button("Other").copy(unsafe=true),button("Other").copy(checked=true))){
        val blocked=World(listOf(other,button("Quartz",100)))
        check(!blocked.run(request) && blocked.taps.isEmpty())
    }
    val missing=checkNotNull(Runtime.Goal.afterLauncherMiss("Quartz kholo"))
    val indirect=World(listOf(button("Menu")))
    check(!indirect.runGoal(missing,true) && indirect.taps.isEmpty() && indirect.prompts.isEmpty())
    for(unsafe in listOf("open Delete","open passwords","open Quartz then open Notes","open Settings","open Quartz app"))
        check(Runtime.Goal.afterLauncherMiss(unsafe)==null)
    val stale=group()
    stale.onReview={stale.window++}
    check(!stale.run(request) && stale.taps.isEmpty())
    println("Reviewed button groups, swapped peers, stale windows and launcher-miss boundaries passed")
}
private fun replanningCases(){
    // Provider replies refer to the old index even when a new control takes its place.
    for(answer in listOf(0,1,-1)){
        val changed=World(listOf(button("Menu")))
        changed.onModel={
            if(changed.prompts.size==1){
                changed.nodes=listOf(button("Collections"))
                if(answer<0)throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.NETWORK)
                changed.choice=answer
            }else changed.choice=1
        }
        changed.outcome={step->changed.nodes=if(step.label=="Collections")listOf(button("Stone")) else listOf(heading("Stone"))}
        check(changed.run("go to Stone",true)){changed.result+changed.prompts}
        check(changed.reviews==listOf("Collections","Stone") && changed.taps==changed.reviews)
        check(changed.disclosures==listOf(listOf("Collections")) && changed.recoveries==listOf(false,true))
        check("Menu" !in changed.prompts.last())
    }
    val switched=World(listOf(button("Menu")))
    switched.onModel={switched.window++}
    check(!switched.run("go to Stone",true) && switched.reviews.isEmpty() && switched.taps.isEmpty())
    val moving=World(listOf(button("Menu")))
    moving.onModel={moving.nodes=listOf(button(if(moving.prompts.size%2==1)"Explore" else "Menu"))}
    check(!moving.run("go to Stone",true) && moving.prompts.size==3 && moving.reviews.isEmpty())
    fun panels()=World(listOf(button("Menu"))).apply{
        outcome={step->nodes=when(step.label){
            "Menu"->nodes+button("Collections",100)
            "Collections"->listOf(button("Favorites"))
            "Favorites"->listOf(button("Stone"))
            else->listOf(heading("Stone"))
        }}
    }
    val local=panels()
    check(local.run("go to Stone")){local.result+local.taps}
    check(local.taps==listOf("Menu","Collections","Favorites","Stone"))
    check(local.reviews==listOf("Menu","Collections · possible route to Stone","Favorites · possible route to Stone","Stone"))
    check(local.prompts.isEmpty() && local.disclosures.isEmpty())
    val cancelled=panels()
    cancelled.onReview={if(cancelled.reviews.size==2)cancelled.live=false}
    check(!cancelled.run("go to Stone") && cancelled.taps==listOf("Menu"))
    val deep=panels()
    val nextPanel=deep.outcome
    deep.outcome={if(it.label=="Favorites")deep.nodes=listOf(button("Planets")) else nextPanel(it)}
    check(!deep.run("go to Stone") && deep.taps==listOf("Menu","Collections","Favorites"))
    for(newPanel in listOf(listOf(button("Collections"),button("Delete",100)),
        listOf(button("Collections"),button("Favorites",100)),listOf(button("Account")),
        listOf(button("Collections").copy(row=1)),listOf(button("Collections").copy(checked=false)))){
        val ambiguous=panels()
        ambiguous.outcome={ambiguous.nodes=newPanel}
        check(!ambiguous.run("go to Stone") && ambiguous.taps==listOf("Menu")){ambiguous.taps}
    }
    println("Fresh planner replies, bounded offline detours, ambiguous panels and cancellation passed")
}

private fun livePlanningCases(){
    val aisle=button("Scorebooks").copy(id="nav_scorebooks",appOwnedId=true)
    val route=World(listOf(aisle,button("About",110)))
    route.outcome={step->route.nodes=if(step.label=="Scorebooks")listOf(button("Archived scorebooks")) else listOf(heading("Archived scorebooks"))}
    check(route.run("go to Archived scorebooks") && route.taps==listOf("Scorebooks","Archived scorebooks") &&
        route.reviews==route.taps && route.prompts.isEmpty() && route.disclosures.isEmpty()){route.result}
    for(weak in listOf(aisle.copy(appOwnedId=false),aisle.copy(id="body"),aisle.copy(unsafe=true),
        aisle.copy(id="nav_scorebooks_settings"),aisle.copy(foreignResource=true))){
        val denied=World(listOf(weak))
        check(!denied.run("go to Archived scorebooks") && denied.taps.isEmpty() && denied.reviews.isEmpty())
    }
    val ambiguous=World(listOf(aisle,button("Archived",120).copy(id="archived_tab",appOwnedId=true)))
    check(!ambiguous.run("go to Archived scorebooks") && ambiguous.taps.isEmpty() && ambiguous.result.contains("Several routes"))
    val substring=World(listOf(aisle))
    check(!substring.run("go to Scorebookshelf archive") && substring.taps.isEmpty())
    // Neither a tappable heading nor a result/card subsection proves a destination
    // already open. They also cannot serve as post-dispatch navigation proof.
    val container=P.Node("r/collection","androidx.recyclerview.widget.RecyclerView","results",
        frame,collection=P.CollectionAxis.VERTICAL)
    val card=heading("Grove").copy(path="r/collection/0",row=0)
    val clickable=heading("Grove").copy(tap=true)
    val clickContainer=container.copy(role="android.widget.Button",tap=true,collection=P.CollectionAxis.NONE)
    for(impostor in listOf(listOf(clickable),listOf(container,card),listOf(card.copy(row=null),container),
        listOf(clickContainer,card.copy(row=null)))){
        val noOp=World(impostor)
        check(!noOp.run("go to Grove") && noOp.taps.isEmpty() && !noOp.runtime.completed(noOp.goal))
        val falseProof=World(listOf(button("Grove")))
        falseProof.outcome={falseProof.nodes=impostor}
        check(!falseProof.run("tap Grove") && falseProof.taps.size==1 && falseProof.runtime.verifiedMilestones().isEmpty())
    }
    val progress=button("Loading").copy(role="android.widget.ProgressBar",tap=false,announcesLoading=true)
    // A changed snapshot supersedes every provider response, even an abstention or
    // transient failure. Re-observation can finish without a second provider call.
    for(answer in listOf(0,1,-1)){
        val w=World(listOf(button("Menu"))).apply{choice=answer}
        w.onModel={
            w.nodes=listOf(button("Glacier"))
            if(answer==-1)throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.NETWORK)
        }
        w.outcome={w.nodes=listOf(heading("Glacier"))}
        check(w.run("go to Glacier",true) && w.prompts.size==1 &&
            w.reviews==listOf("Glacier") && w.taps==listOf("Glacier")){w.result+w.reviews}
    }
    for(issue in listOf(AgentBrain.ProviderIssue.BUDGET,AgentBrain.ProviderIssue.SIGN_IN,AgentBrain.ProviderIssue.RATE_LIMIT)){
        val denied=World(listOf(button("Menu")))
        denied.onModel={throw AgentBrain.ProviderException(issue)}
        check(!denied.run("go to Basin",true) && denied.result==issue.explanation && denied.prompts.size==1 && denied.taps.isEmpty())
    }
    check(Runtime.Goal.parse("If I'm on Landing, show me Photos")==null)
    val queued=World(listOf(button("Menu"))).apply{repeatReply=true;delayReview=true}
    queued.outcome={s->queued.nodes=if(s.label=="Menu")listOf(button("Glacier")) else listOf(heading("Glacier"))}
    check(queued.run("go to Glacier",true) && queued.taps==listOf("Menu","Glacier") && queued.reviews==queued.taps)
    val loading=World(listOf(progress))
    loading.later(8600){loading.nodes=listOf(button("Grove"))}
    loading.outcome={loading.nodes=listOf(progress);loading.later(5200){loading.nodes=listOf(heading("Grove"))}}
    check(loading.run("go to Grove") && loading.taps==listOf("Grove") && loading.prompts.isEmpty())
    val stuck=World(listOf(progress))
    check(!stuck.run("go to Grove") && stuck.time in 12_000L..12_500L && stuck.taps.isEmpty() && stuck.result.contains("loading"))
    val stop=World(listOf(progress))
    stop.later(700){stop.live=false}
    check(!stop.run("go to Grove") && stop.taps.isEmpty() && stop.reviews.isEmpty())
    val wrongApp=World(listOf(button("Menu")))
    wrongApp.onModel={wrongApp.window++}
    check(!wrongApp.run("go to Grove",true) && wrongApp.reviews.isEmpty() && wrongApp.taps.isEmpty())
    println("Live runtime: stale proposals/abstentions/failures, duplicate response, scoped loading budgets, post-action evidence and Stop passed.")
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
    livePlanningCases()
    replanningCases()
    unknownDestinations()
    guideCases()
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
    check("local auto-scroll" in journey.preview())
    check(!journey.consumeNavigation(0,pending,false))
    check(!journey.consumeNavigation(1,pending,true))
    check(!journey.consumeNavigation(0,checkNotNull(Runtime.Goal.parse("go to Cobalt")),true))
    check(journey.consumeNavigation(0,pending,true) && !journey.consumeNavigation(0,pending,true))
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
    check(!journey.consumeNavigation(1,checkNotNull(journey.goal(1)),true))
    for(words in listOf("search Blue Lake","tap Orchid","use AI to go to Orbit","help me find exhibits","select Orbit")){
        val chain=checkNotNull(InstalledSequence.route(arrayOf("Open Atlas",words))){words}
        val single=checkNotNull(InstalledSequence.prepareRoute(listOf(a),chain))
        val goal=checkNotNull(single.goal(0))
        check(!single.consumeNavigation(0,goal,true))
        check(single.claim(0,a)!=null && single.verified(0,a,42,42))
        check(single.consumeNavigation(0,goal,true)==(words=="select Orbit")){words}
    }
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
    val glyph=icon.copy(id="ic_home",appOwnedId=true)
    val guidePage=P.Page("io.example.unknown",33,frame,listOf(glyph),100)
    check(AgentBuddyScreen.iconGuide(guidePage,"Home")==glyph.box)
    check(AgentBuddyScreen.iconGuide(guidePage,"Library")==null)
    check(AgentBuddyScreen.iconGuide(P.Page(guidePage.pkg,33,frame,listOf(glyph.copy(appOwnedId=false)),100),"Home")==null)
    val manual=World(listOf(glyph,button("Menu",100)))
    manual.onLocate={manual.nodes=if(manual.captures==1)listOf(heading("Home"),icon.copy(path="r/1",box=P.Box(0,110,80,190))) else listOf(heading("Orbit"))}
    check(manual.run("go to Home then go to Orbit") && manual.captures==2 && manual.taps.isEmpty()){manual.result}
    val fallback=World(listOf(icon,button("Menu",100))).apply{choice=0}
    fallback.onLocate={fallback.nodes=listOf(heading("Orbit"))}
    check(fallback.run("go to Orbit",true) && fallback.captures==1 && fallback.taps.isEmpty())
    val slow=World(listOf(button("Orbit")))
    slow.outcome={slow.later(2720){slow.nodes=listOf(heading("Orbit"))}}
    check(slow.run("go to Orbit") && slow.taps==listOf("Orbit"))
    println("Icon guides, planner abstention, multi-step manual checks and late proof passed.")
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
