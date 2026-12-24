package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentActionProof.Result as R

/** Real planner and proof code; no Android API dispatch or real-app claims. */
fun main(){
    val frame=P.Box(0,0,300,600)
    fun button(label:String,path:String="r/1")=P.Node(path,"Button","nav",P.Box(1,2,32,56),listOf(label),tap=true)
    val explore=button("Explore")
    val direct=button("Search","r/2")
    val field=P.Node("r/3","EditText","query",P.Box(1,70,260,111),listOf("Search"),edit=true,value="")
    fun page(t:Long,vararg nodes:P.Node, context:P.WindowContext=P.WindowContext(),win:Int=1)=
        P.Page("com.instagram.android",win,frame,nodes.toList(),t,context)
    val goal=AgentStep("type","Search","Arijit Singh")
    val plan=AgentPlan(listOf(goal))
    val intro=page(100,explore)
    val step=checkNotNull(plan.evaluate(intro,0).suggestion)
    check(!step.advances && step.step.label=="Explore")
    check(AgentAutomation(intro.pkg,plan).candidate(intro,0)==null)
    check(plan.evaluate(intro,1).suggestion==null)
    check(plan.evaluate(page(100,explore,explore.copy(path="r/4")),0).suggestion==null)
    check(plan.evaluate(page(100,explore,direct,direct.copy(path="r/5")),0).suggestion==null)
    // A container may expose its uniquely labelled child as a real button.
    val child=direct.copy(path="r/2/0",role="TextView",tap=false)
    val opener=page(150,direct.copy(labels=emptyList()),child)
    check(AgentPlanner.propose(goal,opener,0)?.step?.label=="Search")
    fun searchProof()=AgentActionProof(intro,step.index,step.step,150,true,goal)
    val p=searchProof()
    check(p.sample(page(251,direct),251)==R.WAIT)
    check(p.sample(page(552,direct),552)==R.VERIFIED)
    check(p.exposedSearchEntry)
    check(plan.evaluate(page(600,direct),1).suggestion==null)
    plan.observedSearchEntry(page(552,direct))
    check(plan.evaluate(page(600,direct),1).suggestion?.let{!it.advances && it.step.label=="Search"}==true)
    check(plan.evaluate(page(13000,direct),1).suggestion==null)
    check(plan.evaluate(page(600,direct,win=4),1).suggestion==null)
    val p2=searchProof()
    check(p2.sample(page(251,field),251)==R.WAIT)
    check(p2.sample(page(552,field),552)==R.VERIFIED)
    check(searchProof().sample(page(251,direct,win=7),251)==R.UNRESOLVED)
    check(searchProof().sample(page(251,direct,context=P.WindowContext(true)),251)==R.UNRESOLVED)
    val dup=searchProof()
    check(dup.sample(page(251,direct,direct.copy(path="r/5")),251)==R.WAIT)
    check(dup.sample(page(552,direct,direct.copy(path="r/5")),552)==R.WAIT)
    val unrelated=searchProof()
    check(unrelated.sample(page(251,button("Library")),251)==R.WAIT)
    check(unrelated.sample(page(552,button("Library")),552)==R.WAIT)

    // Exact named destinations must be fresh, stable, unambiguous headings.
    val heading=P.Node("r/6","TextView","page_title",P.Box(0,0,200,48),listOf("Explore"),heading=true)
    fun named()=AgentActionProof(intro,0,AgentStep("tap","Explore",""),150)
    val evidence=named()
    check(evidence.sample(page(300,heading),300)==R.WAIT)
    check(evidence.sample(page(580,heading),580)==R.VERIFIED)
    for(negative in listOf(listOf(heading.copy(heading=false)),listOf(heading.copy(unsafe=true)),
        listOf(heading,heading.copy(path="r/7")))){
        val bad=named()
        check(bad.sample(page(300,*negative.toTypedArray()),300)==R.WAIT)
        check(bad.sample(page(580,*negative.toTypedArray()),580)!=R.VERIFIED)
    }
    val stale=named()
    check(stale.sample(page(300,heading),300)==R.WAIT)
    check(stale.sample(page(580,heading,win=8),580)==R.UNRESOLVED)

    // A transient ad/loading page cannot release the next action even if stable.
    val next=AgentActionProof(intro,0,AgentStep("tap","Explore",""),150,nextStep=goal)
    check(next.sample(page(300,button("Next")),300)==R.WAIT)
    check(next.sample(page(650,button("Next")),650)==R.WAIT)
    check(next.sample(page(900,field),900)==R.WAIT)
    check(next.sample(page(1250,field),1250)==R.NAVIGATION_CHANGE)
    val prefilled=field.copy(value=goal.text)
    check(!plan.alreadyMet(page(20,prefilled,context=P.WindowContext(true))))
    check(!plan.verifyExisting(page(20,prefilled),page(600,prefilled,context=P.WindowContext(false,frame))))
    val spotify="com.spotify.music"
    val songs=P.Node("r/4","RecyclerView","items",P.Box(0,140,280,540),listOf("Search results"),
        collection=P.CollectionAxis.VERTICAL)
    val row=P.Node("r/4/1","View","item",P.Box(1,160,271,240),emptyList(),row=0,tap=true)
    val title=P.Node("r/4/1/1","TextView","title",row.box,listOf("Live: Arijit Singh concert"),visibleText="Live: Arijit Singh concert")
    val validNodes=listOf(prefilled,songs,row,title)
    fun music(t:Long,nodes:List<P.Node> = validNodes,context:P.WindowContext=P.WindowContext(),pkg:String=spotify)=
        P.Page(pkg,1,frame,nodes,t,context)
    fun checker(pkg:String=spotify)=AgentSearchResultCheck(pkg,1,frame,goal.text,20)
    val pass=checker()
    check(pass.sample(music(50),50)==AgentSearchResultCheck.Result.WAIT)
    check(pass.sample(music(305),305)==AgentSearchResultCheck.Result.MATCH)
    check(pass.sample(music(605),605)==AgentSearchResultCheck.Result.UNVERIFIED)
    for(bad in listOf(
        listOf(prefilled,songs,row,title.copy(path="r/5")),
        listOf(prefilled,songs,row,title.copy(visibleText="Arijit Singham")),
        listOf(prefilled,songs,row,title.copy(unsafe=true)),
        listOf(prefilled,songs,row.copy(row=null),title),
        listOf(prefilled.copy(value="New search"),songs,row,title),
        validNodes+prefilled.copy(path="r/7"),
        validNodes+songs.copy(path="r/7"), validNodes+row.copy(path="r/4/2"),
        validNodes+button("Suggestions"),listOf(prefilled,songs.copy(labels=listOf("History")),row,title)
    )){
        val check=checker()
        check(check.sample(music(50,bad),50)==AgentSearchResultCheck.Result.WAIT)
        check(check.sample(music(505,bad),505)==AgentSearchResultCheck.Result.WAIT)
    }
    val shifting=checker()
    check(shifting.sample(music(50),50)==AgentSearchResultCheck.Result.WAIT)
    check(shifting.sample(music(505,nodes=validNodes-title),505)==AgentSearchResultCheck.Result.WAIT)
    check(shifting.sample(music(850),850)==AgentSearchResultCheck.Result.WAIT)
    check(shifting.sample(music(1280),1280)==AgentSearchResultCheck.Result.MATCH)
    check(checker().sample(music(1700,context=P.WindowContext(true)),1700)==AgentSearchResultCheck.Result.UNVERIFIED)
    check(checker().sample(music(4200),4200)==AgentSearchResultCheck.Result.UNVERIFIED)
    check(checker().sample(music(1700,pkg="com.fake.target"),1700)==AgentSearchResultCheck.Result.UNVERIFIED)
    check(checker().sample(music(200,context=P.WindowContext(false,frame)),200)==AgentSearchResultCheck.Result.WAIT)
    check(checker("com.android.chrome").sample(music(700,pkg="com.android.chrome"),700)==AgentSearchResultCheck.Result.UNVERIFIED)
    println("V14 reviewed semantic search recovery and independent destination proofs passed.")
}

/** Used by the Java voice route test with the real one-shot Kotlin list verifier. */
internal fun routeListPage(pkg:String,time:Long,query:String):P.Page {
    val row=P.Box(1,160,271,240)
    return P.Page(pkg,1,P.Box(0,0,300,600),listOf(
        P.Node("r/3","EditText","query",P.Box(1,70,260,111),listOf("Search"),edit=true,value=query),
        P.Node("r/4","RecyclerView","items",P.Box(0,140,280,540),listOf("Search results"),
            collection=P.CollectionAxis.VERTICAL),
        P.Node("r/4/1","View","item",row,row=0,tap=true),
        P.Node("r/4/1/1","TextView","title",row,listOf(query),visibleText=query)
    ),time)
}
