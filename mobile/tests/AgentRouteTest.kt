package dev.arrow.apk
import dev.arrow.apk.AgentScreenPolicy as P
fun main(){
    val ledger=NavigationRequestLedger(3,256)
    val first=checkNotNull(ledger.begin("redacted options",0))
    check(ledger.begin("duplicate",1)==null)
    ledger.cancel()
    check(!ledger.finish(first,25))
    val next=checkNotNull(ledger.begin("new selection",100))
    check(!ledger.finish(first,200) && ledger.finish(next,10099))
    check(!ledger.finish(next,10099))
    check(ledger.begin("य".repeat(128),15000)==null)
    val last=checkNotNull(ledger.begin("ask",20000))
    check(!ledger.finish(last,30000) && ledger.remaining==0 && ledger.begin("no retry",30001)==null)
    check(NavigationProviderIssue.status(429)==NavigationProviderIssue.LIMITED)
    check(NavigationProviderIssue.status(502)==NavigationProviderIssue.TEMPORARY)
    check(NavigationProviderIssue.status(403)==NavigationProviderIssue.DENIED)
    val box=P.Box(0,0,400,700)
    val goal=AgentStep("type","Search","private query")
    fun button(word:String,i:Int)=P.Node("r/$i","button","",box,listOf(word),tap=true)
    val nodes=listOf("Library","Explore","Send","Do this instead","Ravi").mapIndexed{i,w->button(w,i)}
    fun page(list:List<P.Node>)=P.Page("dev.arrow.catalog",1,box,list,5L)
    val route=checkNotNull(AgentRoute.build(page(nodes),goal,0,emptyList()))
    check(route.choices.size==2 && route.resolve("""{"choice":2}""")!!.step.label=="Explore")
    for(word in listOf("private query","Ravi","dev.arrow","Send","instead"))check(word !in route.prompt)
    for(bad in listOf("""{"choice":0}""","""{"choice":3}""","""{"choice":1,"choice":2}""",
        """{"choice":1,"action":"tap"}""","1","{}")) check(route.resolve(bad)==null)
    check(route.providerChoice(" { \"choice\": 0 } ")==null)
    check(route.providerChoice("""{"choice":1}""")?.step?.label=="Library")
    for(bad in listOf("""{"choice":3}""","""{"choice":01}""","""{"choice":1,"choice":2}""",
        """{"choice":"2"}""","""{"choice":2,"extra":null}"""," ".repeat(129)+"{\"choice\":1}",
        "\u000b{\"choice\":1}", """{"choice":1} {}"""))check(runCatching{route.providerChoice(bad)}.isFailure)
    fun wire(vararg lines:String)=lines.joinToString("\n",postfix="\n").toByteArray()
    val delta="""{"type":"delta","text":"{\"choice\":"}"""
    val delta2="""{"text":"2}","type":"delta"}"""
    val done="""{"type":"done"}"""
    check(route.providerChoice(NavigationRelayReply.decode(wire(delta,delta2,done)))?.step?.label=="Explore")
    for(bad in listOf(wire(delta,delta2),wire(delta,delta2,done,done),wire(delta,done,delta2),
        wire("""{"type":"delta","type":"delta","text":"{\"choice\":2}"}""",done),
        wire("""{'type':'delta','text':'{\"choice\":2}'}""",done),
        wire("""{"type":"delta","text":"{\"choice\":2}"} trailing""",done),
        wire("""{"type":"delta","text":"{\"choice\":2}","extra":null}""",done),
        wire("""{"type":"delta","text":3}""",done),
        (delta+"\n"+delta2+"\n"+done).toByteArray(),
        byteArrayOf(0xc0.toByte(),0x80.toByte(),10),
        wire(*Array(129){""}),wire("""{"type":"delta","text":"${"a".repeat(129)}"}""",done))){
        check(runCatching{NavigationRelayReply.decode(bad)}.isFailure)
    }
    val failed=runCatching{NavigationRelayReply.decode(wire("""{"type":"error","message":"do not echo upstream private body"}"""))}.exceptionOrNull()
    check(failed is NavigationRelayReply.Incomplete && failed.message==null)
    check(AgentRoute.build(page(nodes),goal,1,listOf("Library"))!!.choices.single().step.label=="Explore")
    check(AgentRoute.build(page(nodes),goal,3,emptyList())==null)
    check(AgentRoute.build(page(nodes),AgentStep("tap","Ravi",""),0,emptyList())==null)
    check(AgentRoute.build(page(nodes+button("Library",7)),goal,0,emptyList())!!.choices.size==1)
    check(AgentRoute.build(page(nodes+button("Other",8).copy(edit=true)),goal,0,emptyList())==null)
    val previous=page(nodes)
    val history=listOf("Library")
    val fresh=P.Page("dev.arrow.catalog",1,box,listOf(button("Explore",1)),505L)
    val follow=checkNotNull(AgentRoute.build(fresh,goal,1,history))
    check(follow.canContinue(previous,fresh,history,1))
    check(!follow.canContinue(previous,previous,history,1))
    check(!follow.canContinue(previous,fresh,listOf("Explore"),1))
    check(!follow.canContinue(previous,fresh,history,2))
    val icon=button("",0).copy(labels=emptyList(),id="action_search")
    check(AgentPlanner.searchIcon(page(listOf(icon)),goal)==icon)
    check(AgentPlanner.propose(goal,page(listOf(icon)),0)==null)
    check(AgentPlanner.searchIcon(page(listOf(icon,icon.copy(path="r/2"))),goal)==null)
    check(AgentPlanner.searchIcon(page(listOf(icon.copy(unsafe=true))),goal)==null)
    val music=button("Search music",0)
    check(AgentPlanner.propose(goal,page(listOf(music)),0)==null)
    fun spotify(vararg buttons:P.Node)=P.Page("com.spotify.music",1,box,buttons.toList(),1L)
    check(AgentPlanner.propose(goal,spotify(music),0)?.advances==false)
    check(AgentPlanner.propose(goal,spotify(music,button("Search",1)),0)==null)
    println("Screen planner filters private content, repeated controls and invalid model selections.")
}
