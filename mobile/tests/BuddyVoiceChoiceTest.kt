package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P

private class PublicTabs {
    val pkg="dev.arrow.catalog";val session="local-engine";val window=7
    val scope=VoiceChoiceCohort.Scope(session,pkg,window,3,9,11)
    var selected="Music";var clock=100L
    val policy=DeviceActionPolicy{clock}
    var taps=0
    init{check(policy.startFromNativeUser(session,pkg))}
    fun screen(vararg change:P.Node):DeviceObservation{
        val nodes=listOf("Music","Videos","Albums").mapIndexed{i,tab->
            P.Node("r/$i","Button","public_tab_$i",P.Box(i*95,500,i*95+80,580),
                listOf(tab),tap=true,selected=tab==selected)
        }+change.toList()
        return checkNotNull(DeviceScreenProjection.snapshot(P.Page(pkg,window,P.Box(0,0,300,600),nodes,++clock)))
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
    fun run(binding:VoiceChoiceCohort.Binding,target:String):AgentBrain.Result{
        var last:DeviceObservation?=null
        val device=DeviceBrain(session,pkg,target,{(session to screen()).also{last=it.second}},{request->
            val before=checkNotNull(last);val staged=policy.stage(request,before)
            check(staged.status==DeviceStatus.CONFIRMATION_REQUIRED)
            val ticket=checkNotNull(staged.ticket);val fresh=screen()
            check(policy.approveFromNativeUser(ticket,request,fresh));val lease=checkNotNull(policy.consume(ticket,request,fresh))
            check(policy.isCurrent(lease));taps++
            selected=target
            val sent=clock;val next=screen()
            DeviceActionVerifier.verify(request,before,next,true,sent,clock){false}.also{policy.finish(lease)}
        })
        check(device.requireVoiceNomination(binding))
        return AgentBrain.onDevice(device){clock}.turn(device.goal)
    }
}

fun main() {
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
    println("Buddy voice: fresh local cohort, no private payload, one model nomination, one-use native review/dispatch/proof, changed screen/stop/expiry and unavailable choices passed")
}
