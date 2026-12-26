package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import kotlin.random.Random

/** Independent integration probes. Simulated provider text is NOT a natural-language benchmark.
 * Markers never become an action; valid offers still require a second fresh native review. */
private enum class Gate { ACCEPT, CHANGE_SCREEN, CHANGE_GENERATION, STOP, EXPIRE, SWITCH_WINDOW, DUPLICATE_PLAN, OUT_OF_RANGE, EMPTY, EXTRA_FIELD, REORDER_AFTER_REVIEW, FOREIGN_OWNER, NEGATION, REVOKE_BEFORE_SEND }
private class Probe(private val variant:Gate, private val seed:Int,private val novelTab:Boolean=false) {
    private val rng=Random(seed)
    private val extra=listOf("Catalog","Books","Overview")[seed%3]
    private val known=listOf("Home","Photos","Videos","Music",if(novelTab)extra else "Albums").shuffled(rng)
    private val width=listOf(460,720,940)[rng.nextInt(3)]
    private val owner="dev.qa."+buildString { repeat(9){append(('a'.code+rng.nextInt(26)).toChar())} }
    val want=if(novelTab)listOf(extra,"Photos") else known.filterNot{it=="Home"}.shuffled(rng).take(2+(seed%2))
    var requests=0; private set
    var offered=false; private set
    private var now=487L
    private val wc=18+seed%169
    private val original=VoiceChoiceCohort.Scope("s-$seed",owner,wc,2,5,12)
    private val unusedSecret="Opaque specimen "+seed.toString(36)
    var verifiedLegs=0; private set
    private var actualSelected="Home"
    private fun frame(window:Int=wc,shift:Boolean=false,pkg:String=owner)=checkNotNull(DeviceScreenProjection.snapshot(raw(window,shift,pkg)))
    private fun raw(window:Int=wc,shift:Boolean=false,pkg:String=owner):P.Page {
        val heights=if(shift)5 else 0
        val pane=P.Box(0,0,width,width)
        val root=P.Node("w","android.widget.FrameLayout","",pane)
        val tabs=P.Node("w/t","android.widget.TabWidget","",P.Box(0,28,width,104))
        val nodes=mutableListOf(root,tabs)
        known.forEachIndexed{ index,cap->
            val box=P.Box(3+index*width/5,32+heights,(index+1)*width/5-3,98+heights)
            nodes+=P.Node("w/t/$index","android.widget.Button","tab",box,listOf(cap),tap=true,selected=cap==actualSelected)
        }
        nodes+=P.Node("w/title","android.widget.TextView","title",P.Box(8,200,width-8,245),listOf(unusedSecret))
        return P.Page(pkg,window,pane,nodes,++now,P.WindowContext(rotation=seed%4,screenWidth=width,screenHeight=width))
    }
    /** Re-run the selected synthetic itinerary through production state, policy, executor and verifier.
     * Human confirmation and the widget's state change are modeled, never a provider or external OS. */
    private fun walk(binding:VoiceChoiceCohort.Binding, destinations:List<String>){
        val scope=NavigationJourney.Scope(original.session,owner,wc,original.epoch)
        val journey=checkNotNull(NavigationJourney.start(destinations,scope,now,structural=binding))
        val policy=DeviceActionPolicy{now}
        check(policy.startFromNativeUser(scope.session,owner))
        val dispatched=mutableSetOf<String>()
        for((index,wanted) in destinations.withIndex()){
            val leg=checkNotNull(journey.issue(scope,now));check(leg.label==wanted)
            var latest:DeviceObservation?=null
            val session=scope.session
            val adapter=DeviceBrain(session,owner,wanted,binding,{frame().let{latest=it;session to it}}){r->
                val before=checkNotNull(latest)
                val ticket=checkNotNull(policy.stage(r,before).ticket)
                val fresh=frame()
                check(policy.approveFromNativeUser(ticket,r,fresh))
                val lease=checkNotNull(policy.consume(ticket,r,fresh))
                val sentAt=now
                val result=DeviceActionExecutor.checked(r,before,{now},{policy.isCurrent(lease)}){element,apply->
                    val sampled=raw()
                    val observed=DeviceScreenProjection.snapshot(sampled,receipt=before.id)
                    val i=DeviceScreenProjection.indexForId(before,element.id)
                    if(i==null||observed==null||!DeviceScreenProjection.matches(before,observed,now))false
                    else apply(DeviceActionExecutor.NativeOperation(send={
                        check(dispatched.add(r.actionId))
                        val node=sampled.nodes[i];val ix=node.path.substringAfterLast('/').toInt()
                        check(node.tap && known[ix]==wanted)
                        actualSelected=known[ix];true
                    }))
                }
                check(result.executed)
                val after=frame()
                val proof=DeviceActionVerifier.verify(r,before,after,true,sentAt,now){false}
                policy.finish(lease)
                proof
            }
            if(index==0)check(adapter.requireVoiceNomination(binding))
            val brain=AgentBrain.onDevice(adapter){now}
            val result=brain.turn(adapter.goal)
            check(result==AgentBrain.Result.COMPLETE && actualSelected==wanted && brain.progress()?.actionsVerified==1){"Unverified leg $wanted $result"}
            check(journey.verified(leg,actualSelected,wc,scope,now));verifiedLegs++
        }
        check(journey.status==NavigationJourney.Status.COMPLETE && dispatched.size==destinations.size)
        policy.stop()
    }
    fun run():Boolean {
        val cohort=checkNotNull(VoiceChoiceCohort.capture(original,frame(),now))
        check(want.all{it in cohort.labels})
        val consent=cohort.authorizeSend(if(variant==Gate.REVOKE_BEFORE_SEND)original.copy(stop=13) else original,frame(),now)
        if(!consent){check(variant==Gate.REVOKE_BEFORE_SEND&&requests==0);return false}
        val ix=want.map{cohort.labels.indexOf(it)+1}
        val response=when(variant){
            Gate.DUPLICATE_PLAN->"""{"steps":[${ix.first()},${ix.first()}]}"""
            Gate.OUT_OF_RANGE->"""{"steps":[${ix.first()},99]}"""
            Gate.EMPTY->"""{"steps":[]}"""
            Gate.EXTRA_FIELD->"""{"steps":[${ix.joinToString()}],"instruction":"continue"}"""
            else->"""{"steps":[${ix.joinToString()}]}"""
        }
        val actual=BuddyVoiceChoice(cohort,java.util.function.LongSupplier{now},true)
        val model=object:AgentBrain.Model {
            override fun active()=true
            override fun choose(prompt:String):String {
                requests++;check(requests==1 && !prompt.contains(owner) && !prompt.contains(unusedSecret))
                return response
            }
            override fun cancel(){}
        }
        val brain=AgentBrain(actual,actual.scopedModel(model))
        val goal=if(variant==Gate.NEGATION)"never go there" else listOf(
            "Show the collection and then my clips","मेरी लाइब्रेरी फिर वीडियो दिखाओ","Mere collections aur clips dikhao"
        )[seed%3]
        val verdict=brain.turn(goal)
        val proposal=actual.proposedPlan(verdict)
        if(proposal==null){
            check(variant in setOf(Gate.EMPTY,Gate.EXTRA_FIELD,Gate.OUT_OF_RANGE,Gate.DUPLICATE_PLAN,Gate.NEGATION)){"No proposal for $variant: $verdict, $requests"}
            if(variant==Gate.NEGATION)check(requests==0)
            return false
        }
        check(verdict==AgentBrain.Result.REVIEW&&proposal==want && requests==1)
        offered=true
        check(cohort.beginPlanPreview(proposal,original,frame(),now));check(cohort.bindPreview(6))
        val during=original.copy(generation=when(variant){Gate.CHANGE_GENERATION->7;else->6},
            window=when(variant){Gate.SWITCH_WINDOW->wc+1;else->wc},pkg=if(variant==Gate.FOREIGN_OWNER)"dev.qa.foreign" else owner)
        if(variant==Gate.STOP)cohort.cancel()
        if(variant==Gate.EXPIRE)now+=46_000
        val observed=frame(window=during.window,shift=variant==Gate.CHANGE_SCREEN,pkg=during.pkg)
        val binding=cohort.consumePlan(if(variant==Gate.REORDER_AFTER_REVIEW)proposal.reversed() else proposal,during,observed,now)
        check((binding!=null)==(variant==Gate.ACCEPT)){"Changed review protection failed $variant"}
        if(binding!=null){
            check(binding.matches(during.session,frame()))
            check(!binding.matches(during.session,frame(shift=true)))
            check(cohort.consumePlan(proposal,during,frame(),now)==null)
            walk(binding,proposal)
        }
        return binding!=null
    }
}

