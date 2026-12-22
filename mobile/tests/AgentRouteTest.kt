package dev.arrow.apk
import dev.arrow.apk.AgentScreenPolicy as P
fun main(){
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
    check(AgentRoute.build(page(nodes),goal,1,listOf("Library"))!!.choices.single().step.label=="Explore")
    check(AgentRoute.build(page(nodes),goal,3,emptyList())==null)
    check(AgentRoute.build(page(nodes),AgentStep("tap","Ravi",""),0,emptyList())==null)
    check(AgentRoute.build(page(nodes+button("Library",7)),goal,0,emptyList())!!.choices.size==1)
    check(AgentRoute.build(page(nodes+button("Other",8).copy(edit=true)),goal,0,emptyList())==null)
    println("Screen planner filters private content, repeated controls and invalid model selections.")
}
