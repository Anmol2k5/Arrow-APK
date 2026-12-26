package dev.arrow.apk
import dev.arrow.apk.AgentScreenPolicy as P

fun main() {
    val pkg = AgentBuddyProof.packageName
    val frame = P.Box(0,0,420,800)
    val query = "Ronnie Gaming"
    check(!AgentChannel.sameSearch(null,null) && !AgentChannel.sameSearch(null,"actual") &&
        !AgentChannel.sameSearch("old",null) && !AgentChannel.sameSearch("old","actual") && AgentChannel.sameSearch(query,query))
    val search = P.Node("r/0","TextView","search_box",frame.copy(bottom=90),listOf(query),visibleText=query)
    val result = P.Node("r/1","Button","channel_renderer",frame.copy(top=120,bottom=200),listOf(query),tap=true)
    fun page(vararg items: P.Node, time: Long = 100L, app: String = pkg, window: Int = 5,
             context: P.WindowContext = P.WindowContext()) = P.Page(app,window,frame,items.toList(),time,context)
    val original = page(search,result)
    fun match() = checkNotNull(AgentChannel.match(original))
    check(match().name == query)
    check(AgentChannel.requested("Open His Channel") && AgentChannel.requested("uska channel kholo"))
    check(!AgentChannel.requested("open channel and subscribe") && !AgentChannel.requested("subscribe"))
    check(AgentChannel.match(page(search.copy(edit=true,value=query,labels=listOf("Search")),result)) != null)
    for (request in listOf(
        "Open YouTube and search Ronnie Gaming then open his channel then play his latest video",
        "YouTube kholo, Ronnie Gaming search karo, uska channel kholo aur uski latest video chalao",
        "YouTube kholo aur Ronnie Gaming search karo aur phir uski latest video play karo",
        "Open YouTube, search Ronnie Gaming, play the latest video"
    )) {
        val plan=checkNotNull(AgentChannel.sequence(request)){request}
        check(plan.play && "Ronnie Gaming" in plan.prefix && "channel" !in plan.prefix){plan.prefix}
    }
    check(AgentChannel.sequence("open his channel and play latest video")?.prefix=="")
    check(AgentChannel.sequence("search Ronnie Gaming then open his channel")?.play==false)
    for(bad in listOf("search Ronnie Gaming","open channel and subscribe","play his latest video and share","open the channel"))
        check(AgentChannel.sequence(bad)==null)
    check(AgentChannel.plan(original,false,"ronnie gaming")?.stage==AgentChannel.Stage.CHANNEL)
    check(AgentChannel.plan(original,false,"Different")==null)
    check(AgentChannel.plan(original,true,query)?.stage==AgentChannel.Stage.CHANNEL)
    check(AgentChannel.plan(original,true,null)==null)
    check(AgentChannel.plan(original,true,"Other")==null)
    val described = result.copy(id="",labels=listOf("Go to channel, Ronnie Gaming"))
    val action = checkNotNull(AgentChannel.match(page(search,described)))
    check(action.actionLabel == described.labels.single() && action.name == query)
    check(AgentChannel.match(page(search,result,described.copy(path="r/2"))) == null)
    val video = result.copy(id="video_renderer")
    val duplicate = result.copy(path="r/2")
    for (bad in listOf(
        page(search,result,duplicate), page(search,result,search.copy(path="r/2")),
        page(search,video), page(search,video,result.copy(path="r/1/0")),
        page(search,result.copy(unsafe=true)),page(search,result.copy(checked=false)),
        page(search,result.copy(labels=listOf("Ronnie Gaming Clips"))),
        page(search,result.copy(id="subscribe")),page(search,result.copy(selected=true)),
        page(search,result,duplicate.copy(role="Dialog",tap=false,labels=emptyList())),
        page(search,result,app="fake.youtube"), page(search,result,context=P.WindowContext(multiWindow=true)),
        page(search,result,context=P.WindowContext(keyboard=frame)), page(result),
        page(search.copy(visibleText="unrelated"),result)
    )) check(AgentChannel.match(bad)==null)
    check(!match().claim(749) && !match().claim(12100))
    val review = match()
    check(!review.reachedChannel())
    check(review.claim(900) && !review.claim(901))
    check(!P.authorized(original,page(search,result.copy(box=frame),time=1000),review.index,"tap",""))
    val title = search.copy(id="channel_header_title")
    val videos = result.copy(id="channel_tab",labels=listOf("Videos"))
    check(!review.verified(page(title,videos,time=1000),1000))
    check(!review.verified(page(title,videos,time=1200),1200))
    check(!review.verified(page(title.copy(labels=listOf("Different")),videos,time=1400),1400))
    check(!review.verified(page(title,videos,time=1600),1600))
    check(review.verified(page(title,videos,time=2000),2000) && review.reachedChannel())
    check(!review.verified(page(title,videos,time=2300,window=7),2300))
    check(!review.verified(page(title,videos,time=7100),7100))
    check(AgentChannel.requested("ab uska channel kholo"))
    check(AgentChannel.playRequested("play his latest video"))
    check(AgentChannel.playRequested("Now play the latest video"))
    check(AgentChannel.playRequested("अब उसका सबसे नया वीडियो चलाओ"))
    check(!AgentChannel.playRequested("ab uska latest video chalao aur like karo"))
    check(!AgentChannel.requested("don't open his channel"))
    check(!AgentChannel.playRequested("play latest video and share"))
    val tab = videos.copy(selected=true)
    val sort = P.Node("r/2","Button","sort_chip",frame.copy(top=210,bottom=240),listOf("Latest"),selected=true)
    val list = P.Node("r/3","RecyclerView","videos",frame.copy(top=250),collection=P.CollectionAxis.VERTICAL)
    val first = P.Node("r/3/0","Button","video_renderer",frame.copy(top=260,bottom=380),
        listOf("Gaming highlights"),tap=true,row=0,column=0)
    // Start from the channel home page. Every screen produces a separate one-use review.
    val openTab = checkNotNull(AgentChannel.planLatest(page(title,videos)))
    check(openTab.stage == AgentChannel.Stage.VIDEOS && openTab.claim(800))
    val idleSort = sort.copy(tap=true,selected=false)
    check(!openTab.verified(page(title,tab,idleSort,time=1200),1200))
    check(openTab.verified(page(title,tab,idleSort,time=1700),1700))
    check(!openTab.verified(page(title,tab,idleSort,time=1790),1790)) // duplicate callback cannot replay verification
    val selectLatest = checkNotNull(openTab.takeNext())
    check(openTab.takeNext()==null)
    check(selectLatest.stage == AgentChannel.Stage.LATEST && selectLatest.claim(2500))
    check(!selectLatest.verified(page(title,tab,sort,list,first,time=3000),3000))
    check(selectLatest.verified(page(title,tab,sort,list,first,time=3500),3500))
    val startVideo = checkNotNull(selectLatest.takeNext())
    check(!selectLatest.verified(page(title,tab,sort,list,first,time=3700),3700) && selectLatest.takeNext()==null)
    check(startVideo.video && startVideo.name==first.labels.single() && startVideo.claim(4400))
    check(!startVideo.claim(4450))
    val changed = checkNotNull(AgentChannel.planLatest(page(title,videos)))
    check(changed.claim(800))
    for (t in listOf(1100L,1600L)) {
        check(!changed.verified(page(title.copy(labels=listOf("Someone else")),tab,idleSort,time=t),t))
        check(changed.next==null)
    }
    check(AgentChannel.planLatest(page(title,tab,idleSort,idleSort.copy(path="r/5")))==null)
    check(AgentChannel.planLatest(page(title,tab,sort,list,first.copy(row=2)))==null)
    check(AgentChannel.planLatest(page(title,tab,sort,list,first))?.video==true)
    check(AgentChannel.plan(page(title,tab,sort,list,first),true,"Wrong creator")==null)
    check(AgentChannel.plan(page(title,tab,sort,list,first),true,query)?.name=="Gaming highlights")
    val play = checkNotNull(AgentChannel.latest(page(title,tab,sort,list,first)))
    check(play.video && play.name=="Gaming highlights" && play.claim(1100))
    for (bad in listOf(page(title,tab,sort,list,first.copy(row=1)),
            page(title,tab,sort.copy(selected=false),list,first),
            page(title,tab,sort.copy(labels=listOf("Popular")),list,first),
            page(title,videos,sort,list,first),
            page(title,tab,sort,list,first.copy(id="sponsored")),
            page(title,tab,sort,list,first,first.copy(path="r/3/1",labels=listOf("Other"))))) {
        check(AgentChannel.latest(bad)==null)
    }
    val popular=sort.copy(path="r/22",labels=listOf("Popular"),selected=true)
    val shorts=tab.copy(path="r/11",labels=listOf("Shorts"),selected=true)
    check(AgentChannel.planLatest(page(title,tab,sort,popular,list,first))==null)
    check(AgentChannel.planLatest(page(title,tab,sort,shorts,list,first))==null)
    check(AgentChannel.planLatest(page(title,tab,sort,popular.copy(selected=false),list,first))?.video==true)
    val playing = title.copy(id="watch_title",labels=first.labels)
    val pause = videos.copy(id="play_pause_button",labels=listOf("Pause"))
    check(!play.verified(page(playing,pause.copy(labels=listOf("Play")),time=1400),1400))
    for (bad in listOf(
            page(playing,pause,pause.copy(path="r/22",id="play_button",labels=listOf("Play")),time=1500),
            page(playing,pause.copy(tap=false),time=1510),
            page(playing,pause.copy(labels=listOf("Pause","Play")),time=1520),
            page(playing,pause.copy(id="play_button"),time=1530),
            page(playing.copy(enabled=false),pause,time=1540))) {
        check(!play.verified(bad,bad.time))
    }
    check(!play.verified(page(playing,pause,time=1800),1800))
    check(play.verified(page(playing,pause,time=2350),2350))
    // Mixed ordered search results: skip only distinguishable ads/channel/playlist when
    // the person explicitly asked for a VIDEO; a generic ordinal never skips positions.
    val results=list.copy(id="search_results")
    fun item(i:Int,id:String,name:String)=first.copy(path="r/3/$i",row=i,id=id,labels=listOf(name),
        box=P.Box(6,256+i*76,404,325+i*76))
    val sponsored=item(0,"promoted_video_renderer","Sponsor")
    val creator=item(1,"channel_renderer","Public creator")
    val clip=item(2,"video_renderer","First public clip")
    val mix=item(3,"playlist_renderer","List of clips")
    val clip2=item(4,"video_item","Second public clip")
    fun selected(pick:AgentChannel.ResultPick,vararg items:P.Node)=AgentChannel.searchVideo(page(search,results,*items),pick,query)
    val firstVideo=AgentChannel.ResultPick.FIRST_VIDEO;val secondVideo=AgentChannel.ResultPick.SECOND_VIDEO
    val firstAny=AgentChannel.ResultPick.FIRST_RESULT;val secondAny=AgentChannel.ResultPick.SECOND_RESULT
    val mixed=arrayOf(sponsored,creator,clip,mix,clip2)
    check(selected(firstVideo,*mixed)?.name=="First public clip")
    check(selected(secondVideo,*mixed)?.name=="Second public clip")
    check(selected(firstAny,*mixed)==null && selected(secondAny,*mixed)==null)
    check(selected(secondAny,item(0,"playlist_item","Play list"),item(1,"video_title","Test title"))?.name=="Test title")
    for(bad in listOf(arrayOf(sponsored,clip),arrayOf(sponsored,creator,clip,clip),
            arrayOf(item(0,"unknown","Mystery"),creator,clip),
            arrayOf(sponsored,creator.copy(unsafe=true),clip),
            arrayOf(sponsored,creator,clip.copy(box=clip.box.copy(top=240)))))check(selected(firstVideo,*bad)==null)
    check(AgentChannel.searchVideo(page(search,results,*mixed),firstVideo,"Wrong query")==null)
    check(AgentChannel.searchVideo(page(search,results,*mixed,context=P.WindowContext(keyboard=frame)),firstVideo,query)==null)
    val loading=P.Node("r/7","android.widget.ProgressBar","progress",P.Box(0,1,25,10),announcesLoading=true)
    check(selected(firstVideo,*mixed,loading)==null)
    val disguised=item(0,"video_card","Misleading clip")
    val badge=P.Node("r/3/0/0","TextView","ad_badge",disguised.box,labels=listOf("Sponsored"))
    check(selected(firstVideo,disguised,badge)==null)
    check(AgentChannel.match(page(search,result.copy(path="r/1/0"),result.copy(id="ad_container",tap=false)))==null)
    for(word in listOf("ab doosra wala kholo","open the second result"))check(AgentChannel.resultRequested(word)==secondAny)
    check(AgentChannel.resultRequested("अब दूसरा वीडियो चलाओ")==secondVideo)
    check(AgentChannel.resultRequested("open first result and subscribe")==null)
    val stopped=pause.copy(id="play_pause_button",labels=listOf("Play"))
    val resume=checkNotNull(AgentChannel.player(page(playing,stopped),AgentChannel.Stage.RESUME));check(resume.claim(1000))
    check(!resume.verified(page(playing,pause,time=1200),1200))
    check(!resume.verified(page(playing,pause,badge,time=1600),1600))
    check(!resume.verified(page(playing,pause,time=2010),2010))
    check(resume.verified(page(playing,pause,time=2500),2500))
    val next=stopped.copy(path="r/8",id="next_button",labels=listOf("Next"))
    val upcoming=playing.copy(path="r/9",id="up_next_title",labels=listOf("Next scene"))
    check(AgentChannel.player(page(playing,pause,next),AgentChannel.Stage.NEXT)==null)
    check(AgentChannel.player(page(playing,pause,next,upcoming,upcoming.copy(path="r/10")),AgentChannel.Stage.NEXT)==null)
    val nextReview=checkNotNull(AgentChannel.player(page(playing,pause,next,upcoming),AgentChannel.Stage.NEXT))
    check(nextReview.name=="Next scene" && nextReview.claim(1100))
    check(!nextReview.verified(page(playing,pause,time=1400),1400))
    val changedTitle=playing.copy(labels=upcoming.labels)
    check(!nextReview.verified(page(changedTitle,pause,time=1800),1800))
    check(nextReview.verified(page(changedTitle,pause,time=2300),2300))
    check(AgentChannel.playerRequested("resume video")==AgentChannel.Stage.RESUME && AgentChannel.playerRequested("agla video chalao")==AgentChannel.Stage.NEXT)
    check(AgentChannel.playerRequested("resume app")==null)
    check(AgentChannel.player(page(playing,pause),AgentChannel.Stage.RESUME)==null)
    check(AgentChannel.player(page(playing,stopped,badge),AgentChannel.Stage.RESUME)==null)
    val previous=next.copy(id="previous_video_button",labels=listOf("Previous"))
    val earlier=upcoming.copy(id="previous_video_title",labels=listOf("Earlier clip"))
    check(AgentChannel.playerRequested("पिछला वीडियो चलाओ")==AgentChannel.Stage.PREVIOUS)
    check(AgentChannel.playerRequested("play previous video and share")==null)
    check(AgentChannel.player(page(playing,pause,previous),AgentChannel.Stage.PREVIOUS)==null)
    check(AgentChannel.player(page(playing,pause,previous,upcoming),AgentChannel.Stage.PREVIOUS)==null)
    check(AgentChannel.player(page(playing,pause,previous,earlier,earlier.copy(path="r/12")),AgentChannel.Stage.PREVIOUS)==null)
    val priorClip=checkNotNull(AgentChannel.player(page(playing,pause,previous,earlier),AgentChannel.Stage.PREVIOUS))
    check(priorClip.name=="Earlier clip" && priorClip.claim(1100) && !priorClip.claim(1110))
    check(!priorClip.verified(page(playing,pause,time=1400),1400))
    val earlierTitle=playing.copy(labels=earlier.labels)
    check(!priorClip.verified(page(earlierTitle,stopped,time=1500),1500))
    check(!priorClip.verified(page(earlierTitle,pause,time=1800),1800))
    check(priorClip.verified(page(earlierTitle,pause,time=2300),2300))
    val pauseReview=checkNotNull(AgentChannel.player(page(playing,pause),AgentChannel.Stage.PAUSE))
    check(pauseReview.claim(1150))
    check(!pauseReview.verified(page(playing,pause,time=1500),1500))
    check(!pauseReview.verified(page(playing,stopped,time=1700),1700))
    check(pauseReview.verified(page(playing,stopped,time=2400),2400))
    check(AgentChannel.player(page(playing,stopped),AgentChannel.Stage.PAUSE)==null)
    val up=stopped.copy(id="player_back_button",labels=listOf("Navigate up"))
    check(AgentChannel.backRequested("ab back jao") && !AgentChannel.backRequested("go back then delete"))
    val back=checkNotNull(AgentChannel.back(page(playing,up),query,false))
    check(back.stage==AgentChannel.Stage.BACK_RESULTS && back.claim(1000))
    check(!back.verified(page(playing,up,time=1450),1450))
    check(!back.verified(page(search.copy(labels=listOf("Other"),visibleText="Other"),results,*mixed,time=1700),1700))
    check(!back.verified(page(search,results,*mixed,time=2300),2300))
    check(back.verified(page(search,results,*mixed,time=2800),2800))
    check(AgentChannel.back(page(playing,up,up.copy(path="r/11")),query,false)==null)
    check(AgentChannel.back(page(playing,up.copy(labels=listOf("Share"))),query,false)==null)
    check(AgentChannel.back(page(playing,up,badge),query,false)==null)
    println("Scoped native player Pause and local Back, wrong results/duplicate controls and postcondition checks passed.")
    println("Mixed result selection, same-window scoped player resume/next, ad/ambiguous/stale refusal passed.")
    println("Latest video: selected Videos and Latest, first row and matching player controls passed.")
    println("Channel follow-up: exact result, ambiguity, stale scope, one-use review and destination proof passed.")
}
