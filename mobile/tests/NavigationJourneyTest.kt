package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P

/** Real planner, projection, review policy, verifier and sequencer. Only accessibility nodes, human and clock are fixtures. */
private class TabPhone(private val initial:String){
    private val pkg="dev.arrow.catalog";private val sid="session";val scope=NavigationJourney.Scope(sid,pkg,2,7)
    var selected=initial;var taps=0;var now=300L;val policy=DeviceActionPolicy {now}
    var fail="";lateinit var last:DeviceObservation
    init { require(policy.startFromNativeUser(sid,pkg)) }
    fun read():Pair<String,DeviceObservation>{
        val nodes=listOf("Music","Albums","Library").mapIndexed { i,tab ->
            P.Node("r/$i","Button","tab$i",P.Box(i*100,500,i*100+90,580),listOf(tab),tap=true,selected=tab==selected)
        }
        last=DeviceScreenProjection.snapshot(P.Page(pkg,2,P.Box(0,0,320,600),nodes,++now))!!
        return sid to last
    }
    fun run(goals:List<String>):NavigationJourney {
        val j=NavigationJourney.start(goals,scope,now)!!
        while(j.status==NavigationJourney.Status.READY){
            val leg=j.issue(scope,now)!!; check(j.issue(scope,now)==null)
            val adapter=DeviceBrain(sid,pkg,leg.label,::read){r->
                val before=last
                val stage=policy.stage(r,before)
                check(stage.status==DeviceStatus.CONFIRMATION_REQUIRED)
                if(fail=="cancel" && j.completed==1) DeviceActionResult(sid,r.actionId,DeviceStatus.CANCELLED)
                else {
                    val ticket=stage.ticket!!;val fresh=read().second
                    check(policy.approveFromNativeUser(ticket,r,fresh));val lease=policy.consume(ticket,r,fresh)!!
                    check(policy.isCurrent(lease))
                    taps++;val started=now
                    if(!(fail=="no-evidence" && j.completed==1))selected=leg.label
                    val after=read().second
                    DeviceActionVerifier.verify(r,before,after,true,started,now){false}.also { policy.finish(lease) }
                }
            }
            val brain=AgentBrain.onDevice(adapter){now}
            val result=brain.turn(adapter.goal)
            brain.lastTool?.let { report ->
                check(report.taskId.isNotBlank() && report.actionId.isNotBlank())
                if(report.status==AgentBrain.Outcome.VERIFIED)check(report.evidence==AgentBrain.Postcondition.TAB_SELECTED &&
                    report.evidence==report.expected && report.next==AgentBrain.Next.OBSERVE)
            }
            if(result!=AgentBrain.Result.COMPLETE){j.stop();break}
            if(!j.verified(leg,leg.label,adapter.verifiedWindow(),if(fail=="switch" && j.completed==0)scope.copy(window=5) else scope,now))break
        }
        return j
    }
}
fun main(){
    val s=NavigationJourney.Scope("session","dev.arrow.catalog",3,2)
    val goals=listOf("Albums","Library")
    check(NavigationJourney.spoken("Open Albums, then Library")==goals)
    check(NavigationJourney.spoken("Albums kholo phir Library kholo")==goals)
    check(NavigationJourney.spoken("एल्बम खोलो फिर लाइब्रेरी खोलो")==goals)
    for(p in listOf("Open Albums then pay","open albums then do not open Library","open Albums then Library then send",
        "Open Search then Albums","Open Albums then Albums","Open Albums\nthen Library","then Library","Open Albums"))check(NavigationJourney.spoken(p)==null)
    check(NavigationJourney.requestedName("Run my Morning Music workflow")=="Morning Music")
    check(NavigationJourney.requestedName("Morning Study workflow chalao")=="Morning Study")
    check(NavigationJourney.requestedName("run My Study")=="My Study")
    for(p in listOf("run my subah sangeet workflow","meri subah संगीत workflow chalao",
            "मेरा सुबह music वर्कफ़्लो चलाओ","run सुबह music")) {
        val spoken=NavigationJourney.requestedName(p)
        check(VerifiedRoute.nameKey(spoken)==VerifiedRoute.nameKey("सुबह संगीत")){p}
    }
    check(NavigationJourney.requestedName("mera shodh workflow chalao")=="My Research")
    check(NavigationJourney.requestedName("mera subah something private workflow chalao")==null)
    check(NavigationJourney.requestedName("run subah sangeet then send")==null)
    check(NavigationJourney.requestedName("run Unknown Code")==null)
    check(NavigationJourney.requestedName("सुबह संगीत वर्कफ़्लो चलाओ")=="सुबह संगीत")
    check(NavigationJourney.requestedName("दैनिक पढ़ाई वर्कफ्लो चलाओ")=="दैनिक पढ़ाई")
    check(VerifiedRoute.nameKey("दैनिक पढ़ाई")==VerifiedRoute.nameKey("Daily Study"))
    check(VerifiedRoute.nameKey("Morning Music")==VerifiedRoute.nameKey("सुबह संगीत"))
    check(VerifiedRoute.nameKey("सुबह Bob")==null && VerifiedRoute.nameKey("Morning संगीत")==null)
    val sample=listOf(VerifiedRoute.Entry("AL",100,"Morning Music"),VerifiedRoute.Entry("VL",110))
    check(VerifiedRoute.rename(sample,"VL","सुबह संगीत")==null)
    check(VerifiedRoute.rename(sample,"AL","सुबह संगीत")?.first()?.name=="सुबह संगीत")
    val hira=VerifiedRoute.Entry("AL",110,"सुबह संगीत");check(VerifiedRoute.read(listOf(hira.record()),150,true)==listOf(hira))
    check(NavigationJourney.requestedName("सुबह संगीत फिर भेजो वर्कफ्लो चलाओ")==null)

    val repaired=VerifiedRoute.repair(sample,"AL","VL")!!
    check(repaired==listOf(VerifiedRoute.Entry("AL",100),VerifiedRoute.Entry("VL",110,"Morning Music")))
    check(VerifiedRoute.repair(sample,"AL","AL")==null && VerifiedRoute.repair(sample,"AL","VLX")==null)
    fun denied(shape:String)=VerifiedRoute.repair(listOf(sample[0],VerifiedRoute.Entry(shape,1)),"AL",shape)==null
    check(denied("AA") && denied("QF") && denied("FVL") && denied("1V"))
    check(VerifiedRoute.repair(repaired,"AL","VL")==null)
    check(VerifiedRoute.repair(sample+VerifiedRoute.Entry("VA",150,"सुबह संगीत"),"AL","VL")==null)
    check(VerifiedRoute.repair(listOf(sample[0],sample[1].copy(name="Daily Study")),"AL","VL")==null)
    fun repairReview()=VerifiedRoute.RepairReview.prepare("version:tabs",sample,"AL","VL",2,10)!!
    val ticket=repairReview();check(ticket.consume("version:tabs",sample,2,11)==repaired)
    check(ticket.consume("version:tabs",sample,2,12)==null)
    for(i in 0..4){
        val old=repairReview();check(old.consume(if(i==0)"other:tabs" else "version:tabs",
            if(i==1)repaired else sample,if(i==2)3 else 2,when(i){3->9;4->30010;else->11})==null)
        check(old.consume("version:tabs",sample,2,12)==null)
    }
    val source=NavigationJourney.Source("Morning Music","AL","enrollment")
    check(NavigationJourney.start(goals,s,5,source)!=null && NavigationJourney.start(goals,s,5,source.copy(shape="AV"))==null)
    check(VerifiedRoute.tabOrder("QF")==null && VerifiedRoute.tabOrder("AL")==goals)
    fun draft()=NavigationJourney.Review(goals,source,s,10,1_100)
    val reviewed=draft();val revised=reviewed.replace(1,"Music",s,10,2_000)
    check(revised==listOf("Albums","Music") && !reviewed.claim(s,10,2_001) && reviewed.goals==goals)
    val replacement=NavigationJourney.Review(revised!!,null,s,11,2_001)
    check(!replacement.live(s,10,2_002) && replacement.claim(s,11,2_003) && !replacement.claim(s,11,2_004))
    for (raw in listOf("no, the second should be Music","change the second tab to Music","nahi doosra music karo","नहीं, दूसरा संगीत करो"))
        check(NavigationJourney.correction(raw)==NavigationJourney.Correction(1,"Music"))
    for (raw in listOf("not the second should be Music","change the second to delete","change first to Music and send","the third video is Music"))
        check(NavigationJourney.correction(raw)==null)
    for(i in 0..5)check(draft().replace(if(i==1)8 else 1,if(i==2)"Albums" else if(i==3)"Search" else "Music",
        if(i==4)s.copy(epoch=3) else s,if(i==0)11 else 10,if(i==5)13_100 else 1_101)==null)
    val f=TabPhone("Music"); val completed=f.run(goals)
    check(completed.status==NavigationJourney.Status.COMPLETE && completed.completed==2 && f.taps==2)
    val done=TabPhone("Albums");check(done.run(goals).completed==2 && done.taps==1)
    for(reason in listOf("cancel","no-evidence","switch")){
        val p=TabPhone("Music");p.fail=reason;val run=p.run(goals)
        check(run.status==NavigationJourney.Status.STOPPED && run.completed==(if(reason=="switch")0 else 1))
        check(p.taps==(if(reason=="no-evidence")2 else 1))
    }
    for(i in 0..6) {
        val j=NavigationJourney.start(goals,s,10)!!;val leg=j.issue(s,10)!!
        if(i==6)j.stop()
        check(!j.verified(if(i==0)NavigationJourney.Leg(0,"Albums") else leg,
            if(i==1)"Library" else leg.label,if(i==2)9 else 3,
            when(i){3->s.copy(epoch=99);4->s.copy(session="replacement");else->s},
            if(i==5)90_010 else 1_100) && j.completed==0 && j.issue(s,1_101)==null)
    }
    println("NavigationJourney: multilingual itinerary, learned-name lookup grammar, verified two-leg execution, no-op, cancellation, scope switch and uncertain dispatch passed")
}
