package dev.arrow.apk

import dev.arrow.apk.AgentActionProof.Result as R
import dev.arrow.apk.AgentScreenPolicy as P

fun main() {
    checkBoundedVideoTitleReader()
    val frame=P.Box(0,0,300,500)
    fun page(t:Long, nodes:List<P.Node>, win:Int=4, pkg:String="dev.arrow.catalog", bounds:P.Box=frame)=
        P.Page(pkg,win,bounds,nodes,t)
    val browse=P.Node("r/0","button","browse",frame,listOf("Browse books"),tap=true)
    val result=P.Node("r/0","label","results",frame,listOf("Books"))
    val field=P.Node("r/1","edit","search",frame,listOf("Search"),edit=true,value="")
    val row=P.Node("r/1/0","row","row",frame.copy(top=80),listOf("Moon"))
    val list=P.Node("r/1","list","list",frame,forward=true)
    val tap=AgentStep("tap","Browse books","")
    fun proof()=AgentActionProof(page(80,listOf(browse)),0,tap,100)
    fun resultProof(switch:P.Node)=AgentActionProof(page(80,listOf(switch)),0,tap,100)
    val navigation=proof()
    check(navigation.sample(page(200,listOf(result)),200)==R.WAIT)
    check(navigation.sample(page(300,listOf(result)),300)==R.WAIT)
    check(navigation.sample(page(640,listOf(result)),640)==R.NAVIGATION_CHANGE)
    check(navigation.sample(page(800,listOf(result)),800)==R.UNRESOLVED)
    val actuallyToggled=resultProof(browse.copy(checked=false))
    val on=browse.copy(checked=true)
    check(actuallyToggled.sample(page(300,listOf(on)),300)==R.WAIT)
    check(actuallyToggled.sample(page(650,listOf(on)),650)==R.VERIFIED)
    val unstable=proof()
    check(unstable.sample(page(200,listOf(result)),200)==R.WAIT)
    val changed=result.copy(labels=listOf("Another page"))
    check(unstable.sample(page(500,listOf(changed)),500)==R.WAIT)
    check(unstable.sample(page(750,listOf(result)),750)==R.WAIT)
    check(unstable.sample(page(4101,listOf(result)),4101)==R.UNRESOLVED)
    for (wrong in listOf(
        page(201,listOf(result),win=5),
        page(201,listOf(result),pkg="dev.arrow.otherapp"),
        page(201,listOf(result),bounds=frame.copy(bottom=320)),
        page(100,listOf(result)),
        page(999,listOf(result)),
        null,
    )) check(proof().sample(wrong,300)==R.UNRESOLVED)

    // Same frame bounds are possible after a 180-degree rotation or a display reconfiguration.
    val portrait=P.WindowContext(rotation=0,screenWidth=300,screenHeight=500)
    val startPage=P.Page("dev.arrow.catalog",4,frame,listOf(browse),80,portrait)
    for(ctx in listOf(portrait.copy(rotation=2),portrait.copy(screenWidth=301),portrait.copy(screenHeight=501))){
        val rotated=AgentActionProof(startPage,0,tap,100)
        check(rotated.sample(P.Page(startPage.pkg,4,frame,listOf(result),200,ctx),200)==R.UNRESOLVED)
    }
    val stateOnly=P.Node("r/2","android.widget.ProgressBar","progress",frame,emptyList(),
        announcesLoading=P.loadingAnnouncement("लोड हो रहा है…"))
    check(AgentActionProof.loading(page(200,listOf(result,stateOnly))))
    val privateParent=stateOnly.copy(path="r/7",role="android.view.View",unsafe=true,announcesLoading=false)
    check(!AgentActionProof.loading(page(200,listOf(result,privateParent,stateOnly.copy(path="r/7/3")))))
    check(!AgentActionProof.loading(page(200,listOf(result,stateOnly.copy(box=P.Box(-20,-20,-10,-10))))))

    check(!AgentActionProof.loading(page(200,listOf(result,stateOnly.copy(role="android.widget.SeekBar")))))
    check(!AgentActionProof.loading(page(200,listOf(result,stateOnly.copy(announcesLoading=false)))))
    for(caption in listOf("Loading…","खोज परिणाम लोड हो रहे हैं","कृपया प्रतीक्षा करें।")){
        val progress=P.Node("r/2","android.widget.ProgressBar","loading",frame,listOf(caption))
        val pending=proof()
        for(t in listOf(200L,550L,900L))check(pending.sample(page(t,listOf(result,progress)),t)==R.WAIT)
        check(pending.sample(page(1100,listOf(result)),1100)==R.WAIT)
        check(pending.sample(page(1400,listOf(result)),1400)==R.NAVIGATION_CHANGE)
    }
    val spinner=P.Node("r/2","android.widget.ProgressBar","pending",frame,listOf("Loading"))
    val busyPage=page(80,listOf(spinner))
    val wait=AgentLoadingWait(busyPage,100)
    check(wait.sample(page(250,listOf(spinner)),250)==AgentLoadingWait.Result.WAIT)
    check(wait.sample(page(600,listOf(result)),600)==AgentLoadingWait.Result.WAIT)
    check(wait.sample(page(900,listOf(spinner)),900)==AgentLoadingWait.Result.WAIT)
    check(wait.sample(page(1200,listOf(result)),1200)==AgentLoadingWait.Result.WAIT)
    check(wait.sample(page(1550,listOf(result)),1550)==AgentLoadingWait.Result.CLEARED)
    check(wait.sample(page(1900,listOf(result)),1900)==AgentLoadingWait.Result.STOP)
    for(case in listOf(null,page(180,listOf(result),win=99),page(5101,listOf(result)),page(90,listOf(result.copy(role="android.app.Dialog"))))){
        check(AgentLoadingWait(busyPage,100).sample(case,case?.time?.coerceAtLeast(101)?:250)==AgentLoadingWait.Result.STOP)
    }
    val slider=P.Node("r/2","android.widget.ProgressBar","level",frame,listOf("Volume"))
    val notBusy=proof()
    check(notBusy.sample(page(200,listOf(result,slider)),200)==R.WAIT)
    check(notBusy.sample(page(600,listOf(result,slider)),600)==R.NAVIGATION_CHANGE)

    val type=AgentStep("type","Search","Moon")
    fun typing()=AgentActionProof(page(80,listOf(field)),0,type,100)
    val exact=typing()
    val desired=field.copy(value="Moon")
    check(exact.sample(page(200,listOf(desired)),200)==R.WAIT)
    check(exact.sample(page(600,listOf(desired)),600)==R.VERIFIED)
    val wrongText=typing()
    val notDesired=field.copy(value="Sun")
    check(wrongText.sample(page(200,listOf(notDesired)),200)==R.WAIT)
    check(wrongText.sample(page(650,listOf(notDesired)),650)==R.WAIT)

    val forward=AgentStep("forward","","")
    val scrolling=AgentActionProof(page(80,listOf(list,row)),0,forward,100)
    val moved=row.copy(box=row.box.copy(top=50))
    check(scrolling.sample(page(200,listOf(list,moved)),200)==R.WAIT)
    check(scrolling.sample(page(650,listOf(list,moved)),650)==R.VERIFIED)

    val searchTap=AgentStep("tap","Search","")
    val searchButton=browse.copy(labels=listOf("Search"))
    val search=AgentActionProof(page(80,listOf(searchButton)),0,searchTap,100,true,type)
    check(search.sample(page(200,listOf(field)),200)==R.WAIT)
    check(search.sample(page(650,listOf(field)),650)==R.VERIFIED)
    println("Agent proof checks fresh stable navigation, exact operations, unsafe scopes and no replay.")
}

