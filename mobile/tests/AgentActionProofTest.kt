package dev.arrow.apk

import dev.arrow.apk.AgentActionProof.Result as R
import dev.arrow.apk.AgentScreenPolicy as P

fun main() {
    checkSearchLegEvidence()
    checkBoundedVideoTitleReader()
    checkPublicDetailSteps()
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
    val lib=browse.copy(id="library",labels=listOf("Library"))
    val libStep=AgentStep("tap","Library","")
    fun checkHeading(ending:List<P.Node>,exact:Boolean){
        val pr=AgentActionProof(page(80,listOf(lib)),0,libStep,100)
        pr.sample(page(200,ending),200)
        check((pr.sample(page(600,ending),600)==R.VERIFIED)==exact)
    }
    val libTitle=result.copy(id="title",labels=listOf("Library"),heading=true)
    checkHeading(listOf(libTitle),true)
    checkHeading(listOf(libTitle.copy(path="r/8/0"),result.copy(path="r/8",unsafe=true)),false)
    checkHeading(listOf(libTitle.copy(box=P.Box(420,820,600,850))),false)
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
    val pause=N("pause_button","ImageButton",text="Pause video")
    val playing=N("watch_player",kids=arrayOf(pause));val phrase="Solar system orbits"
    val md=N("watch_metadata",kids=arrayOf(title))
    var buttons=0
    fun match(vararg nodes:N,expected:String=phrase):Int{
        reads=0;buttons=0
        return AgentVideoTitleReader.matchedPlayer(N(kids=nodes),tree,{true},expected){buttons++;it.text}
    }
    check(match(playing,title)==0&&reads==0) // unrelated standalone result/header does not prove a player title
    check(match(playing,md)==1&&buttons==1&&reads==1)
    check(match(N("watch_player",kids=arrayOf(N("play_button","ImageButton",text="Play video"))),md)==2)
    check(match(playing,md,expected="A different title")==0&&reads==1)
    check(match(playing,md,expected="PIN 123456")==0&&reads==0&&buttons==0)
    check(match(player,md)==0&&reads==0)
    check(match(player,pause,md)==0&&reads==0&&buttons==0) // Standalone page button ≠ player state.
    for(bad in arrayOf(N("ad_badge"),N("sponsored_label"),N("private_badge"),N("watch_title",text=phrase),N("dialog"),N("comment_renderer"),N(owned=false))){
        check(match(playing,md,bad)==0&&reads==0&&buttons==0)
    }
    check(match(N("watch_player",kids=arrayOf(N("play_button","ImageButton",text="Pause video"))),md)==0&&reads==0)
    val consumed=AgentVideoTitleReader.MatchGate(10);check(consumed.sample(11,true){1}==0)
    check(consumed.sample(310,true){1}==0);check(consumed.sample(311,true){1}==1)
    check(consumed.sample(312,true){error("duplicate read")} == -1)
    for(i in 0..3){
        val gate=AgentVideoTitleReader.MatchGate(10);check(gate.sample(12,true){2}==0)
        var meta=false;check(gate.sample(if(i==0)4000 else if(i==1)11 else 330,i!=2){meta=true;1} == -1)
        check(meta==(i==3));check(gate.sample(340,true){error("stale read")} == -1)
    }
}

