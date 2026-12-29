package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import org.json.JSONObject

/** Exercise the real projection, review policy and verification. Only the user, UI and model are fixtures. */
private class Scenario : AgentBrain.Model {
    val pkg = "dev.arrow.catalog"
    val session = "test-session"
    var now = 1000L
    val policy = DeviceActionPolicy { now }
    val box = P.Box(0,0,300,600)
    var phase = 0
    var prompts = 0
    var offers = 0
    var dispatches = 0
    var mode = ""
    var scope = session
    var proofReads = 0
    lateinit var current: DeviceObservation

    init { check(policy.startFromNativeUser(session,pkg)) }
    fun scan(): DeviceObservation {
        val label = if (phase == 0) "Menu" else if(mode=="locale") "वीडियो" else "Videos"
        val node = P.Node("r/0","Button","menu",if(mode=="separate-menu")P.Box(0,0,130,70) else box,listOf(label),tap=true,selected=phase==2)
        val other = node.copy(path="r/1",id="other",labels=listOf("Personal inbox"),selected=false)
        val nodes=mutableListOf(node,other)
        if(phase==0 && mode in setOf("ambiguous-menu","separate-menu"))nodes+=P.Node("r/2","Button","browse",
            if(mode=="separate-menu")P.Box(0,80,130,150) else box,listOf("Browse"),tap=true)
        val page = P.Page(pkg,3,box,nodes,++now)
        current = checkNotNull(DeviceScreenProjection.snapshot(page))
        return current
    }

    override fun choose(prompt: String): String {
        prompts++
        check(pkg !in prompt && "Personal inbox" !in prompt && current.id !in prompt && session !in prompt)
        val options = JSONObject(prompt.substringAfter("Data:\n")).getJSONArray("choices")
        check(options.length()==1 && options.getJSONObject(0).getString("label")==if(phase==0)"Menu" else "Videos")
        if(phase==0)check(options.getJSONObject(0).getJSONArray("possibleObservedEffects").let{
            (0 until it.length()).map(it::getString).toSet()==
                (if(dispatches==0)setOf("CONTROL_REVEALED","ROUTE_REVEALED") else setOf("CONTROL_REVEALED"))})
        if (mode=="switch") scope = "replacement"
        if (mode=="change" && phase==0) phase=1
        if (mode=="unknown") return """{"choice":7}"""
        now+=6100 // slow provider must use a fresh observation before review
        return """{"choice":1}"""
    }
    override fun cancel() {}
    fun review(request: DeviceActionRequest): DeviceActionResult {
        offers++
        if (mode=="user-finished" && phase==0){
            phase=2
            return DeviceActionResult(session,request.actionId,DeviceStatus.STALE_OBSERVATION)
        }
        if (mode=="missing" && offers==1 || mode=="always-missing")
            return DeviceActionResult(session,request.actionId,DeviceStatus.TARGET_NOT_FOUND)
        if (mode=="unchanged-stale" && offers==1)
            return DeviceActionResult(session,request.actionId,DeviceStatus.STALE_OBSERVATION)
        if (mode=="always-stale")
            return DeviceActionResult(session,request.actionId,DeviceStatus.STALE_OBSERVATION)
        if (mode=="native-stale" && phase==0) {
            phase=1
            return DeviceActionResult(session,request.actionId,DeviceStatus.STALE_OBSERVATION)
        }
        if (mode=="ambiguous-dispatch") {
            dispatches++
            return DeviceActionResult(session,request.actionId,DeviceStatus.STALE_OBSERVATION,executed=true)
        }
        val before = current
        val stage = policy.stage(request,before)
        check(stage.status == DeviceStatus.CONFIRMATION_REQUIRED)
        if(mode=="cancel") return DeviceActionResult(session,request.actionId,DeviceStatus.CANCELLED)
        val ticket = checkNotNull(stage.ticket)
        val fresh = scan()
        check(policy.approveFromNativeUser(ticket,request,fresh))
        val lease = checkNotNull(policy.consume(ticket,request,fresh))
        check(policy.isCurrent(lease))
        dispatches++
        val started=now
        if (mode!="noop") phase++
        val after=scan()
        val result=DeviceActionVerifier.verify(request,before,after,true,started,now){false}
        policy.finish(lease)
        check(policy.consume(ticket,request,fresh)==null)
        return if(mode=="forged")result.copy(actionId="different") else if(mode=="boolean-only")result.copy(evidence=emptyList()) else result
    }
    fun run(local:Boolean=false): AgentBrain.Result {
        val adapter=DeviceBrain(session,pkg,"Videos",{
            val page = if(phase==2 && ++proofReads==2 && mode=="repeated-final") current else scan()
            scope to if (phase==2 && proofReads==2 && mode=="unstable-final")
                page.copy(fingerprint="changed-after-observation") else page
        },::review)
        return (if(local)AgentBrain.onDevice(adapter){now} else AgentBrain(adapter,this,{now})).turn(adapter.goal).also { result ->
            check(adapter.verifiedWindow()==if(result==AgentBrain.Result.COMPLETE)3 else -1)
        }
    }
}