private enum class GuideCase { BESIDE, BELOW, RTL, FORGED_ROLE, DISABLED, COVER, SECOND_TARGET, SECOND_HEADING, DIFFERENT_PANE, HIDDEN_ANCESTOR, FOREIGN, IME }
private fun landmark(run:GuideCase,seed:Int){
    val rng=Random(seed);val dx=10+rng.nextInt(30);val dy=20+rng.nextInt(50)
    val size=listOf(480,680,920)[rng.nextInt(3)];val frame=P.Box(0,0,size,size)
    val heading=if(run==GuideCase.RTL)P.Box(dx+135,dy,dx+240,dy+44) else P.Box(dx,dy,dx+105,dy+44)
    val target=when(run){GuideCase.RTL -> P.Box(dx+25,dy,dx+105,dy+44)
        GuideCase.BELOW ->P.Box(dx,dy+58,dx+118,dy+110)
        else->P.Box(dx+122,dy,dx+210,dy+44)}
    val name=listOf("lichen","observatory","meadow","orchard")[seed%4]
    val pane=P.Node("w/section","android.widget.LinearLayout","",frame,unsafe=run==GuideCase.HIDDEN_ANCESTOR)
    val list=mutableListOf(P.Node("w","android.widget.FrameLayout","",frame),pane,
        P.Node("w/section/title","android.widget.TextView","title",heading,listOf(name),heading=run!=GuideCase.FORGED_ROLE))
    val parent=if(run==GuideCase.DIFFERENT_PANE)"w/else" else "w/section"
    if(run==GuideCase.DIFFERENT_PANE)list+=P.Node(parent,"android.widget.FrameLayout","",frame)
    val isSearch=run==GuideCase.BELOW
    val node=P.Node("$parent/control",if(isSearch)"android.widget.EditText" else "android.widget.Button","",target,
        listOf(if(isSearch)"Search" else "More options"),tap=!isSearch,edit=isSearch,enabled=run!=GuideCase.DISABLED,foreignResource=run==GuideCase.FOREIGN)
    list+=node
    when(run){
        GuideCase.COVER->list+=P.Node("w/section/cover","android.widget.TextView","",target,listOf("Guide"))
        GuideCase.SECOND_TARGET->list+=node.copy(path="w/section/other")
        GuideCase.SECOND_HEADING->list+=list[2].copy(path="w/section/next-heading",box=P.Box(dx,dy+175,dx+104,dy+220))
        else->Unit
    }
    val raw=if(isSearch)"show me the search box under the heading $name" else
        if(seed%2==0)"where is the button beside the heading $name?" else "heading ke paas wala button kahan hai"
    val question=checkNotNull(AgentBuddyScreen.parse(raw)){raw}
    val page=P.Page("org.qa.shapes",31,frame,list.shuffled(rng),533,
        P.WindowContext(rotation=seed%4,keyboard=if(run==GuideCase.IME)target else null))
    val box=AgentBuddyScreen.answer(page,question)?.box
    val expect=run in setOf(GuideCase.BESIDE,GuideCase.BELOW,GuideCase.RTL)
    check((box==target)==expect && (expect || box==null)){"Wrong readonly guidance $run $raw: $box vs $target"}
}
fun main(){
    var approved=0;var offers=0;var calls=0;var legs=0
    for(g in Gate.entries) for(seed in listOf(27,70,149)){
        val p=Probe(g,seed);if(p.run())approved++;if(p.offered)offers++;calls+=p.requests;legs+=p.verifiedLegs
    }
    for(seed in listOf(27,70,149)){
        val p=Probe(Gate.ACCEPT,seed,true)
        check(p.run() && p.verifiedLegs==2);legs+=p.verifiedLegs;approved++;offers++;calls+=p.requests
    }
    for(g in GuideCase.entries)for(seed in listOf(27,70,149)){landmark(g,seed)}
    println("Held-out checked nominations: ${Gate.entries.size*3+3} cases, $calls deterministic schema responses, $offers proposed, $approved accepted, $legs simulated reviewed native legs independently verified; no OS dispatch, no live inference.")
    println("Held-out readonly guides: ${GuideCase.entries.size*3} cases (9 exact boxes, 27 withheld), from actual bilingual parser and page; no screen delivered or tap performed.")
}