private fun checkPublicDetailSteps(){
    val frame=P.Box(0,0,400,800)
    for(k in PublicResultStep.Kind.values()){
        val query="Example Venue"
        val f=P.Node("r/0","EditText","search_query",P.Box(0,0,400,80),listOf("Search"),edit=true,value=query)
        val list=P.Node("r/1","RecyclerView","results",P.Box(0,81,400,799),listOf("Search results"),collection=P.CollectionAxis.VERTICAL)
        val row=P.Node("r/1/0","View",k.noun+"_result",P.Box(2,100,399,190),row=0)
        val button=P.Node("r/1/0/0","button","result_title",P.Box(3,102,390,174),listOf(query),tap=true,visibleText=query)
        val category=P.Node("r/1/0/1","TextView","result_kind",P.Box(3,175,390,190),listOf(k.noun),visibleText=k.noun)
        val base=listOf(f,list,row,button,category)
        fun page(ns:List<P.Node>,t:Long=100,win:Int=9,ctx:P.WindowContext=P.WindowContext())=P.Page(k.pkg,win,frame,ns,t,ctx)
        fun resolve(ns:List<P.Node> = base)=PublicResultStep.resolve(page(ns),k,query)
        val s=checkNotNull(resolve())
        check(s.kind==k && s.query==query && !s.verified(page(emptyList()),200))
        check(resolve(base.filter{it!=f}+f.copy(value="Other"))==null)
        check(resolve(base+row.copy(row=1,path="r/1/1")+button.copy(path="r/1/1/0"))==null)
        check(resolve(base+category.copy(path="r/1/0/2",id="ad_badge",labels=listOf("Sponsored")))==null)
        check(resolve(base.filter{it!=category}+category.copy(visibleText=if(k==PublicResultStep.Kind.ARTIST)"album" else "artist"))==null)
        check(resolve(base.filter{it!=row}+row.copy(box=row.box.copy(bottom=820)))==null)
        check(resolve(base+button.copy(path="r/5",id="save_button",labels=listOf("Save"),announcesLoading=true))==null)
        check(PublicResultStep.resolve(page(base,ctx=P.WindowContext(multiWindow=true)),k,query)==null)
        check(s.claim(1000) && !s.claim(1001))
        val title=P.Node("r/2","TextView",k.noun+"_title",P.Box(8,100,300,180),listOf(query),visibleText=query)
        val evidenceId=when(k){PublicResultStep.Kind.ARTIST->"artist_discography";PublicResultStep.Kind.ALBUM->"album_tracks";PublicResultStep.Kind.PLACE->"place_overview"}
        val evidence=P.Node("r/3","View",evidenceId,P.Box(8,185,300,240))
        val detail=listOf(title,evidence)
        check(!s.verified(page(detail,1300),1300))
        check(!s.verified(page(detail,1400),1400))
        check(!s.verified(page(detail,1800,win=10),1800))
        check(!s.verified(page(detail,2000),2000))
        check(!s.verified(page(detail+f,2400),2400))
        check(!s.verified(page(detail,2500),2500))
        check(s.verified(page(detail,2940),2940))
        check(!s.verified(page(detail,3050),3050)) // duplicate proof must never advance a later turn
        check(!s.verified(page(listOf(title),3300),3300))
        check(!s.verified(page(listOf(evidence,title.copy(visibleText="Wrong title")),3900),3900))
        check(!s.verified(page(detail,5900),5900))
        check(resolve()?.claim(12_500)==false)
    }
    check(PublicResultStep.requested("open this artist")==PublicResultStep.Kind.ARTIST)
    check(PublicResultStep.requested("ab album kholo")==PublicResultStep.Kind.ALBUM)
    check(PublicResultStep.requested("अब जगह खोलो")==PublicResultStep.Kind.PLACE)
    check(PublicResultStep.requested("open the place and start navigation")==null)
    checkPublicDetailGoals()
    println("Scoped artist, album and place selection, ambiguous/sponsored/foreign/unstable refusals and detail receipts passed.")
}


/** Exercises both actual production verification stages, with a human-review/native input
 * boundary supplied by controlled pages. No real external app is driven by the tests. */