/** An already-open editor can coexist with its toolbar icon; two editor nodes are ambiguous. */
private class SearchNative(val alias: String, val duplicate: Boolean = false): AgentBrain.Model {
    private val pkg = "dev.arrow.catalog"
    private val frame = P.Box(0,0,400,800)
    private val buttonBox = P.Box(10,10,100,70)
    private val editBox = P.Box(50,120,300,180)
    var opened = false
    var decisions = 0
    var taps = 0
    var clock = 100L
    lateinit var last: DeviceObservation
    fun observe(): DeviceObservation {
        val icon = P.Node("r/0","Button","search_button",buttonBox,listOf(alias),tap=true)
        val nodes = mutableListOf(icon)
        if(duplicate) nodes.add(icon.copy(path="r/1", id="search", labels=listOf("Search")))
        if(opened) nodes.add(P.Node("r/2","EditText","search",editBox,listOf("Search"),edit=true))
        last = checkNotNull(DeviceScreenProjection.snapshot(P.Page(pkg,2,frame,nodes,++clock,
            P.WindowContext(keyboard=if(opened)P.Box(0,500,400,800) else null))))
        return last
    }
    override fun choose(prompt: String): String {
        val choices = JSONObject(prompt.substringAfter("Data:\n")).getJSONArray("choices")
        check(choices.length()==1 && choices.getJSONObject(0).getString("label")=="Search")
        decisions++
        return """{"choice":1}"""
    }
    override fun cancel() {}
    fun run(): AgentBrain.Result {
        val adapter = DeviceBrain("scope",pkg,"Search",{ "scope" to observe() }) { req ->
            taps++
            check(req.expected==DeviceExpected(keyboardVisible=true))
            val before=last; val started=clock; opened=true
            DeviceActionVerifier.verify(req,before,observe(),true,started,clock){ false }
        }
        return AgentBrain(adapter,this,{clock}).turn(adapter.goal)
    }
}

/** Unknown app layout. Only the screen and model are fixtures; policy and proof run in production code. */
private class ListScenario(private val mode:String):AgentBrain.Model {
    val pkg="dev.arrow.catalog"
    val session="list-session"
    var now=500L
    val policy=DeviceActionPolicy { now }
    val frame=P.Box(0,0,360,800)
    var prompts=0
    var reviews=0
    var reads=0
    var moved=false
    var selected=false
    lateinit var current:DeviceObservation
    init { check(policy.startFromNativeUser(session,pkg)) }

