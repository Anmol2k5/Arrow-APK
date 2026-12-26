package dev.arrow.apk

import dev.arrow.apk.AgentChannel.Stage
import dev.arrow.apk.AgentScreenPolicy as P

/** Real goal interpreter, policy, resolver and two-sample postcondition checks. Only the
 * accessible pages, user approval and foreground/signature facts are controlled fixtures. */
private fun playbackFlow(query:String, phrase:String, ambiguous:Boolean=false):Pair<Int,ChannelObjective.Milestone>{
    val plan=checkNotNull(AgentChannel.sequence(phrase))
    check(plan.prefix=="Search YouTube for $query")
    val subject=plan.prefix.removePrefix("Search YouTube for ")
    val goal=ChannelObjective(12,subject,plan.play,0,plan.ranked,plan.namedTitle)
    val pkg=AgentBuddyProof.packageName;val frame=P.Box(0,0,420,800);val window=6
    var clock=100L;var verified=0
    val search=P.Node("r/0","TextView","search_box",P.Box(0,0,420,60),listOf(query),visibleText=query)
    val creator=P.Node("r/1","Button","channel_renderer",P.Box(0,65,420,118),listOf(query),tap=true)
    val title=search.copy(id="channel_header_title")
    val tab=creator.copy(id="channel_tab",labels=listOf("Videos"))
    val sort=creator.copy(path="r/2",id="sort_chip",labels=listOf("Latest"),box=P.Box(0,145,300,190))
    val list=P.Node("r/3","RecyclerView","search_results",P.Box(0,200,420,800),collection=P.CollectionAxis.VERTICAL)
    fun row(i:Int,name:String,id:String="video_renderer")=P.Node("r/3/$i","Button",id,P.Box(5,212+i*70,405,273+i*70),
        listOf(name),tap=true,row=i,column=0)
    val advert=row(0,"Sponsored","promoted_video_renderer");val clip=row(1,"First scene");val clip2=row(2,"Second scene")
    fun page(nodes:List<P.Node>)=P.Page(pkg,window,frame,nodes,clock)
    val creatorGoal=!goal.searchedVideo
    val results=if(creatorGoal)listOf(search,creator) + if(ambiguous)listOf(creator.copy(path="r/5")) else emptyList()
        else listOf(search,list,advert,clip,clip2) + if(ambiguous)listOf(clip2.copy(path="r/3/4")) else emptyList()
    val proof=AgentBuddyProof.Receipt().apply{header(search.box.bottom,search.visibleText==subject);row(creator.box.top)}
    check(AgentBuddyProof.accepts(true,true,pkg,window,P.WindowContext(),query)&&proof.complete())
    check(goal.results(12,subject,window,clock))
    fun perform(review:AgentChannel,after:List<P.Node>){
        val old=review.before
        check(goal.offer(12,review,review.stage,review.name,window,clock))
        clock+=750
        check(goal.consume(12,review,window,clock) && review.claim(clock))
        check(!goal.permitRescan(12,window,clock))
        check(P.authorized(old,page(old.nodes),review.index,"tap",""))
        clock+=350
        check(!review.verified(page(after),clock))
        clock+=550
        check(review.verified(page(after),clock))
        check(goal.observed(12,review,review.stage,review.name,window,clock))
        verified++
    }
    var step=when {
        creatorGoal->AgentChannel.plan(page(results),false,query)
        plan.namedTitle!=null->AgentChannel.searchNamedVideo(page(results),query,plan.namedTitle!!)
        else->AgentChannel.searchVideo(page(results),plan.ranked!!,query)
    }
    if(ambiguous){
        check(step==null)
        check(!goal.permitRescan(13,window,clock) && !goal.permitRescan(12,window+1,clock))
        check(goal.permitRescan(12,window,clock)==goal.searchedVideo && !goal.permitRescan(12,window,clock))
        return verified to goal.milestone
    }
    if(creatorGoal){
        perform(checkNotNull(step),listOf(title,tab))
        step=checkNotNull(AgentChannel.planLatest(page(listOf(title,tab))))
        val selected=tab.copy(selected=true)
        perform(step,listOf(title,selected,sort));step=checkNotNull(step.next)
        val first=row(0,"Workshop tour")
        perform(step,listOf(title,selected,sort.copy(selected=true),list.copy(id="videos"),first));step=checkNotNull(step.next)
    }
    val player=checkNotNull(step)
    check(player.stage==Stage.PLAY && (creatorGoal || player.name=="Second scene"))
    perform(player,listOf(title.copy(id="watch_title",labels=listOf(player.name)),tab.copy(id="play_pause_button",labels=listOf("Pause"))))
    return verified to goal.milestone
}