private fun checkPublicDetailGoals(){
    val frame=P.Box(0,0,400,800)
    val examples=listOf(
        Triple(PublicResultStep.Kind.ARTIST,"Mira Ensemble","Find the artist Mira Ensemble on Spotify and open it"),
        Triple(PublicResultStep.Kind.ALBUM,"Copper Skies","Find Copper Skies on Spotify and open the album"),
        Triple(PublicResultStep.Kind.PLACE,"Amber Museum","Find the place Amber Museum on Maps then show it"),
        Triple(PublicResultStep.Kind.PLACE,"Amber Museum","Open the place Amber Museum on Google Maps"),
        Triple(PublicResultStep.Kind.ARTIST,"Mira Ensemble","Spotify par Mira Ensemble search karo aur artist kholo"),
        Triple(PublicResultStep.Kind.ALBUM,"Copper Skies","Spotify par album Copper Skies kholo"),
        Triple(PublicResultStep.Kind.PLACE,"अम्बर संग्रहालय","मैप्स पर अम्बर संग्रहालय सर्च करो फिर जगह खोलो")
    )
    for((kind,query,words) in examples){
        val goal=PublicDetailGoal(1,checkNotNull(PublicDetailGoal.interpret(words)){words},100)
        check(goal.intent.query==query&&goal.intent.kind==kind){words}
        check(!goal.results(1,kind.pkg,query,7,110))
        check(!goal.beginSearch(1,"other.app",query,110)&&!goal.beginSearch(1,kind.pkg,"Other",110))
        check(goal.beginSearch(1,kind.pkg,query,115)&&!goal.beginSearch(1,kind.pkg,query,116))
        val field=P.Node("r/0","EditText","search_query",P.Box(0,0,400,80),listOf("Search"),edit=true,value=query)
        val list=P.Node("r/1","RecyclerView","results",P.Box(0,81,400,799),listOf("Search results"),collection=P.CollectionAxis.VERTICAL)
        val row=P.Node("r/1/0","View",kind.noun+"_result",P.Box(2,100,399,190),row=0)
        val control=P.Node("r/1/0/0","button","result_title",P.Box(3,102,390,174),listOf(query),tap=true,visibleText=query)
        val type=P.Node("r/1/0/1","TextView","result_kind",P.Box(3,175,390,190),listOf(kind.noun),visibleText=kind.noun)
        val nodes=listOf(field,list,row,control,type)
        fun page(ns:List<P.Node>,t:Long,win:Int=7)=P.Page(kind.pkg,win,frame,ns,t)
        val check=AgentSearchResultCheck(kind.pkg,7,frame,query,120)
        check(check.sample(page(nodes,300),300)==AgentSearchResultCheck.Result.WAIT)
        check(check.sample(page(nodes,650),650)==AgentSearchResultCheck.Result.MATCH)
        check(!goal.results(2,kind.pkg,query,7,650)&&!goal.results(1,kind.pkg,"Other",7,650))
        check(goal.results(1,kind.pkg,query,7,650)&&!goal.results(1,kind.pkg,query,7,651))
        val duplicate=nodes+row.copy(path="r/1/1",row=1)+control.copy(path="r/1/1/0")
        check(PublicResultStep.resolve(page(duplicate,700),kind,query)==null)
        check(!goal.permitRescan(1,kind.pkg,query,8,700)&&goal.permitRescan(1,kind.pkg,query,7,700)&&
            !goal.permitRescan(1,kind.pkg,query,7,701))
        val review=checkNotNull(PublicResultStep.resolve(page(nodes,800),kind,query))
        check(!goal.review(1,review,kind.pkg,query,8,800))
        check(goal.review(1,review,kind.pkg,query,7,800)&&!goal.review(1,Any(),kind.pkg,query,7,801))
        check(!goal.detail(1,review,kind.pkg,7,900))
        check(!goal.approve(1,Any(),kind.pkg,7,1500)&&goal.approve(1,review,kind.pkg,7,1500)&&review.claim(1500))
        check(P.authorized(review.before,page(nodes,1501),review.index,"tap",""))
        check(!goal.awaitingDetail(1,review,kind.pkg,8,1501)&&goal.awaitingDetail(1,review,kind.pkg,7,1501))
        val title=P.Node("r/2","TextView",kind.noun+"_title",P.Box(8,100,300,180),listOf(query),visibleText=query)
        val id=when(kind){PublicResultStep.Kind.ARTIST->"artist_discography";PublicResultStep.Kind.ALBUM->"album_tracks";PublicResultStep.Kind.PLACE->"place_overview"}
        val detail=listOf(title,P.Node("r/3","View",id,P.Box(8,185,300,240)))
        check(!review.verified(page(detail,1800),1800))
        check(review.verified(page(detail,2400),2400))
        check(goal.detail(1,review,kind.pkg,7,2400)&&!goal.detail(1,review,kind.pkg,7,2401))
        check(goal.stage==PublicDetailGoal.Stage.COMPLETE);goal.stop();check(goal.stage==PublicDetailGoal.Stage.COMPLETE)
    }
    val unsafe=listOf("Find the place Amber Museum on Maps and start navigation","Search Spotify for Copper Skies and play the first song",
        "Find the artist Nora on Spotify and send messages","Spotify par Nora search karo phir album chalao",
        "Find the album Blue on Spotify and open the artist","Find the artist Noor on Maps and open it",
        "Find the artist Foo@example.com on Spotify and open it","Find the place my home on Maps and open it","Find the artist A or B on Spotify and open it")
    for(words in unsafe)check(PublicDetailGoal.interpret(words)==null){words}
    for(words in unsafe.take(6))check(PublicDetailGoal.unresolved(words)){words}
    check(PublicDetailGoal.unresolved("Open the artist foo@example.com on Spotify"))
    check(PublicDetailGoal.interpret("Open the artist foo@example.com on Spotify")==null)
    for(words in listOf("Search Maps for Amber Museum","Search Spotify for Copper Skies then open Chrome","Open Spotify","Find music on YouTube"))
        check(!PublicDetailGoal.unresolved(words)){words}
    val intent=checkNotNull(PublicDetailGoal.interpret(examples.first().third))
    for(stage in 0..4){
        val g=PublicDetailGoal(5,intent,10);val r=Any()
        if(stage>0)check(g.beginSearch(5,intent.pkg,intent.query,15))
        if(stage>1)check(g.results(5,intent.pkg,intent.query,2,20))
        if(stage>2)check(g.review(5,r,intent.pkg,intent.query,2,25))
        if(stage>3)check(g.approve(5,r,intent.pkg,2,30))
        g.stop()
        check(!g.awaitingResults(5,intent.pkg,intent.query,35)&&!g.detail(5,r,intent.pkg,2,36))
    }
    val expired=PublicDetailGoal(1,intent,100)
    check(expired.beginSearch(1,intent.pkg,intent.query,120)&&!expired.results(1,intent.pkg,intent.query,1,60_100))
    println("Typed public detail goals: seven multilingual search→witness→review→verified detail flows, identity/ambiguity/expiry/Stop and no navigation/playback fallback passed.")
}