    private fun scan():DeviceObservation {
        val list=P.Node("r/0","android.widget.ScrollView","list",frame,listOf("Private schedule"),
            forward=true,backward=true)
        val shift=if(!moved)0 else if(mode in setOf("wrong-way","backward"))40 else -40
        val nodes=mutableListOf(list)
        if(mode=="loading" && reads++==0 || mode=="stuck")
            nodes+=P.Node("r/9","android.widget.ProgressBar","progress",frame,listOf("Loading"))

        if(mode=="hindi-state-stuck" || mode=="unrelated-spinner" || mode=="hindi-state" && reads++==0){
            // Real reader supplies a boolean derived from stateDescription; raw state is withheld.
            nodes+=P.Node("r/9","android.widget.ProgressBar","progress",frame,emptyList(),
                announcesLoading=P.loadingAnnouncement(if(mode=="unrelated-spinner")"Battery 75%" else "कृपया प्रतीक्षा करें…"))
        }
        for((i,label) in listOf("Overview","Details","Hidden name").withIndex()){
            val y=120+i*110+shift
            nodes+=P.Node("r/0/$i","TextView","title",P.Box(10,y,320,y+80),
                listOf(if(mode=="missing-anchor" && i==1)"Personal item" else label))
        }
        if(mode=="two-lists")nodes+=list.copy(path="r/1")
        if(moved && mode!="still-hidden" || mode=="duplicate"){
            val tab=P.Node("r/0/3","Button","photos",P.Box(10,540,320,620),listOf("फोटो"),tap=true,selected=selected)
            nodes+=tab
            if(mode=="duplicate")nodes+=tab.copy(path="r/0/4",labels=listOf("Photos"))
        }
        current=checkNotNull(DeviceScreenProjection.snapshot(P.Page(pkg,7,frame,nodes,++now)))
        if(nodes.any { it.announcesLoading })check(current.elements.single{it.role=="progress"}.description=="Loading")
        if(mode=="unrelated-spinner")check(current.elements.single{it.role=="progress"}.description=="")
        return current
    }
    override fun choose(prompt:String):String {
        prompts++
        check("Private schedule" !in prompt && "Hidden name" !in prompt && "Overview" !in prompt)
        val options=JSONObject(prompt.substringAfter("Data:\n")).getJSONArray("choices")
        if(moved){
            check(options.length()==1 && options.getJSONObject(0).getString("label")=="Photos")
            return """{"choice":1}"""
        }
        check(options.length()==2 && options.getJSONObject(0).getString("tool")=="FORWARD" &&
            options.getJSONObject(1).getString("tool")=="BACKWARD")
        if(mode=="backward") return """{"choice":2}"""
        if(mode=="stale")moved=true
        return """{"choice":1}"""
    }
    override fun cancel(){}
    fun run():AgentBrain.Result {
        val adapter=DeviceBrain(session,pkg,"Photos",{session to scan()}){ request->
            reviews++
            val before=current
            val ticket=checkNotNull(policy.stage(request,before).ticket)
            val fresh=scan()
            check(policy.approveFromNativeUser(ticket,request,fresh))
            val lease=checkNotNull(policy.consume(ticket,request,fresh))
            val started=now
            if(moved){
                check(request.type==DeviceActionType.TAP && request.expected?.selectedElement=="फोटो")
                selected=true
            }else{
                check(request.type==if(mode=="backward")DeviceActionType.SCROLL_BACKWARD else DeviceActionType.SCROLL_FORWARD)
                moved=true
            }
            val after=scan()
            policy.finish(lease)
            DeviceActionVerifier.verify(request,before,after,true,started,now){false}
        }
        return AgentBrain(adapter,this,{now}).turn(adapter.goal)
    }
}

/** The real planner, projection, one-use native policy, result poll and goal verifier.
 * Only the visible app, Android input effects and explicit human approvals are fixtures. */
