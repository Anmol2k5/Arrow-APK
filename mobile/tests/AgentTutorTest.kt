package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentTutor.Result as R

fun main(){
    val box=P.Box(0,0,300,500)
    val button=P.Node("r/0","button","browse",box,listOf("Browse books"),tap=true)
    val heading=P.Node("r/1","heading","books",box,listOf("Catalogue"))
    val field=P.Node("r/2","edit","search",box,listOf("Search"),edit=true,value="")
    val list=P.Node("r/3","list","list",box,forward=true)
    val row=P.Node("r/3/0","row","row",box.copy(top=100),listOf("Moon"))
    fun page(t:Long,vararg nodes:P.Node,win:Int=5,pkg:String="dev.arrow.catalog",multi:Boolean=false)=
        P.Page(pkg,win,box,nodes.toList(),t,P.WindowContext(multi))
    val tap=AgentStep("tap","Browse books","")
    val type=AgentStep("type","Search","Moon")
    val forward=AgentStep("forward","","")
    val initial=page(100,button)
    fun tutor()=AgentTutor(initial,AgentPlanner.Proposal(0,tap,true),tap,type)
    val live=tutor()
    check(live.sample(page(600,button),600)==R.WAIT)
    check(live.sample(page(6600,heading,field),6600)==R.WAIT)
    check(live.sample(page(7000,heading,field),7000)==R.NEXT_VISIBLE)
    check(live.sample(page(7500,heading,field),7500)==R.CLOSED)
    val unexpected=tutor()
    check(unexpected.sample(page(600,heading),600)==R.WAIT)
    check(unexpected.sample(page(1100,heading),1100)==R.CHECK_DESTINATION)
    for(bad in listOf(null,page(600,heading,win=6),page(600,heading,pkg="dev.arrow.other"),
        page(600,heading,multi=true),page(600,heading.copy(role="dialog")),page(800,heading),page(100,heading)))
        check(tutor().sample(bad,600)==R.CLOSED)
    check(tutor().sample(page(26000,heading),26000)==R.CLOSED)
    val stopped=tutor()
    check(stopped.sample(page(500,heading,field),500)==R.WAIT)
    stopped.cancel()
    check(stopped.sample(page(1000,heading,field),1000)==R.CLOSED)
    val typing=AgentTutor(page(100,field),AgentPlanner.Proposal(0,type,true),type,forward)
    val filled=field.copy(value="Moon")
    check(typing.sample(page(500,filled),500)==R.WAIT)
    check(typing.sample(page(1000,field.copy(value="wrong")),1000)==R.WAIT)
    check(typing.sample(page(1500,filled),1500)==R.WAIT)
    check(typing.sample(page(2000,filled),2000)==R.VERIFIED)
    val scroll=AgentTutor(page(100,list,row),AgentPlanner.Proposal(0,forward,true),forward,null)
    val moved=row.copy(box=row.box.copy(top=40))
    check(scroll.sample(page(500,list,moved),500)==R.WAIT)
    check(scroll.sample(page(1000,list,moved),1000)==R.VERIFIED)
    check(!AgentTutor.hint(page(100,field),AgentPlanner.Proposal(0,type,true)).contains("Moon"))
    check(!AgentTutor.hint(initial,AgentPlanner.Proposal(0,tap,true)).contains("Browse"))
    println("Tutor checks fresh manual transitions, cancellation, private prompts and ambiguous destinations.")
}