// Production search evidence, using an unfamiliar fixture (no named app adaptation).
private fun checkSearchLegEvidence(){
    val pkg="dev.fixture.library"
    val frame=P.Box(0,0,400,800)
    val field=P.Node("r/0","EditText","search_field",P.Box(0,0,400,70),listOf("Search"),edit=true,value="Blue Lake")
    val heading=P.Node("r/1","TextView","header",P.Box(0,82,400,118),listOf("Results"),heading=true)
    val list=P.Node("r/2","RecyclerView","catalog",P.Box(0,120,400,790),collection=P.CollectionAxis.VERTICAL)
    val row=P.Node("r/2/0","View","item",P.Box(0,122,400,210),row=0,column=0)
    val title=P.Node("r/2/0/0","TextView","title",P.Box(5,125,390,180),visibleText="Blue Lake atlas")
    fun read(vararg nodes:P.Node)=AgentSearchResultCheck.witness(P.Page(pkg,7,frame,nodes.toList(),200),"Blue Lake")
    val proof=checkNotNull(read(field,heading,list,row,title))
    check(proof==read(field,heading,list,row,title))
    check(proof!=read(field,heading,list,row,title.copy(visibleText="Blue Lake hiking")))
    check(proof!=read(field,heading,list,row.copy(row=1),title))
    check(read(field,heading.copy(heading=false),list,row,title)==null)
    check(read(field,heading.copy(path="r/0/1"),list,row,title)==null)
    check(read(field,heading,list.copy(labels=listOf("Recent searches")),row,title)==null)
    check(read(field,heading.copy(tap=true),list,row,title)==null)
    check(read(field,heading,list,row,title.copy(foreignResource=true))==null)
    check(read(field,heading,list,row,title,list.copy(path="r/4"))==null)
    check(!proof.toString().contains("Lake"))
    val empty=heading.copy(labels=listOf("No results"),visibleText="No results")
    fun absent(vararg ns:P.Node)=AgentSearchResultCheck.emptyState(P.Page(pkg,7,frame,ns.toList(),200),"Blue Lake")
    check(absent(field,empty)?.empty==true)
    check(absent(field,empty,list)==null && absent(field,empty,row)==null)
    check(absent(field.copy(value="Old query"),empty)==null)
    check(absent(field,empty.copy(tap=true))==null && absent(field,empty.copy(path="r/2/1"))==null)
    check(absent(field,empty.copy(labels=listOf("No results","Open bank")))==null)
    check(absent(field,empty.copy(visibleText="Try these instead"))==null)
    val quiet=SearchReadiness()
    check(quiet.ready(false,50)&&quiet.clearSamples==1)
    check(!quiet.ready(true,100)&&quiet.clearSamples==0)
    check(!quiet.ready(false,5100)&&!quiet.ready(false,5299))
    check(!quiet.ready(true,5300)&&!quiet.ready(false,5400))
    check(quiet.ready(false,5650)&&quiet.clearSamples==1)
    check(!quiet.ready(false,5650)&&quiet.clearSamples==1)
    quiet.reset();check(quiet.ready(false,6000)&&quiet.clearSamples==1)
    val lease=SearchWindowLease(pkg,7,100)
    check(lease.event(300,7,true,false,9,"dev.fixture.ime"))
    check(lease.event(400,7,true,true,7,pkg))
    check(!lease.event(450,7,true,true,9,"dev.fixture.different"))
    check(!lease.event(470,7,true,true,7,pkg))
    val stop=SearchWindowLease(pkg,7,90)
    stop.revoke();check(!stop.valid(100))
    check(!SearchWindowLease(pkg,7,10).valid(40_010))
    check(!SearchWindowLease(pkg,7,10).event(20,null,false,false,-1,null))
    println("Search proof: explicit adjacent-heading collection, exact stable row/title, window departure and bounded lease cases passed.")
}