/** Source access counters are important: dropping a private title from the final
 * answer would not be sufficient if it had already been read. */
private fun checkBoundedVideoTitleReader(){
    class N(val id:String="",val cls:String="android.view.View",val owned:Boolean=true,
        val visible:Boolean=true,val blocked:Boolean=false,val text:String?=null,vararg val kids:N)
    val pkg=AgentBuddyProof.packageName
    check(AgentVideoTitleReader.knownResourceOwner("$pkg:id/watch_title",pkg))
    check(AgentVideoTitleReader.knownResourceOwner("android:id/content",pkg))
    check(!AgentVideoTitleReader.knownResourceOwner("android:id/alertTitle",pkg))
    check(!AgentVideoTitleReader.knownResourceOwner("org.foreign:id/watch_title",pkg))
    check(!AgentVideoTitleReader.knownResourceOwner("android:id/buttonPanel",pkg))
    var reads=0;var classified=0
    val tree=object:AgentVideoTitleReader.Tree<N>{
        override fun meta(n:N)=AgentVideoTitleReader.Meta(n.id,n.cls,n.owned,n.visible,n.blocked)
        override fun childCount(n:N)=n.kids.size
        override fun child(n:N,i:Int)=n.kids.getOrNull(i)
        override fun title(n:N):CharSequence? { reads++;return n.text }
    }
    fun classify(s:String):String?{classified++;return "solar".takeIf { s=="Solar system orbits" }}
    val player=N("watch_player"); val title=N("watch_title",text="Solar system orbits")
    fun attempt(vararg nodes:N,active:()->Boolean={true})=run{
        reads=0;classified=0;AgentVideoTitleReader.infer(N(kids=nodes),tree,active,::classify)
    }
    check(attempt(player,title)=="solar" && reads==1 && classified==1)
    check(attempt(player,N("watch_metadata",kids=arrayOf(N("title",text="Solar system orbits"))))=="solar")
    // Never read a feed result and never treat a coincidental list title as a watch title.
    check(attempt(player,N("title",text="Solar system orbits"))==null && reads==0)
    check(attempt(title)==null && reads==0)
    // Detection occurs even when a sensitive field/modal is ordered AFTER a plausible title.
    for(unsafe in listOf(N(cls="android.app.AlertDialog"),N("consent_sheet"),N("credit_card_number"),
        N("root",blocked=true),N("alertTitle"),N("buttonPanel"),N("email_input"),N(owned=false))){
        check(attempt(player,title,unsafe)==null && reads==0 && classified==0)
    }
    check(attempt(player,N(visible=false,kids=arrayOf(title)))==null && reads==0)
    check(attempt(player,title,title)==null && reads==0) // cyclic / duplicate handle.
    check(attempt(player,title,N("player_title",text="Different"))==null && classified==0)
    check(attempt(player,N("watch_title",text="passcode 2345"))==null && classified==0)
    check(attempt(player,N("watch_title",text="x".repeat(181)))==null && classified==0)
    check(attempt(player,title,N("big",kids=Array(81){N()}))==null && reads==0)
    check(attempt(player,title,active={false})==null && reads==0)
    var liveChecks=0
    check(attempt(player,title,active={++liveChecks<=3})==null && reads==0)
    check(attempt(player,title,active={reads==0})==null && classified==0)
}
