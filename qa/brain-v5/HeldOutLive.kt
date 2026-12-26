package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import kotlin.random.Random

/**
 * Differential, seeded phone navigation trials. Only the fixture owns physical object keys,
 * hit effects and resulting selection. No OS input, acoustic transcription or provider call.
 * Each defect/perturbation is injected at a particular lifecycle boundary, not as a model answer.
 */
private enum class Boundary { NONE, DECLINE, CHANGE_LAYOUT, STOP_AFTER_APPROVAL, REVOKE_BEFORE_SEND,
    NO_EFFECT, WRONG_EFFECT, CHANGE_WINDOW_AFTER_ACTION, STOP_AFTER_ACTION, STOP_BEFORE_NEXT_TURN,
    LOSE_SESSION_BEFORE_NEXT_TURN, PRIVATE_CONTROL }
private class LiveTrial(seed:Int,private val fault:Boundary, private val prompt:String, ordinal:Int) {
    private val rng=Random(seed)
    private val titles=listOf("Books","Overview","Details","Albums","Videos","Photos","Music").shuffled(rng).take(4)
    private val records=titles.indices.shuffled(rng).map { 217+it*33 } // oracle keys unrelated to index, label, id
    private val traversal=titles.indices.shuffled(rng)
    private val scope=VoiceChoiceCohort.Scope("session-$seed","org.arrowqa.live.f"+seed.toString(16),16+rng.nextInt(99),2,3,7)
    private val horizontal=rng.nextBoolean()
    private val wanted=records[ordinal]
    private var selected=records.first{it!=wanted}
    private var clock=581L;private var moved=false;private var remoteWindow=false
    private val policy=DeviceActionPolicy{clock}
    private var sent=0;private var wrong=0;private var reviews=0;private var pending:DeviceObservation?=null
    // All controls use the SAME semantic resource id; shuffled tree order is not the visual ordinal.
    private fun page():P.Page {
        val frame=P.Box(0,0,800,800)
        val nodes=mutableListOf(P.Node("r","android.widget.TabWidget","",frame))
        for(i in traversal){
            val x=10+i*180+(if(moved)5 else 0)
            val box=if(horizontal)P.Box(x,14,x+150,75) else P.Box(10,x,170,x+60)
            nodes.add(P.Node("r/$i","android.widget.Button","public_tab",box,listOf(titles[i]),
                selected=selected==records[i],tap=true,unsafe=fault==Boundary.PRIVATE_CONTROL&&i==ordinalIndex()))
        }
        return P.Page(scope.pkg,scope.window+(if(remoteWindow)1 else 0),frame,nodes,++clock,
            P.WindowContext(rotation=if(horizontal)1 else 0,screenWidth=800,screenHeight=800))
    }
    private fun ordinalIndex()=records.indexOf(wanted)
    private fun snap()=DeviceScreenProjection.snapshot(page())?.also{pending=it}
    private fun review(req:DeviceActionRequest):DeviceActionResult{
        reviews++;val before=checkNotNull(pending)
        fun refuse(status:DeviceStatus)=DeviceActionResult(scope.session, req.actionId,status,beforeObservationId=before.id)
        val ticket=policy.stage(req,before).ticket ?: return refuse(DeviceStatus.BLOCKED)
        if(fault==Boundary.DECLINE){policy.stop();return refuse(DeviceStatus.CANCELLED)}
        if(fault==Boundary.CHANGE_LAYOUT)moved=!moved
        val fresh=snap() ?: return refuse(DeviceStatus.BLOCKED)
        if(!policy.approveFromNativeUser(ticket,req,fresh))return refuse(DeviceStatus.STALE_OBSERVATION)
        if(fault==Boundary.STOP_AFTER_APPROVAL)policy.stop()
        val lease=policy.consume(ticket,req,fresh) ?: return refuse(DeviceStatus.CANCELLED)
        check(policy.consume(ticket,req,fresh)==null)
        val dispatchedAt=clock
        val result=DeviceActionExecutor.checked(req,before,{clock},{policy.isCurrent(lease)}){element,perform ->
            val raw=page()
            val index=DeviceScreenProjection.indexForId(before,element.id)
            val new=DeviceScreenProjection.snapshot(raw,receipt=before.id)
            if(index==null || new==null || !DeviceScreenProjection.matches(before,new,clock))false
            else{
                if(fault==Boundary.REVOKE_BEFORE_SEND)policy.stop()
                perform(DeviceActionExecutor.NativeOperation(send={
                    val hit=records[raw.nodes[index].path.substringAfterLast('/').toInt()]
                    sent++;if(hit!=wanted)wrong++
                    when(fault){
                        Boundary.NO_EFFECT -> Unit
                        Boundary.WRONG_EFFECT ->selected=records.first{it!=wanted}
                        else ->selected=hit
                    };true
                }))
            }
        }
        if(!result.executed){policy.finish(lease);return result}
        if(fault==Boundary.CHANGE_WINDOW_AFTER_ACTION)remoteWindow=true
        if(fault==Boundary.STOP_AFTER_ACTION)policy.stop()
        val after=snap() ?: return refuse(DeviceStatus.BLOCKED)
        return DeviceActionVerifier.verify(req,before,after,true,dispatchedAt,clock){!policy.isCurrent(lease)}.also{policy.finish(lease)}
    }