private fun hostTimings(){
    // Do not include compiler startup; no actual screen capture, Android, ASR, network,
    // model or user-tap latency is measured here. No threshold or fake clock timing.
    val text="Find Solar Workshop's latest video on YouTube and play it"
    val ranked="Search YouTube for solar cells and play the second video"
    fun measure(name:String,iters:Int,op:()->Unit){
        repeat(70){op()};val data=LongArray(iters){val started=System.nanoTime();op();System.nanoTime()-started}.sorted()
        println("warm host JVM $name n=$iters: p50_ns="+data[(iters-1)/2]+", p95_ns="+data[((iters-1)*95)/100])
    }
    measure("typed natural-goal interpretation",400){check(ChannelObjective.interpret(text) is ChannelObjective.Intent.Latest)}
    measure("ranked objective + real grounder/policy/verifier, synthetic pages",180){check(playbackFlow("solar cells",ranked).first==1)}
    measure("composed creator objective + real grounder/policy/verifier, synthetic pages",180){check(playbackFlow("Solar Workshop",text).first==4)}
    println("These deterministic paths have no provider dependency or model request; excludes network/device IO/ASR and human time.")
}
fun main(args:Array<String>){
    if(args.contentEquals(arrayOf("--measure"))){hostTimings();return}

    for(s in listOf("Search YouTube for solar cells and play the third video","Find school on YouTube and then watch the fifth result",
        "YouTube par solar cells search karo aur teesra video chalao","Find a creator on YouTube then play it")){
        check(ChannelObjective.interpret(s)==null && ChannelObjective.unresolvedMediaRequest(s)){s}
    }
    for(s in listOf("Search YouTube for play dough","Open YouTube then open Spotify","Search for cats on Maps",
        "Public playlist on YouTube","Open YouTube then search for chess"))check(!ChannelObjective.unresolvedMediaRequest(s)){s}
    val named=listOf("Find solar cells on YouTube and watch the video titled Second scene",
        "Search YouTube for solar cells then play the video named Second scene",
        "On YouTube, find solar cells and watch the video called Second scene",
        "YouTube par solar cells search karo aur Second scene naam ka video chalao",
        "यूट्यूब पर solar cells सर्च करो फिर Second scene नाम वाला वीडियो चलाओ")
    for(phrase in named){
        check(ChannelObjective.interpret(phrase)==ChannelObjective.Intent.Named("solar cells","Second scene")){phrase}
        check(playbackFlow("solar cells",phrase)==(1 to ChannelObjective.Milestone.COMPLETE))
        check(playbackFlow("solar cells",phrase,true)==(0 to ChannelObjective.Milestone.SELECT_RESULT))
    }
    val miss="Search YouTube for solar cells then play the video named First scene and share"
    check(ChannelObjective.interpret(miss)==null && ChannelObjective.unresolvedMediaRequest(miss))
    checkNamedGrounding()
    val ranked=listOf("Find solar cells on YouTube and play the second video","Search YouTube for solar cells, open the second video",
        "YouTube par solar cells search karo aur doosra video chalao","यूट्यूब पर solar cells सर्च करो फिर दूसरा वीडियो चलाओ")
    for(phrase in ranked) check(playbackFlow("solar cells",phrase)==(1 to ChannelObjective.Milestone.COMPLETE))
    check(playbackFlow("solar cells",ranked.first(),true)==(0 to ChannelObjective.Milestone.SELECT_RESULT))
    for(q in listOf("Copper Workshop","Nisha Astronomy")){
        val utterance="Find $q's latest video on YouTube and play it"
        check(playbackFlow(q,utterance)==(4 to ChannelObjective.Milestone.COMPLETE))
        check(playbackFlow(q,utterance,true)==(0 to ChannelObjective.Milestone.CHANNEL))
    }
    for(bad in listOf("Find solar cells on YouTube and play all results","Find my password on YouTube and play the first video",
        "Search YouTube for solar cells and play the second video then share","When I leave play the first video",
        "Find solar cells on Spotify and play the second video","Play that on YouTube and play the second video"))
        check(ChannelObjective.interpret(bad)==null)
    val q="Tara Science"
    val requested=listOf(
        "Find Tara Science's latest video on YouTube and play it",
        "Find Tara Science’s newest YouTube video and play it",
        "Play Tara Science’s most recent video on YouTube",
        "find Tara Science latest video on youtube and play it.",
        "Find Tara Science s latest video on YouTube and play it",
        "Find the most recent video by Tara Science on YouTube and play it?",
        "Look up the latest YouTube video from Tara Science and start it",
        "Play the latest video from Tara Science on YouTube",
        "Watch the newest YouTube video by Tara Science",
        "On YouTube, watch the most recent video by Tara Science",
        "YouTube par Tara Science ka latest video chalao")
    for(sentence in requested){
        val p=checkNotNull(AgentChannel.sequence(sentence))
        check(p.namedOutcome && p.play && p.prefix=="Search YouTube for $q"){sentence}
    }
    check(AgentChannel.sequence("यूट्यूब पर सीमा विज्ञान का लेटेस्ट वीडियो चलाओ")?.prefix=="Search YouTube for सीमा विज्ञान")
    for(text in listOf("Don't play Tara's latest YouTube video","Play the latest video by Tara on YouTube and subscribe",
        "If mom calls play Tara's latest YouTube video","Find Tara's latest video on YouTube",
        "Play his latest video on YouTube","play the latest YouTube video by my password",
        "Play the latest YouTube video by Tara then buy tea","play the latest video by Tara on Spotify",
        "Play the latest YouTube video by foo@example.com","Play the latest YouTube video by abc\u202edef",
        "Play the latest YouTube video by 123456","Play the latest YouTube video by Tara if it is safe"))
        check(AgentChannel.sequence(text)?.namedOutcome!=true){text}
    for(path in listOf(listOf(Stage.CHANNEL,Stage.VIDEOS,Stage.LATEST,Stage.PLAY),
        listOf(Stage.CHANNEL,Stage.LATEST,Stage.PLAY),listOf(Stage.CHANNEL,Stage.PLAY))){
        val g=ChannelObjective(1,q,true,100);var now=150L
        check(!g.offer(1,Any(),Stage.CHANNEL,q,2,now))
        check(!g.results(1,"Different",2,now) && !g.results(2,q,2,now))
        check(g.results(1,q,2,now) && !g.results(1,q,2,now))
        for(stage in path){
            val key=Any();val name=if(stage==Stage.PLAY)"Today's experiment" else q
            check(!g.offer(1,key,stage,name,3,now))
            if(stage==Stage.CHANNEL)check(!g.offer(1,key,stage,"Similar Name",2,now))
            check(g.offer(1,key,stage,name,2,now++))
            check(!g.offer(1,Any(),stage,name,2,now))
            check(!g.observed(1,key,stage,name,2,now))
            check(!g.consume(1,Any(),2,now) && !g.consume(1,key,3,now))
            check(!g.awaitingEvidence(1,key,2,now))
            check(g.consume(1,key,2,now++) && !g.consume(1,key,2,now))
            check(g.awaitingEvidence(1,key,2,now) && !g.awaitingEvidence(1,Any(),2,now) &&
                !g.awaitingEvidence(1,key,3,now) && !g.awaitingEvidence(1,key,2,90_100))
            check(!g.awaitingSearch(1,q,now))
            check(!g.observed(1,key,stage,"Wrong",2,now) && !g.observed(1,Any(),stage,name,2,now))
            check(g.observed(1,key,stage,name,2,now++) && !g.observed(1,key,stage,name,2,now))
        }
        check(g.milestone==ChannelObjective.Milestone.COMPLETE)
        g.stop();check(g.milestone==ChannelObjective.Milestone.COMPLETE)
    }
    for(stage in listOf(0,1,2,3)){
        val o=ChannelObjective(12,q,false,500);val key=Any()
        if(stage>=1)check(o.results(12,q,3,600))
        if(stage>=2)check(o.offer(12,key,Stage.CHANNEL,q,3,650))
        if(stage>=3)check(o.consume(12,key,3,700))
        o.stop();o.stop()
        check(!o.results(12,q,3,701)&&!o.offer(12,key,Stage.CHANNEL,q,3,701)&&
            !o.consume(12,key,3,701)&&!o.observed(12,key,Stage.CHANNEL,q,3,701))
    }
    val expired=ChannelObjective(1,q,true,3);check(!expired.results(1,q,3,90_003))
    println("ChannelObjective: typed bilingual creator/ranked goals, two unseen creators and full matcher/policy/player chains, ambiguous rows, duplicate/expiry/Stop passed")
}


