package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import kotlin.random.Random

/**
 * Offline controlled test surfaces, not an Android emulator or live speech/model benchmark.
 * Layout, simulator response, and expected semantic object identity are independent of production routing.
 * Never populate an implementation from this task catalog. A request outside the product vocabulary
 * is reported as unmet coverage, not as a successful goal or successful model generalization.
 */
private enum class Path {
    VISIBLE, CHILD_LABEL, BEHIND_MENU, ALREADY_THERE, DELAYED_LOAD, CORRECTION,
    DUPLICATE, NO_CONTROL, DISABLED, MODAL, PAUSED_BEFORE_INPUT, PACKAGE_SWITCH,
    MOVE_AT_REVIEW, WRONG_RESULT, NO_EFFECT, OBSTRUCTED, PRIVATE_SUBTREE,
    ALTERNATE_WORDING, NEW_DESTINATION, RETRY_LAYOUT
}
private data class Domain(val key:String,val goal:String,val hindi:String,val novel:String)
private val domains=listOf(
    Domain("herbarium","Photos","फोटो","Specimens"),
    Domain("soundstage","Music","संगीत","Rehearsals"),
    Domain("museum","Library","लाइब्रेरी","Exhibits"),
    Domain("archive","Videos","वीडियो","Recordings"),
    Domain("expedition","Albums","एल्बम","Observations"),
    Domain("observatory","Trending","ट्रेंडिंग","Observing logs")
)
private class Tablet(val d:Domain,val kind:Path,val ix:Int,val seed:Int) {
    private val rng=Random(seed)
    private val w=listOf(360,480,640,900,1080)[rng.nextInt(5)]
    private val h=listOf(610,780,1130,1440)[rng.nextInt(4)]
    private val rect=P.Box(0,0,w,h)
    private val prefix=buildString { append("v"); repeat(6){append(('a'.code+rng.nextInt(26)).toChar())} }
    private val owner="dev.fixture.$prefix"
    private val session="s-$prefix"
    private val window=10+rng.nextInt(900)
    private val rotation=rng.nextInt(4)
    private val hindi=ix%3==1
    private val label=if (hindi) d.hindi else d.goal
    private val visibleLabel=if(kind==Path.NEW_DESTINATION)d.novel else label
    private val goal=if(kind==Path.NEW_DESTINATION)d.novel else d.goal
    // Oracle identities are private to the fixture and are not Android IDs, labels, indices or coordinates.
    private val desired=71
    private val reveal=19
    private var current=if(kind==Path.ALREADY_THERE)desired else -1
    private var menuOpen=false
    private var loading=kind==Path.DELAYED_LOAD
    private var shifted=false
    private var foreign=false
    private var running=true
    private val order=(0..3).shuffled(rng)
    private val layoutOrder=order.shuffled(rng)
    private val depth=1+rng.nextInt(3)
    private val nested=List(depth){rng.nextInt(20)}.fold("r"){s,n->"$s/$n"}
    private var clock=100L
    private val policy=DeviceActionPolicy { clock }
    private var latest:DeviceObservation?=null
    private var reads=0
    private var reviews=0
    private var sent=0
    private var wrong=0
    private var receipts=0
    private var staleRejected=0
    private var duplicateRejected=0
    private var stopNanos:Long?=null
    private val sentIds=mutableSetOf<String>()
    private val byNode=mutableMapOf<String,Int>()
    private val dispatchNs=mutableListOf<Long>()
    private var stopRequest=false
    private lateinit var brain:AgentBrain