private fun nestedPublicRoute() {
    val pkg="org.example.navigation"
    val owner="fixture-assist"
    for(mode in listOf("valid","missing-first","stale-middle","changing","double","role","already","moved","window","cycle","no-proof","no-second","late-stop")){
        var tick=1_100L;var state=0;var inputs=0;var afterReceipt=false;var cancelled=false
        val outer=P.Box(0,0,400,600)
        val policy=DeviceActionPolicy{tick}
        check(policy.startFromNativeUser(owner,pkg))
        lateinit var observed:DeviceObservation
        fun sample():DeviceObservation {
            val button=P.Node("r/0","Button",when(state){0->"menu";1->"more_options";else->"videos"},
                P.Box(20,90,310,155),listOf(when(state){0->"Menu";1->"More options";else->if(mode=="cycle")"Menu" else "Videos"}),
                tap=true,selected=state==3)
            val node=when{
                state==1 && mode=="role" -> button.copy(role="TextView",tap=false)
                state==1 && mode=="moved" && afterReceipt -> button.copy(box=P.Box(25,200,320,260))
                else -> button
            }
            val nodes=mutableListOf(node)
            if(state==1 && mode=="double")nodes+=button.copy(path="r/1",id="browse",box=P.Box(25,180,300,251),labels=listOf("Browse"))
            if(state==1 && mode=="already")nodes+=button.copy(path="r/1",id="menu",box=P.Box(25,180,300,251),labels=listOf("Menu"))
            tick+=12
            observed=checkNotNull(DeviceScreenProjection.snapshot(P.Page(pkg,if(mode=="window" && state==1 && afterReceipt)5 else 4,outer,nodes,tick)))
            return observed
        }
        val decisions=mutableSetOf<String>()
        val frames=mutableSetOf<String>()
        val adapter=DeviceBrain(owner,pkg,"Videos",{ owner to sample() }){q->
            check(decisions.add(q.actionId) && frames.add(checkNotNull(q.observationId)))
            if(mode=="missing-first" && decisions.size==1)
                return@DeviceBrain DeviceActionResult(owner,q.actionId,DeviceStatus.TARGET_NOT_FOUND)
            if(mode=="stale-middle" && decisions.size==2)
                return@DeviceBrain DeviceActionResult(owner,q.actionId,DeviceStatus.STALE_OBSERVATION)
            val old=observed;val stage=policy.stage(q,old)
            val t=checkNotNull(stage.ticket);val fresh=sample()
            check(policy.approveFromNativeUser(t,q,fresh))
            val lease=checkNotNull(policy.consume(t,q,fresh));check(policy.isCurrent(lease));inputs++;state++
            val poll=DeviceActionVerifier.Poll(q,old,true,tick,{cancelled})
            val first=sample(); val r1=poll.sample(first,tick)
            if(state==1 && mode=="late-stop")cancelled=true
            if(state==1 && mode=="changing")state++ // distinct samples cannot jointly prove a branch
            tick+=300;val next=sample()
            var result=r1 ?: poll.sample(next,tick)
            if(result==null){tick+=6000;result=checkNotNull(poll.sample(null,tick))}
            afterReceipt=state==1
            policy.finish(lease);check(policy.consume(t,q,fresh)==null)
            if(state==1 && mode=="no-proof")result.copy(navigationBranchFrame=null)
            else if(state==1 && mode=="no-second")result.copy(evidence=result.evidence-"confirmed_on_second_sample")
            else result
        }
        val brain=AgentBrain.onDevice(adapter){tick}
        val result=brain.turn(adapter.goal)
        if(mode in setOf("valid","missing-first","stale-middle")){
            check(decisions.size==if(mode=="valid")3 else 4){"$mode $result $decisions"}
            check(result==AgentBrain.Result.COMPLETE && inputs==3 && adapter.verifiedWindow()==4){"$mode $result $inputs"}
            check(brain.progress()?.actionsVerified==3 && brain.progress()?.providerCalls==0)
        }else {
            check(result!=AgentBrain.Result.COMPLETE && adapter.verifiedWindow()<0){"$mode $result $inputs"}
            check(inputs==if(mode=="cycle")2 else 1){"$mode repeated or lost input: $inputs / $result"}
        }
    }
    println("V5 adaptive nested public routes: actual one-use reviews and two-sample route proof; no premature completion, blind retry, stale-window or alternate input across 13 controlled layouts.")
}

