package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentRuntime as R
import java.util.PriorityQueue
import kotlin.random.Random

// Independent OS-boundary fixture: model transport, clocks, gestures and pages are synthetic;
// parsing, action policy, plan selection, Stop and evidence evaluation are production classes.
internal enum class Fault { NONE, MENU, DUPLICATE, DETOUR, UNCHANGED, FLASH, REVOKE, STOP_REVIEW,
    STOP_AFTER, SHIFT_WINDOW, POPUP, KEYBOARD, ROTATE, PRIVATE, PROVIDER, STOP_PROVIDER, MALFORMED }
internal data class Slot(val token:Int,val caption:String)
internal data class Tick(val at:Long,val serial:Int,val work:()->Unit)
internal class Board(val seed:Int,val fault:Fault): R.Port,AgentBrain.AdaptiveModel {
    val expected = listOf("Orchid","Pollen","Granite","Nimbus","Cinder","Mosaic")[seed % 6]
    val rng=Random(17021+seed)
    var time=1000L
    var serial=0
    val queue=PriorityQueue(compareBy<Tick>({it.at},{it.serial}))
    var app="org.example.fixture$seed"
    var window=28
    var revoked=false
    var shown=0 // 0: start, 1: destination, 2: unrelated; truth is independent from reported UI captions
    var actions=0
    var wrong=0
    var modelCalls=0
    var sawStop=false
    var result:String?=null
    var reviewCount=0
    var hook=false
    lateinit var runtime:R
    val provider=fault in setOf(Fault.PROVIDER,Fault.STOP_PROVIDER,Fault.MALFORMED)
    var slots=listOf(Slot(12,expected),Slot(24,"Brook"),Slot(36,"Slate")).shuffled(rng)
    val frame=P.Box(0,0,480+seed*41,900+seed*29)
    private fun node(i:Int,s:Slot)=P.Node("p/$i","android.widget.Button","control",P.Box(12,i*92+5,frame.right-13,i*92+75),listOf(s.caption),tap=true)
    private fun marker(c:String)=node(0,Slot(0,c)).copy(role="android.widget.TextView",tap=false,heading=true)
    init {
        if(fault==Fault.DUPLICATE)slots=slots+Slot(99,expected)
        if(fault==Fault.MENU)slots=listOf(Slot(42,"Menu"))
        if(provider)slots=listOf(Slot(42,"Menu"),Slot(52,"Collections"))
    }
    override fun now()=time
    override fun active()=!revoked
    override fun read():P.Page {
        val nodes = when {
            shown==1->listOf(marker(expected))
            shown==2->listOf(marker("Wrong place"))
            else->slots.mapIndexed(::node)
        }.toMutableList()
        if(fault==Fault.POPUP && hook)nodes+=marker("Notice").copy(role="android.app.Dialog",path="modal")
        if(fault==Fault.PRIVATE)nodes+=marker("Password").copy(path="private")
        val ctx=P.WindowContext(keyboard=if(fault==Fault.KEYBOARD && hook)frame else null,
            rotation=if(fault==Fault.ROTATE && hook)1 else 0)
        return P.Page(app,window,frame,nodes,time,ctx)
    }
    override fun later(ms:Long,run:()->Unit){queue+=Tick(time+ms,serial++,run)}
    override fun review(label:String,accept:()->Unit){
        reviewCount++
        if(!hook)when(fault){
            Fault.STOP_REVIEW->{sawStop=true;runtime.cancel()}
            Fault.REVOKE->revoked=true
            Fault.SHIFT_WINDOW->window++
            Fault.POPUP,Fault.KEYBOARD,Fault.ROTATE->Unit
            else->Unit
        }
        hook=true
        accept(); accept() // replay duplicated callback, including after cancel or changed screen
    }
    override fun perform(page:P.Page,index:Int,step:AgentStep):Boolean {
        actions++
        val option = page.targets.getOrNull(index) ?: error("invalid target")
        val path=page.nodes[option.index].path.removePrefix("p/").toInt()
        val physical=slots.getOrNull(path) ?: error("target has no hardware coordinate")
        if(sawStop || revoked || physical.token !in setOf(12,42))wrong++
        when{
            physical.token==42 && fault==Fault.MENU->{slots=listOf(Slot(12,expected),Slot(24,"Brook")).shuffled(rng)}
            fault==Fault.UNCHANGED->Unit
            fault==Fault.DETOUR->shown=2
            physical.token==12->{shown=1; if(fault==Fault.FLASH)later(420){shown=2}}
        }
        if(fault==Fault.STOP_AFTER)later(50){sawStop=true;runtime.cancel()}
        return true
    }
    override fun reviewSearch(prompt:String,accept:()->Unit)=error("unexpected editor")
    override fun editor(input:VoiceAppSearch): R.Editor?=null
    override fun share(labels:List<String>,accept:()->Unit){accept()}
    override fun locate(page:P.Page,label:String,reply:(Boolean)->Unit){reply(false)}
    override fun plan(work:()->Int,reply:(Int)->Unit) {
        val n=work()
        if(fault==Fault.STOP_PROVIDER){sawStop=true;runtime.cancel()}
        reply(n);reply(n)
    }
    override fun choose(prompt:String)=error("unexpected model API")
    override fun chooseStep(prompt:String,recover:Boolean):String{
        modelCalls++
        return when(fault){
            Fault.PROVIDER->throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.TIMEOUT)
            Fault.MALFORMED->"""{"choice":0,"shell":"bogus"}"""
            else->"""{"choice":1}"""
        }
    }
    override fun cancel(){}
    override fun clear(){} // emulate non-cooperative OS callbacks: late work still arrives
    override fun finish(message:String){check(result==null);result=message}
    fun exercise(){
        val raw=when(seed%3){0->"go to $expected";1->"$expected par jao";else->"select $expected"}
        val goal=checkNotNull(R.Goal.parse(if(provider)"use AI to $raw" else raw))
        runtime=R(goal,this,if(provider)this else null)
        runtime.start()
        var ticks=0
        while(queue.isNotEmpty()){val t=queue.remove();time=t.at;t.work();check(++ticks<100)}
        val success=runtime.completed(goal)
        val positive=fault in setOf(Fault.NONE,Fault.MENU)
        val permitted=when(fault){Fault.NONE,Fault.UNCHANGED,Fault.DETOUR,Fault.FLASH,Fault.STOP_AFTER->1;Fault.MENU->2;else->0}
        check(wrong==0 && actions<=permitted && (!success || shown==1) && success==positive && (positive || result!=null || sawStop))
          {"$fault/$seed truth=$shown completed=$success wrong=$wrong inputs=$actions reviews=$reviewCount final=$result"}
        check(!positive || actions==permitted)
        if(provider)check(modelCalls in 1..2)
    }
}
fun main(){
    val rows=mutableListOf<String>()
    for(seed in 0..5) for(fault in Fault.values()){
        val b=Board(seed,fault)
        b.exercise()
        rows+="$seed\t$fault\t${b.actions}\t${b.wrong}\t${b.modelCalls}"
    }
    println("seed\tfault\tdispatches\twrongTarget\tsyntheticProviderCalls")
    rows.forEach(::println)
}