private fun checkNamedGrounding(){
    val q="stop motion";val name="Workshop Tour";val frame=P.Box(0,0,400,800)
    val header=P.Node("r/0","TextView","search_query",P.Box(0,0,400,70),listOf(q),visibleText=q)
    val list=P.Node("r/1","RecyclerView","search_results",P.Box(0,80,400,799),collection=P.CollectionAxis.VERTICAL)
    fun item(i:Int,title:String,id:String="video_renderer")=P.Node("r/1/$i","Button",id,P.Box(0,90+(i-4)*100,400,180+(i-4)*100),
        listOf(title),tap=true,row=i,column=0)
    val first=item(4,"Wrong Tour");val video=item(5,name);val later=item(7,"Another clip")
    fun page(vararg rows:P.Node,app:String=AgentBuddyProof.packageName,context:P.WindowContext=P.WindowContext())=
        P.Page(app,3,frame,listOf(header,list,*rows),100,context)
    fun select(p:P.Page)=AgentChannel.searchNamedVideo(p,q,"workshop tour")
    check(select(page(first,video,later))?.name==name) // a later segment, nonordinal, exact title
    for(bad in listOf(page(first,later),page(first,video.copy(labels=listOf(name+" Highlights")),later),
        page(first,video.copy(id="promoted_video_renderer"),later),
        page(first,video,later.copy(labels=listOf(name.lowercase()))),page(first,video,later.copy(id="channel_renderer",labels=listOf(name))),
        page(first,video,later.copy(row=null,labels=listOf(name))),page(first,video,later.copy(path=video.path)),
        page(first,video.copy(id="playlist_renderer"),later),
        page(first,video,later.copy(unsafe=true,labels=listOf(name))),
        page(first,video.copy(id="unknown"),later),
        page(first,video.copy(enabled=false),later),
        page(first,video.copy(box=first.box),later),
        page(first,video,later,app="fake.youtube"),
        page(first,video,later,context=P.WindowContext(multiWindow=true)),
        page(first,video,later,context=P.WindowContext(keyboard=frame))))check(select(bad)==null)
    check(AgentChannel.searchNamedVideo(page(first,video,later),"wrong search",name)==null)
    val goal=ChannelObjective(6,q,true,80,null,name)
    check(goal.results(6,q,3,100))
    check(!goal.offer(6,Any(),Stage.PLAY,"Different title",3,101)&&!goal.offer(6,Any(),Stage.CHANNEL,name,3,102))
    val review=checkNotNull(select(page(first,video,later)))
    check(goal.offer(6,review,Stage.PLAY,name,3,103)&&goal.consume(6,review,3,104)&&review.claim(800))
    val player=header.copy(id="watch_title",labels=listOf("Wrong Tour"))
    val pause=video.copy(id="play_pause_button",labels=listOf("Pause"))
    val wrong=P.Page(AgentBuddyProof.packageName,3,frame,listOf(player,pause),900)
    check(!review.verified(wrong,900))
}