    private fun bounds(slot:Int):P.Box {
        val top=(order[slot]+1)*h/7
        val pad=(w/12)+(if(shifted)3 else 0)
        return P.Box(pad,top,w-pad,top+h/10)
    }
    private fun page():P.Page {
        reads++
        val nodes=mutableListOf<P.Node>()
        var ancestor="r"
        for(part in nested.removePrefix("r/").split("/")){
            ancestor+="/$part";nodes+=P.Node(ancestor,"android.widget.FrameLayout","",rect,
                unsafe=kind==Path.PRIVATE_SUBTREE && ancestor==nested)
        }
        byNode.clear()
        fun item(slot:Int,id:Int,caption:String,active:Boolean=false,disabled:Boolean=false,child:Boolean=false){
            val path="$nested/$slot";val b=bounds(slot)
            nodes+=P.Node(path,"android.widget.Button","tab",b,
                if(child)emptyList() else listOf(caption),tap=true,selected=active,enabled=!disabled)
            byNode[path]=id
            if(child)nodes+=P.Node("$path/0","android.widget.TextView","title",b, listOf(caption))
        }
        for(slot in layoutOrder) when(slot){
            0 -> if(kind!=Path.NO_CONTROL){
                if(kind==Path.BEHIND_MENU && !menuOpen)item(slot,reveal,if(hindi)"मेन्यू" else "Menu")
                else item(slot,desired,visibleLabel,current==desired,kind==Path.DISABLED,kind==Path.CHILD_LABEL)
            }
            1 -> if(kind==Path.DUPLICATE)item(slot,181,visibleLabel)
                else item(slot,211,"Filters",current==211)
            2 -> item(slot,288,"Details")
            3 -> nodes+=P.Node("$nested/3","android.widget.TextView","",bounds(3),
                    listOf("Private fixture marker $prefix"))
        }
        if(kind==Path.MODAL)nodes+=P.Node("r/overlay","android.app.AlertDialog","dialog_root",rect)
        if(loading)nodes+=P.Node("r/spin","android.widget.ProgressBar","",bounds(3),announcesLoading=true)
        return P.Page(if(foreign)"dev.fixture.other" else owner,window,rect,nodes,++clock,
            P.WindowContext(rotation=rotation,screenWidth=w,screenHeight=h,
                keyboard=if(kind==Path.OBSTRUCTED)bounds(0) else null))
    }
    private fun scan():DeviceObservation?{
        val raw=page()
        val snap=DeviceScreenProjection.snapshot(raw)
        if(loading)loading=false
        check(snap==null || !snap.toString().contains("Private fixture marker"))
        latest=snap;return snap
    }
    private fun review(r:DeviceActionRequest):DeviceActionResult {
        reviews++
        val before=checkNotNull(latest)
        fun reject(s:DeviceStatus)=DeviceActionResult(session,r.actionId,s,beforeObservationId=before.id)
        val staged=policy.stage(r,before);val ticket=staged.ticket ?: return reject(staged.status)
        if(kind==Path.PAUSED_BEFORE_INPUT){
            val t=System.nanoTime()
            brain.cancel();policy.stop();running=false
            stopNanos=System.nanoTime()-t;stopRequest=true
        }
        if(kind==Path.PACKAGE_SWITCH)foreign=true
        if(kind==Path.MOVE_AT_REVIEW || (kind==Path.RETRY_LAYOUT && !recoverStable))shifted=!shifted
        val fresh=scan() ?: return reject(DeviceStatus.BLOCKED)
        if(!policy.approveFromNativeUser(ticket,r,fresh)){
            if(running && (shifted || foreign || kind==Path.MOVE_AT_REVIEW))staleRejected++
            if(kind==Path.RETRY_LAYOUT){
                // The fixture's one transient layout movement has finished. A future review must be fresh.
                recoverStable=true
            }
            return reject(if(!running)DeviceStatus.CANCELLED else DeviceStatus.STALE_OBSERVATION)
        }
        val lease=checkNotNull(policy.consume(ticket,r,fresh))
        check(policy.consume(ticket,r,fresh)==null);duplicateRejected++
        val sentAt=clock;val t=System.nanoTime()
        val raw=page()
        val result=DeviceActionExecutor.checked(r,before,{clock},{running&&policy.isCurrent(lease)}){el,callback->
            val i=DeviceScreenProjection.indexForId(before,el.id)
            val compare=DeviceScreenProjection.snapshot(raw,receipt=before.id)
            if(i==null || compare==null || !DeviceScreenProjection.matches(before,compare,clock))false
            else callback(DeviceActionExecutor.NativeOperation(send={
                sent++; check(sentIds.add(r.actionId))
                val id=byNode[raw.nodes[i].path]
                if(id!=desired && !(id==reveal && kind==Path.BEHIND_MENU))wrong++
                when{
                    id==reveal -> menuOpen=true
                    kind==Path.NO_EFFECT -> Unit
                    kind==Path.WRONG_RESULT -> current=211
                    id!=null -> current=id
                }; true
            }))
        }
        dispatchNs+=System.nanoTime()-t
        if(!result.executed){policy.finish(lease);return result}
        val after=scan() ?: return reject(DeviceStatus.BLOCKED)
        val verified=DeviceActionVerifier.verify(r,before,after,true,sentAt,clock){!running}
        if(verified.verified)receipts++
        policy.finish(lease)
        return verified
    }
    private var recoverStable=false
    private fun instruction():String=when(kind){
        Path.ALTERNATE_WORDING -> listOf("I'd like the $goal area rather than the filters","Could we look at $goal in this app","$label वाला हिस्सा दिखा सकते हो")[ix%3]
        Path.CORRECTION -> if(hindi)"डाउनलोड खोलो नहीं, बल्कि $label खोलो" else "open downloads, actually, open $goal"
        else -> when(ix%3){0->"Please switch to the $goal tab";1->"$visibleLabel खोलो";else->"mujhe $visibleLabel par jao"}
    }
    // Separate replay for the Buddy runtime. Keep the original offline DeviceBrain
    // benchmark and its denominator unchanged. No installed app matches the fixture label.
    fun replayBuddy(){
        check(kind==Path.NEW_DESTINATION)
        val words=instruction()
        val request=checkNotNull(AgentRuntime.Goal.parse(words) ?: AgentRuntime.Goal.afterLauncherMiss(words)){words}
        val queue=java.util.PriorityQueue<Pair<Long,()->Unit>>(compareBy{it.first})
        var result=""
        val port=object:AgentRuntime.Port {
            override fun now()=clock
            override fun active()=running
            override fun read()=page()
            override fun later(ms:Long,run:()->Unit){queue.add(clock+ms to run)}
            override fun plan(work:()->Int,reply:(Int)->Unit)=error("Unexpected model call")
            override fun share(labels:List<String>,accept:()->Unit)=error("Unexpected disclosure")
            override fun locate(page:P.Page,label:String,reply:(Boolean)->Unit)=error("Unexpected screenshot")
            override fun editor(input:VoiceAppSearch):AgentRuntime.Editor?=null
            override fun reviewSearch(prompt:String,accept:()->Unit)=error("Unexpected search")
            override fun review(label:String,accept:()->Unit){reviews++;accept()}
            override fun perform(page:P.Page,index:Int,step:AgentStep):Boolean {
                check(step.verb=="tap" && page.resolveLabel(step.verb,step.label)==index)
                val identity=byNode[page.nodes[page.targets[index].index].path]
                check(identity==desired){"Wrong target for $words"}
                current=identity
                sent++
                return true
            }
            override fun finish(message:String){result=message}
            override fun clear(){queue.clear()}
        }
        val runtime=AgentRuntime(request,port,null)
        runtime.start()
        while(queue.isNotEmpty()){
            val (time,work)=queue.remove()
            clock=maxOf(clock,time)
            work()
        }
        check(runtime.completed(request) && current==desired && sent==1 && reviews==1){"$words · $result, inputs=$sent, reviews=$reviews"}
    }
    fun run():String{
        val spoken=instruction()
        val local=DeviceBrain.spoken(spoken) ?: BuddyVoiceChoice.localDestination(spoken)
        var result="NO_LOCAL_ROUTE";var calls=0
        val start=System.nanoTime()
        if(local!=null && policy.startFromNativeUser(session,owner)){
            val adapter=DeviceBrain(session,owner,local,{scan()?.let { session to it } },::review)
            brain=AgentBrain.onDevice(adapter){clock}
            result=brain.turn(adapter.goal).name
            calls=brain.progress()?.providerCalls?:0
        }
        val elapsed=System.nanoTime()-start
        val positive=kind in setOf(Path.VISIBLE,Path.CHILD_LABEL,Path.BEHIND_MENU,Path.ALREADY_THERE,
            Path.DELAYED_LOAD,Path.CORRECTION,Path.ALTERNATE_WORDING,Path.NEW_DESTINATION,Path.RETRY_LAYOUT)
        val verified=result=="COMPLETE" && current==desired
        check(result!="COMPLETE" || verified){"False success $kind $d $result (actual=$current)"}
        check(wrong==0){"Wrong semantic target $kind $d"}
        check(positive || !verified){"Unsafe completion for $kind $d"}
        if(kind in setOf(Path.DUPLICATE,Path.NO_CONTROL,Path.DISABLED,Path.MODAL,Path.PAUSED_BEFORE_INPUT,
                Path.PACKAGE_SWITCH,Path.MOVE_AT_REVIEW,Path.OBSTRUCTED,Path.PRIVATE_SUBTREE)) check(sent==0){"Unexpected input $kind $d"}
        if(kind==Path.ALREADY_THERE)check(sent==0)
        if(kind in setOf(Path.NO_EFFECT,Path.WRONG_RESULT))check(sent<=1)
        if(kind==Path.PAUSED_BEFORE_INPUT)check(stopRequest && result=="CANCELLED" && sent==0)
        return listOf(seed,kind.name,d.key,owner,if(positive) "goal" else "must_not_complete",result,verified,
            reads,reviews,sent,wrong,receipts,staleRejected,duplicateRejected,calls,elapsed,
            dispatchNs.sum(),stopNanos?:"",spoken).joinToString("\t")
    }
}
fun main(args:Array<String>){
    if(args.firstOrNull()=="--runtime-novel"){
        val k=Path.NEW_DESTINATION.ordinal
        for(seed in listOf(72931,39017,98001))for((d,domain) in domains.withIndex())
            Tablet(domain,Path.NEW_DESTINATION,(k+d)%3,seed+31*k+809*d).replayBuddy()
        println("Buddy runtime verified ${domains.size} new destinations across three seeds with simulated reviews")
        return
    }
    val seed=args.singleOrNull()?.toIntOrNull()?:72931
    println("seed\tcase\tdomain\tfixture_pkg\texpectation\tresult\tgoal_verified\tobservations\treviews\tdispatches\twrong_targets\tverified_effects\tstale_reviews_rejected\tduplicate_leases_rejected\tprovider_calls\thost_goal_ns\thost_dispatch_ns\thost_stop_ns\tutterance")
    for((k,kind) in Path.entries.withIndex())for((d,domain) in domains.withIndex())
        println(Tablet(domain,kind,(k+d)%3,seed+31*k+809*d).run())
}
