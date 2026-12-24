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
        val label = if (phase == 0) "Menu" else "Videos"
        val node = P.Node("r/0","Button","menu",box,listOf(label),tap=true,selected=phase==2)
        val other = node.copy(path="r/1",id="other",labels=listOf("Personal inbox"),selected=false)
        val page = P.Page(pkg,3,box,listOf(node,other),++now)
        current = checkNotNull(DeviceScreenProjection.snapshot(page))
        return current
    }

    override fun choose(prompt: String): String {
        prompts++
        check(pkg !in prompt && "Personal inbox" !in prompt && current.id !in prompt && session !in prompt)
        val options = JSONObject(prompt.substringAfter("Data:\n")).getJSONArray("choices")
        check(options.length()==1 && options.getJSONObject(0).getString("label")==if(phase==0)"Menu" else "Videos")
        if (mode=="switch") scope = "replacement"
        if (mode=="change" && phase==0) phase=1
        if (mode=="unknown") return """{"choice":7}"""
        now+=6100 // slow provider must use a fresh observation before review
        return """{"choice":1}"""
    }
    override fun cancel() {}
    fun review(request: DeviceActionRequest): DeviceActionResult {
        offers++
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
        return if(mode=="forged")result.copy(actionId="different") else result
    }
    fun run(): AgentBrain.Result {
        val adapter=DeviceBrain(session,pkg,"Videos",{
            val page = if(phase==2 && ++proofReads==2 && mode=="repeated-final") current else scan()
            scope to if (phase==2 && proofReads==2 && mode=="unstable-final")
                page.copy(fingerprint="changed-after-observation") else page
        },::review)
        return AgentBrain(adapter,this,{now}).turn(adapter.goal)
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

fun main() {
    val memory=DeviceBrain.Destinations()
    val grant=Any()
    memory.verified("a",grant,"Library",10)
    memory.verified("a",grant,"Videos",20)
    memory.verified("a",grant,"Videos",30)
    check(memory.resolve("open the previous tab","a",grant,40)=="Library")
    check(memory.resolve("वही टैब खोलो","a",grant,41)=="Videos")
    check(memory.resolve("open it again and send","a",grant,42)==null)
    check(memory.resolve("open it again","a",Any(),43)==null)
    check(memory.resolve("open it again","a",grant,44)==null)
    memory.verified("a",grant,"Videos",50)
    check(memory.resolve("same tab","b",grant,55)==null)
    memory.verified("a",grant,"Videos",60)
    check(memory.resolve("same tab","a",grant,90060)==null)
    memory.verified("a",grant,"private text",100000)
    check(memory.resolve("same tab","a",grant,100001)==null)

    val normal=Scenario()
    check(normal.run()==AgentBrain.Result.COMPLETE)
    check(normal.prompts==2 && normal.offers==2 && normal.dispatches==2)
    val changed=Scenario().apply { mode="change" }
    check(changed.run()==AgentBrain.Result.COMPLETE && changed.prompts==2 && changed.dispatches==1)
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
    val deniedBeforeDispatch=Scenario().apply {mode="native-stale"}
    check(deniedBeforeDispatch.run()==AgentBrain.Result.COMPLETE)
    check(deniedBeforeDispatch.prompts==2 && deniedBeforeDispatch.offers==2 && deniedBeforeDispatch.dispatches==1)
    val uncertain=Scenario().apply {mode="ambiguous-dispatch"}
    check(uncertain.run()==AgentBrain.Result.UNVERIFIED && uncertain.dispatches==1 && uncertain.prompts==1)
    for (name in listOf("Search button","Search bar","खोजें","सर्च")) {
        val search=SearchNative(name)
        check(search.run()==AgentBrain.Result.COMPLETE) { "Alias not proven: $name" }
        check(search.taps==1 && search.decisions==1)
        check(search.run()==AgentBrain.Result.COMPLETE && search.taps==1 && search.decisions==1)
    }
    val duplicate=SearchNative("Search button",duplicate=true)
    check(duplicate.run()==AgentBrain.Result.CLARIFY && duplicate.taps==0 && duplicate.decisions==0)
    println("Brain and Device Engine passed two native reviews, stale replan, session switch, cancellation and proof mismatch.")
}
