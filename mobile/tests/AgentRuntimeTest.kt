package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentRuntime as Runtime
import dev.arrow.apk.AgentRuntime.SearchState as S

private val frame=P.Box(0,0,900,1200)
private fun button(label:String,y:Int=0)=P.Node("r/$y","android.widget.Button","item",P.Box(0,y,400,y+80),listOf(label),tap=true)
private fun heading(label:String)=button(label).copy(tap=false,heading=true,role="android.widget.TextView")
private class World(var nodes:List<P.Node>):Runtime.Port,AgentBrain.AdaptiveModel {
    var time=10L
    var window=33
    var live=true
    var result=""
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
    fun run(words:String):Boolean {
        val goal=checkNotNull(Runtime.Goal.parse(words)){words}
        Runtime(goal,this,if(goal.ai)this else null).start()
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
fun main(){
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
