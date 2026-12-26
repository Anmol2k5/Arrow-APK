package dev.arrow.apk

import dev.arrow.apk.AgentBrain as B

// Exercise the production worker, not a simulator of its decision logic. Fixtures supply only
// a clock, changing UI affordances, consented model choices and the Android policy receipts.
private class Harness(val cfg:B.Budget):B.Device,B.Model {
    var t=10L;var idx=0;var seen=0
    var uncertain=false;var stale=false;var repeatScreen=false;var mode=B.Tool.TAP
    var cancelOn="";var expireOn="";var useNativeReview=false;val requestIds=linkedSetOf<String>()
    val statuses=mutableListOf<B.Phase>();var modelCalls=0;var chosen=0
    val brain=B(this,this){t}
    override fun contract(goal:String)=B.Contract(B.GoalKind.GENERAL_REVIEW,cfg)
    override fun observe(session:String,goal:String):B.Frame{
        statuses+=checkNotNull(brain.progress()).phase
        if(cancelOn=="observe")brain.cancel()
        if(expireOn=="observe")t+=cfg.runtimeMs+1
        seen++
        return B.Frame("frame${seen}","Selected app",if(repeatScreen)"same" else "rev${seen}",listOf(B.Option("control${seen}",mode,"Open Library")),
            destinationObserved=idx>=chosen && idx>0,exactGoalKey=if(mode==B.Tool.TAP)"control${seen}" else null)
    }
    override fun choose(prompt:String):String {
        statuses+=checkNotNull(brain.progress()).phase
        modelCalls++
        if(cancelOn=="choose")brain.cancel()
        return """{"choice":1}"""
    }
    override fun execute(request:B.Request):B.Receipt {
        statuses+=checkNotNull(brain.progress()).phase
        check(requestIds.add(request.action))
        if(useNativeReview){
            check(!brain.nativeDispatched(request.action) && !brain.nativeApproved("wrong"))
            check(brain.nativeApproved(request.action) && !brain.nativeApproved(request.action))
            check(brain.progress()?.phase==B.Phase.EXECUTING)
            check(brain.nativeDispatched(request.action) && !brain.nativeDispatched(request.action))
            check(brain.progress()?.phase==B.Phase.VERIFYING)
        }
        if(cancelOn=="execute")brain.cancel()
        if(expireOn=="execute")t+=cfg.runtimeMs+1
        if(stale)return B.Receipt(request,B.Outcome.STALE_OBSERVATION)
        idx++
        if(uncertain)return B.Receipt(request,B.Outcome.EXECUTED_UNVERIFIED)
        return B.Receipt(request,B.Outcome.VERIFIED,B.Postcondition.TAB_SELECTED,B.Postcondition.TAB_SELECTED)
    }
    override fun goalMet(goal:String,latest:B.Receipt,observation:String):Boolean{
        if(cancelOn=="verify")brain.cancel()
        return latest.request.action in requestIds && idx==chosen && observation=="frame${seen}"
    }
    override fun cancel(session:String){}
    override fun cancel(){}
}
private fun conditional(){
    check(DeviceBrain.VisibleAlternative.conditionalRequest("If Albums is selected, open Music, otherwise Library"))
    check(DeviceBrain.VisibleAlternative.conditionalRequest("Open Inbox if visible, otherwise Music"))
    check(!DeviceBrain.VisibleAlternative.conditionalRequest("Search for what if") &&
        !DeviceBrain.VisibleAlternative.conditionalRequest("Open Albums"))
    val rule=checkNotNull(DeviceBrain.VisibleAlternative.parse("Open Albums if visible, otherwise open Music"))
    check(rule==DeviceBrain.VisibleAlternative.parse("एल्बम दिखे तो खोलो वरना संगीत खोलो"))
    for(untrusted in listOf("Open Library if available, otherwise Music","Open Inbox if visible, otherwise Music",
        "Open Albums if visible, otherwise Music then Send","Open Search if visible otherwise Albums",
        "Open Albums if visible otherwise Albums","Don't open Albums if visible otherwise Music"))
        check(DeviceBrain.VisibleAlternative.parse(untrusted)==null)
    val box=DeviceBounds(0,0,200,400);val app="dev.arrow.catalog"
    var now=0L;var show=false;var selected=false;var calls=0
    fun scan():DeviceObservation{
        val id="f"+(++now);val a=DeviceElement("$id:a",app,7,"button",DeviceBounds(1,1,150,35),
            label="Music",resourceId="app/tab1",clickable=true,selected=selected,actions=setOf("TAP"))
        val b=a.copy(id="$id:b",label="Albums",resourceId="app/tab2",bounds=DeviceBounds(1,45,150,80))
        return DeviceObservation(id,app,7,box,now,"layout-$show-$selected",if(show)listOf(a,b) else listOf(a))
    }
    val snap=scan();val bound=checkNotNull(rule.bind("session",app,snap));check(bound.destination=="Music")
    show=true
    val both=scan();check(rule.bind("session",app,both)?.destination=="Albums")
    val a=both.elements[0];val b=both.elements[1]
    val selectedRule=checkNotNull(DeviceBrain.VisibleAlternative.parse("If Albums is selected, open Music, otherwise open Library"))
    check(selectedRule==DeviceBrain.VisibleAlternative.parse("agar albums selected hai to music kholo warna library kholo"))
    val lib=a.copy(id="f:c",label="Library",bounds=DeviceBounds(1,90,150,130))
    fun panel(vararg es:DeviceElement)=both.copy(elements=es.toList())
    check(selectedRule.bind("session",app,panel(a,b.copy(selected=true),lib))?.destination=="Music")
    check(selectedRule.bind("session",app,panel(a.copy(selected=true),b,lib))?.destination=="Library")
    for(invalid in listOf(panel(a,b,lib),panel(a.copy(selected=true),b.copy(selected=true),lib),
        panel(a.copy(label="Irrelevant",selected=true),b,lib),panel(a.copy(selected=true),lib),
        panel(a,b.copy(source="vision",selected=true),lib),panel(a,b.copy(selected=true,enabled=false),lib)))
        check(selectedRule.bind("session",app,invalid)==null)
    for(p in listOf(both.copy(keyboardVisible=true),both.copy(protected=true),both.copy(multiWindow=true),
        both.copy(elements=listOf(a,b.copy(id=a.id))),both.copy(elements=listOf(a,b.copy(enabled=false))),both.copy(elements=listOf(a,b,b.copy(id="other"))),
        both.copy(elements=listOf(a,b.copy(bounds=a.bounds))),both.copy(elements=listOf(a,b.copy(sensitive=true))),
        both.copy(elements=listOf(a,b.copy(role="progress"))),both.copy(elements=listOf(a,b.copy(packageName="other")))))
        check(rule.bind("session",app,p)==null)
    val adapter=DeviceBrain("session",app,bound.destination,{ "session" to scan() },{ error("Conditional changed; no action allowed") })
    check(adapter.requireVisible(bound));check(B.onDevice(adapter){now}.turn(adapter.goal)==B.Result.BLOCKED)
    show=false
    val success=DeviceBrain("session",app,bound.destination,{ "session" to scan() },{ req ->
        calls++;selected=true
        DeviceActionResult("session",req.actionId,DeviceStatus.VERIFIED,true,true,req.observationId,"verified-receipt",
            listOf("selection_changed"))
    })
    check(success.requireVisible(bound))
    check(B.onDevice(success){now}.turn(success.goal)==B.Result.COMPLETE && calls==1)
}
fun main(){
    conditional()
    val gate=NativeGoalGate(10,100,2);val first=Any();val second=Any()
    check(!gate.reserve(first,9) && gate.reserve(first,10) && !gate.reserve(second,11))
    check(!gate.settle(first,11,true)&& !gate.confirm(Any(),11)&&gate.confirm(first,11)&&!gate.confirm(first,12))
    check(!gate.settle(second,12,true)&&gate.settle(first,12,true)&&!gate.settle(first,14,true))
    check(gate.reserve(second,17)&&!gate.available(18)&&gate.settle(second,19,false)&&!gate.reserve(Any(),20))
    val end=NativeGoalGate(10,100,1);check(end.reserve(first,10));end.close();check(!end.confirm(first,11)&&!end.settle(first,11,false))
    val expires=NativeGoalGate(10,100,1);check(expires.reserve(first,109)&& !expires.settle(first,110,false))
    val b=B.Budget(12,14,3,3,2,3,2,17_000)
    val long=Harness(b).apply { chosen=12;useNativeReview=true }
    check(long.brain.turn("Find a public destination")==B.Result.COMPLETE)
    val result=checkNotNull(long.brain.progress())
    check(result.phase==B.Phase.COMPLETED && result.actionAttempts==12 && result.actionsVerified==12 && result.stepCount==13)
    check(result.nativeApprovals==12 && result.nativeDispatches==12 && result.firstProposalMs!=null && result.promptBytes==0)
    check(result.providerCalls==0 && result.remainingActions==0 && long.modelCalls==0)
    check(long.statuses.count { it==B.Phase.WAITING_FOR_USER }==12)
    check(long.brain.lastTool?.taskId==result.taskId)
    val other=long.brain.turn("Open another destination")
    check(other!=B.Result.COMPLETE && long.brain.progress()?.taskId!=result.taskId)
    val completedBeforeStop=Harness(b).apply {chosen=1}
    check(completedBeforeStop.brain.turn("Select public tab")==B.Result.COMPLETE)
    val terminal=completedBeforeStop.brain.progress()
    completedBeforeStop.brain.cancel()
    check(completedBeforeStop.brain.progress()==terminal && completedBeforeStop.brain.turn("Other tab")==B.Result.CANCELLED)
    val busy=Harness(b).apply {chosen=4;repeatScreen=true}
    check(busy.brain.turn("Go to Library")==B.Result.LIMIT && busy.idx==1)
    val stale=Harness(b).apply {chosen=8;stale=true}
    check(stale.brain.turn("Review public destination")==B.Result.LIMIT && stale.idx==0 && stale.brain.progress()?.failureCount==3)
    val expired=Harness(b).apply {chosen=1;expireOn="observe"}
    check(expired.brain.turn("Open tab")==B.Result.LIMIT && expired.idx==0)
    val lateReceipt=Harness(b).apply {chosen=1;expireOn="execute"}
    check(lateReceipt.brain.turn("Open tab")==B.Result.UNVERIFIED && lateReceipt.idx==1 && lateReceipt.seen==1)
    val uncertain=Harness(b).apply {chosen=8;uncertain=true}
    check(uncertain.brain.turn("Review public destination")==B.Result.UNVERIFIED && uncertain.idx==1 && uncertain.brain.progress()?.actionsVerified==0)
    for(stage in listOf("observe","choose","execute","verify")){
        val rig=Harness(b).apply {chosen=1;cancelOn=stage;if(stage=="choose")mode=B.Tool.SEARCH}
        check(rig.brain.turn("Open tab")==B.Result.CANCELLED)
        val end=checkNotNull(rig.brain.progress())
        check(end.phase==B.Phase.CANCELLED && rig.idx==(if(stage in setOf("execute","verify"))1 else 0))
        rig.t+=100;rig.brain.cancel();check(rig.brain.progress()==end)
        check(rig.brain.turn("Try later")==B.Result.CANCELLED)
    }
    val limited=Harness(b.copy(providerCalls=1)).apply {chosen=4;mode=B.Tool.SEARCH}
    check(limited.brain.turn("Find public tab")==B.Result.LIMIT && limited.modelCalls==1 && limited.idx==1)
    check(limited.brain.progress()?.let{it.promptBytes>0 && it.nativeDispatches==0 && it.nativeApprovals==0}==true)
    val scroll=Harness(b.copy(scrolls=1)).apply {chosen=3;mode=B.Tool.FORWARD}
    check(scroll.brain.turn("Find tab below")==B.Result.LIMIT && scroll.idx==1)
    val short=Harness(B.Contract.NOMINATE.budget).apply {chosen=3}
    check(short.brain.turn("Open Library")==B.Result.LIMIT && short.idx==1)
    println("AgentBrain V3: live budget telemetry, 12 verified steps, repeats, deadlines/Stop gates, provider and scroll bounds, no private trace passed")
}
