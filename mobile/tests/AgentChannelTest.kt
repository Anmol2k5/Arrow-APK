package dev.arrow.apk
import dev.arrow.apk.AgentScreenPolicy as P

fun main() {
    val pkg = AgentBuddyProof.packageName
    val frame = P.Box(0,0,420,800)
    val query = "Ronnie Gaming"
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
    check(review.claim(900) && !review.claim(901))
    check(!P.authorized(original,page(search,result.copy(box=frame),time=1000),review.index,"tap",""))
    val title = search.copy(id="channel_header_title")
    val videos = result.copy(id="channel_tab",labels=listOf("Videos"))
    check(!review.verified(page(title,videos,time=1000),1000))
    check(!review.verified(page(title,videos,time=1200),1200))
    check(!review.verified(page(title.copy(labels=listOf("Different")),videos,time=1400),1400))
    check(!review.verified(page(title,videos,time=1600),1600))
    check(review.verified(page(title,videos,time=2000),2000))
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
    val selectLatest = checkNotNull(openTab.next)
    check(selectLatest.stage == AgentChannel.Stage.LATEST && selectLatest.claim(2500))
    check(!selectLatest.verified(page(title,tab,sort,list,first,time=3000),3000))
    check(selectLatest.verified(page(title,tab,sort,list,first,time=3500),3500))
    val startVideo = checkNotNull(selectLatest.next)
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
    println("Latest video: selected Videos and Latest, first row and matching player controls passed.")
    println("Channel follow-up: exact result, ambiguity, stale scope, one-use review and destination proof passed.")
}