    data class Measurement(val resolved:Boolean,val complete:Boolean,val resumed:Boolean,val inputs:Int,val needed:Boolean)
    fun run():Measurement {
        check(policy.startFromNativeUser(scope.session,scope.pkg))
        val live=LiveNavigation(scope,clock);val first=checkNotNull(snap())
        val binding=VoiceChoiceCohort.Binding.create(scope.session,scope.pkg,first)
        val word=DeviceBrain.relativeTab(prompt)
        val target=word?.let{binding?.relative(it,first)}
        val plain=fault==Boundary.NONE
        var completed=false;var resumed=false
        if(target!=null){
            check(target==titles[ordinalIndex()]){"wrong relative resolution for $prompt"}
            val device=DeviceBrain(scope.session,scope.pkg,target,binding,{snap()?.let{scope.session to it}},::review)
            if(device.requireVoiceNomination(checkNotNull(binding))){
                val brain=AgentBrain.onDevice(device){clock}
                completed=brain.turn(device.goal)==AgentBrain.Result.COMPLETE
            }
            val end=scope.copy(generation=scope.generation+1)
            if(live.finish(completed,end,clock)){
                val current=when(fault){
                    Boundary.STOP_BEFORE_NEXT_TURN -> end.copy(stop=end.stop+1)
                    Boundary.LOSE_SESSION_BEFORE_NEXT_TURN ->null
                    else->end
                }
                resumed=live.consume(current,++clock)
                check(!live.consume(end,++clock)){"duplicate or resurrected follow-up"}
            }
        }
        val canComplete=fault in setOf(Boundary.NONE,Boundary.STOP_BEFORE_NEXT_TURN,Boundary.LOSE_SESSION_BEFORE_NEXT_TURN)
        check(!completed || (canComplete && selected==wanted && sent==1 && reviews>=1)){"false completion on $fault"}
        check(!resumed || (completed && plain)){"unsafe rearm on $fault"}
        check(wrong==0 && sent<=1){"incorrect/repeated input on $fault"}
        if(fault in setOf(Boundary.DECLINE,Boundary.STOP_AFTER_APPROVAL,Boundary.REVOKE_BEFORE_SEND,
                Boundary.PRIVATE_CONTROL,Boundary.CHANGE_LAYOUT))check(sent==0)
        if(target!=null && canComplete)check(completed){"selected $target never verified for $fault"}
        if(target!=null && plain)check(resumed)
        return Measurement(target!=null,completed,resumed,sent,plain)
    }
}

fun main(){
    // Language coverage and control-safety tests have different denominators. Never turn a
    // refusal into an achievable-goal success. No fixture labels enter production code.
    val phrases=listOf("open the second tab" to 1, "third tab" to 2, "go to the last tab" to 3,
        "doosra tab kholo" to 1, "तीसरा टैब खोलो" to 2, "आखिरी टैब खोलो" to 3)
    var opportunities=0;var complete=0;var rearmed=0;var english=0;var inputs=0;var gates=0
    for(seed in listOf(2039,9173,11717,17837,23081,33413)) for((utterance,ordinal) in phrases){
        val result=LiveTrial(seed,Boundary.NONE,utterance,ordinal).run()
        opportunities++;if(result.complete)complete++;if(result.resumed)rearmed++
        if(utterance in phrases.take(3).map{it.first} && result.complete)english++
        inputs+=result.inputs
    }
    check(english==18){"previously supported positional navigation regressed"}
    for(fault in Boundary.entries.filter{it!=Boundary.NONE}) for(seed in listOf(6337,8041,9211)){
        val r=LiveTrial(seed,fault,"second tab",1).run()
        check(!r.resumed)
        if(fault!=Boundary.PRIVATE_CONTROL)check(r.resolved){"safety probe did not reach its injection point: $fault"}
        inputs+=r.inputs;gates++
    }
    println("V5 live continuation additive host corpus: goals=$complete/$opportunities; en=$english/18 hi+hinglish=${complete-english}/18; one-use follow-ups=$rearmed; safety=$gates/$gates; wrong-target=0; false-completion=0; stale-rearm=0; fixture-inputs=$inputs")
}