fun main() {
    nestedPublicRoute()
    val menus=Scenario().apply{mode="separate-menu"}
    fun route(hint:Pair<DeviceBrain.RouteChoice,String>?=null):Pair<AgentBrain.Result,DeviceBrain.RouteChoice?> {
        val engine=DeviceBrain(menus.session,menus.pkg,"Videos",{ menus.session to menus.scan() },menus::review)
        if(hint!=null)check(engine.prefer(hint.first,hint.second))
        val actual=AgentBrain.onDevice(engine){menus.now}.turn(engine.goal)
        return actual to engine.alternatives
    }
    val (clarify,choice)=route()
    check(clarify==AgentBrain.Result.CLARIFY && choice!!.alternatives==listOf("Browse","Menu") && menus.offers==0)
    val approved=choice!! to "Menu"
    menus.mode=""
    check(route(approved).first==AgentBrain.Result.BLOCKED && menus.offers==0)
    menus.mode="ambiguous-menu"
    check(route().second==null && menus.offers==0) // overlapping menus cannot be offered
    menus.mode="separate-menu"
    check(route(approved).first==AgentBrain.Result.COMPLETE && menus.offers==2 && menus.dispatches==2)
    val menuMemory=DeviceBrain.MenuMemory()
    fun replay(manual:Boolean,elapsed:Long=1L):AgentBrain.Result {
        val scene=Scenario().apply{mode="separate-menu"}
        val adapter=DeviceBrain(scene.session,scene.pkg,"Videos",{scene.session to scene.scan()},scene::review)
        if(manual)check(adapter.prefer(approved.first,approved.second))
        else adapter.recallOnce { menuMemory.take(it,1000L+elapsed) }
        val result=AgentBrain.onDevice(adapter){scene.now}.turn(adapter.goal)
        if(manual && result==AgentBrain.Result.COMPLETE)menuMemory.remember(adapter,1000L)
        check(scene.offers==if(result==AgentBrain.Result.COMPLETE)2 else 0)
        return result
    }
    check(replay(true)==AgentBrain.Result.COMPLETE)
    check(replay(false)==AgentBrain.Result.COMPLETE)
    check(replay(false)==AgentBrain.Result.CLARIFY)
    check(replay(true)==AgentBrain.Result.COMPLETE)
    check(replay(false,60_000L)==AgentBrain.Result.CLARIFY)
    for(other in listOf(choice.copy(owner="new"),choice.copy(window=99),choice.copy(pkg="other"),
        choice.copy(fingerprint="changed"),choice.copy(goal="Albums"))){
        check(replay(true)==AgentBrain.Result.COMPLETE)
        check(menuMemory.take(other,1010)==null)
        check(replay(false)==AgentBrain.Result.CLARIFY)
    }
    val noEvidence=Scenario().apply { mode="boolean-only" }
    check(noEvidence.run(local=true)==AgentBrain.Result.UNVERIFIED && noEvidence.dispatches==1)

    val replacementGrant=Any()
    fun review()=DeviceBrain.ReplacementReview("Videos","Albums","test.catalog","session-1",replacementGrant,42,13,1000L)
    for ((phrase,target) in mapOf("Please replace the current goal with Albums" to "Albums",
        "current goal badalkar library kholo" to "Library","इस लक्ष्य को बदलकर फोटो खोलो" to "Photos"))
        check(DeviceBrain.replacement(phrase)==target)
    for (phrase in listOf("actually just open Videos","replace this goal with pay","replace this goal with Music then open Albums",
        "replace this goal with a password","replace this goal with Photos\n"))
        check(DeviceBrain.replacement(phrase)==null)
    val ok=review()
    check(ok.claim("test.catalog","session-1",replacementGrant,42,13,12_999) && !ok.claim("test.catalog","session-1",replacementGrant,42,13,12_999))
    check(!review().claim("test.catalog","session-1",replacementGrant,42,13,13_000))
    check(!review().claim("test.catalog","session-2",replacementGrant,42,13,1000))
    check(!review().claim("test.catalog","session-1",Any(),42,13,1000))
    check(!review().claim("different.app","session-1",replacementGrant,42,13,1000))
    check(!review().claim("test.catalog","session-1",replacementGrant,12,13,1000))
    check(!review().claim("test.catalog","session-1",replacementGrant,42,14,1000))
    val attempted=review()
    check(!attempted.claim("wrong.app","session-1",replacementGrant,42,13,1000) &&
        !attempted.claim("test.catalog","session-1",replacementGrant,42,13,1000))

    check(DeviceBrain.spoken("Photos kholo")=="Photos" && DeviceBrain.spoken("संगीत खोलो")=="Music")
    for(mode in listOf("normal","loading","stuck","hindi-state","hindi-state-stuck","unrelated-spinner","backward","stale","two-lists","duplicate","missing-anchor","wrong-way","still-hidden")){
        val list=ListScenario(mode)
        val result=list.run()
        when(mode){
            "stuck","hindi-state-stuck" -> check(result==AgentBrain.Result.BLOCKED && list.reviews==0 && list.prompts==0)
            "normal","loading","hindi-state","unrelated-spinner","backward" -> check(result==AgentBrain.Result.COMPLETE && list.reviews==2 && list.selected)
            "stale" -> check(result==AgentBrain.Result.COMPLETE && list.reviews==1 && list.selected)
            "wrong-way" -> check(result==AgentBrain.Result.UNVERIFIED && list.reviews==1)
            "still-hidden" -> check(result==AgentBrain.Result.CLARIFY && list.reviews==1)
            else -> check(result==AgentBrain.Result.CLARIFY && list.reviews==0 && list.prompts==0)
        }
    }

    for((phrase,target) in listOf("Could you switch to the Photos tab?" to "Photos",
        "I prefer the Downloads tab over Music" to "Downloads",
        "Show me Photos instead of the Gallery" to "Photos",
        "I would like Explore rather than History" to "Explore",
        "mujhe library dikhao" to "Library", "कृपया संगीत पर जाओ।" to "Music",
        "Open Library, no, I mean Videos" to "Videos","Library nahi balki Photos kholo" to "Photos",
        "लाइब्रेरी नहीं बल्कि वीडियो खोलो" to "Videos")){
        check(DeviceBrain.spoken(phrase)==target){"Expected natural destination for $phrase"}
    }
    for(bad in listOf("I prefer Music over संगीत","Open Gallery instead of Videos",
        "Show me Library instead of sending money","I want Videos over Music then open Search",
        "Don't open Library","Search if Photos is open","open Settings, actually Videos",
        "open Library, actually buy music","Open Photos then open Videos","Open Videos, actually Music, actually Photos",
        "Open Music\u202E","show me Send", "go to the Library tab and buy")) check(DeviceBrain.spoken(bad)==null)
    val memory=DeviceBrain.Destinations()
    val grant=Any()
    memory.verified("a",grant,"Library",10,7)
    memory.verified("a",grant,"Videos",20,7)
    memory.verified("a",grant,"Videos",30,7)
    check(memory.resolve("open the previous tab","a",grant,40,7)=="Library")
    check(memory.resolve("वही टैब खोलो","a",grant,41,7)=="Videos")
    check(memory.resolve("open it again and send","a",grant,42,7)==null)
    check(memory.resolve("open it again","a",Any(),43,7)==null)
    check(memory.resolve("open it again","a",grant,44,7)==null)
    memory.verified("a",grant,"Videos",50,7)
    check(memory.resolve("same tab","b",grant,55,7)==null)
    memory.verified("a",grant,"Videos",60,7)
    check(memory.resolve("same tab","a",grant,90060,7)==null)
    memory.verified("a",grant,"private text",100000,7)
    check(memory.resolve("same tab","a",grant,100001,7)==null)

    memory.verified("a",grant,"Photos",100002,4)
    check(memory.resolve("same tab","a",grant,100003,4)=="Photos")
    check(memory.resolve("same tab","a",grant,100004,9)==null)
    check(memory.resolve("same tab","a",grant,100005,4)==null) // switching back cannot restore old context
    memory.verified("a",grant,"Photos",100006,4)
    check(memory.resolve("same tab","a",grant,100007,-1)==null) // unknown foreground invalidates

    memory.verified("a",grant,"Videos",110000,4)
    memory.verified("a",grant,"Photos",120000,4)
    memory.verified("a",grant,"Photos",185000,4)
    check(memory.resolve("pichle tab par jao","a",grant,199999,4)=="Videos")
    check(memory.resolve("pichle tab par jao","a",grant,200000,4)==null) // latest cannot refresh earlier evidence
    check(memory.resolve("उसी टैब पर जाओ।","a",grant,200000,4)=="Photos")
    val offline=Scenario()
    check(offline.run(local=true)==AgentBrain.Result.COMPLETE && offline.offers==2 && offline.dispatches==2 && offline.prompts==0)
    val competing=Scenario().apply{mode="ambiguous-menu"}
    check(competing.run(local=true)==AgentBrain.Result.CLARIFY && competing.offers==0 && competing.dispatches==0)
    val already=Scenario().apply{phase=2}
    check(already.run(local=true)==AgentBrain.Result.COMPLETE && already.dispatches==0 && already.proofReads==2)
    val uncertainLocal=Scenario().apply{mode="ambiguous-dispatch"}
    check(uncertainLocal.run(local=true)==AgentBrain.Result.UNVERIFIED && uncertainLocal.dispatches==1 && uncertainLocal.prompts==0)
    val unavailable=Scenario().apply{mode="noop"}
    check(unavailable.run(local=true)!=AgentBrain.Result.COMPLETE && unavailable.dispatches==1)
    val revoke=Scenario().apply{mode="cancel"}
    check(revoke.run(local=true)==AgentBrain.Result.CANCELLED && revoke.offers==1 && revoke.dispatches==0)
    val owner=Any();val provider=Any()
    memory.verified("local",owner,"Albums",10000,5)
    check(memory.followUp("same tab","local",listOf(provider,owner),10020,5)==("Albums" to owner))
    check(memory.followUp("same tab","local",listOf(provider),10021,5)==null)
    check(memory.followUp("same tab","local",listOf(owner),10022,5)==null)
    val normal=Scenario()
    check(normal.run()==AgentBrain.Result.COMPLETE)
    check(normal.prompts==1 && normal.offers==2 && normal.dispatches==2)
    val changed=Scenario().apply { mode="change" }
    check(changed.run()==AgentBrain.Result.COMPLETE && changed.prompts==1 && changed.dispatches==1)
    for (mode in listOf("cancel","switch","unknown","noop","forged")) {
        val test=Scenario().also { it.mode=mode }
        check(test.run()!=AgentBrain.Result.COMPLETE)
        check(test.dispatches == if(mode in setOf("noop","forged"))1 else 0)
    }
    check(DeviceBrain.spoken("Open Library")=="Library" && DeviceBrain.spoken("Videos kholo")=="Videos")
    check(DeviceBrain.spoken("open videos then share")==null && DeviceBrain.spoken("open settings")==null)
    for (goal in listOf("सर्च खोलो","खोज टैब खोलो","Open Search field"))
        check(DeviceBrain.spoken(goal)=="Search")
    check(DeviceBrain.spoken("ओपन मेसेज भेजो")==null && DeviceBrain.spoken("open search and share")==null)
    val present=Scenario().apply{ phase=2 }
    check(present.run()==AgentBrain.Result.COMPLETE && present.prompts==0 && present.offers==0)
    for (mode in listOf("repeated-final","unstable-final")) {
        val unstable=Scenario().also { it.mode=mode }
        check(unstable.run()==AgentBrain.Result.UNVERIFIED && unstable.dispatches==2)
    }
    val hindi=Scenario().apply {mode="locale"}
    check(hindi.run()==AgentBrain.Result.COMPLETE && hindi.prompts==1 && hindi.offers==2 && hindi.dispatches==2)
    val finishedElsewhere=Scenario().apply {mode="user-finished"}
    check(finishedElsewhere.run()==AgentBrain.Result.COMPLETE && finishedElsewhere.dispatches==0 &&
        finishedElsewhere.offers==1 && finishedElsewhere.proofReads==2)
    val transient=Scenario().apply {mode="unchanged-stale"}
    check(transient.run()==AgentBrain.Result.COMPLETE && transient.offers==3 && transient.dispatches==2)
    val missing=Scenario().apply { mode="missing" }
    check(missing.run(local=true)==AgentBrain.Result.COMPLETE && missing.offers==3 && missing.dispatches==2)
    val gone=Scenario().apply { mode="always-missing" }
    check(gone.run(local=true)==AgentBrain.Result.LIMIT && gone.offers==2 && gone.dispatches==0)
    val permanentlyStale=Scenario().apply {mode="always-stale"}
    check(permanentlyStale.run()==AgentBrain.Result.LIMIT && permanentlyStale.offers==2 && permanentlyStale.dispatches==0)
    val deniedBeforeDispatch=Scenario().apply {mode="native-stale"}
    check(deniedBeforeDispatch.run()==AgentBrain.Result.COMPLETE)
    check(deniedBeforeDispatch.prompts==1 && deniedBeforeDispatch.offers==2 && deniedBeforeDispatch.dispatches==1)
    val uncertain=Scenario().apply {mode="ambiguous-dispatch"}
    check(uncertain.run()==AgentBrain.Result.UNVERIFIED && uncertain.dispatches==1 && uncertain.prompts==1)
    for (name in listOf("Search button","Search bar","खोजें","सर्च")) {
        val search=SearchNative(name)
        check(search.run()==AgentBrain.Result.COMPLETE) { "Alias not proven: $name" }
        check(search.taps==1 && search.decisions==0)
        check(search.run()==AgentBrain.Result.COMPLETE && search.taps==1 && search.decisions==0)
    }
    val duplicate=SearchNative("Search button",duplicate=true)
    check(duplicate.run()==AgentBrain.Result.CLARIFY && duplicate.taps==0 && duplicate.decisions==0)
    println("Brain and Device Engine passed two native reviews, stale replan, session switch, cancellation and proof mismatch.")
}
