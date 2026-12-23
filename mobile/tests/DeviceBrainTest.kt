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
        val adapter=DeviceBrain(session,pkg,"Videos",{scope to scan()},::review)
        return AgentBrain(adapter,this,{now}).turn(adapter.goal)
    }
}

fun main() {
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
    println("Brain and Device Engine passed two native reviews, stale replan, session switch, cancellation and proof mismatch.")
}
