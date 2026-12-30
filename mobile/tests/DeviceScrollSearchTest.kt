package dev.arrow.apk
/** Runs the real recovery controller, one-use review gate and independent directional scroll
 * postcondition against a synthetic app. No Android dispatch or third-party app claim. */
fun main() {
    val pkg="dev.arrow.unfamiliarcatalog";val box=DeviceBounds(0,0,380,640)
    val g=DeviceScrollSearch.Goal("Library",DeviceActionType.SCROLL_FORWARD)
    var cases=0
    fun expect(v:Boolean){check(v){"Failed recovery assertion #${cases+1}"};cases++}
    fun page(id:String,t:Long,fp:String,pos:Int=0,visible:Boolean=false):DeviceObservation{
        val ids=(1..2).map{"$id:$it"}
        val list=DeviceElement("$id:0",pkg,1,"list",box,resourceId="list",className="androidx.recyclerview.widget.RecyclerView",
            childIds=ids,scrollable=true,actions=setOf("SCROLL_FORWARD","SCROLL_BACKWARD"))
        val rows=ids.mapIndexed {i,n-> DeviceElement(n,pkg,1,"text",DeviceBounds(10,180+i*90-pos,320,225+i*90-pos),
            label=listOf("Photos","Videos")[i],resourceId="item",className="android.widget.TextView",parentId=list.id) }
        val dest=DeviceElement("$id:3",pkg,1,"button",DeviceBounds(0,332,390-20,400),label="Library",resourceId="library",
            actions=setOf("TAP"),clickable=true)
        return DeviceObservation(id,pkg,1,box,t,fp,listOf(list)+rows+(if(visible) listOf(dest) else emptyList()),widthPx=380,heightPx=640)
    }
    val a=page("a",1100,"A")
    fun start()=checkNotNull(DeviceScrollSearch.start("s",a,g,1100))
    val s=start();val q=(s.observe("s",a,1100) as DeviceScrollSearch.Step.Review).request
    expect(q.type==g.direction && q.targetElementId=="a:0" && q.targetPackage==pkg)
    // A new sample cannot act as human approval. Gate returns a distinct, single-use ticket.
    var now=1000L;val policy=DeviceActionPolicy{now}
    expect(policy.startFromNativeUser("s",pkg));now=1100
    val ticket=checkNotNull(policy.stage(q,a).ticket);now=1400
    val checked=page("review",1400,"A")
    expect(policy.approveFromNativeUser(ticket,q,checked))
    val lease=checkNotNull(policy.consume(ticket,q,checked));expect(policy.isCurrent(lease))
    policy.finish(lease);expect(policy.consume(ticket,q,checked)==null)
    val poll=DeviceActionVerifier.Poll(q,a,true,1401,{false})
    expect(poll.sample(page("post",1600,"B",35,true),1605)==null)
    val receipt=checkNotNull(poll.sample(page("post2",2000,"B",35,true),2005))
    expect(receipt.verified && s.reply(receipt,2005));expect(!s.reply(receipt,2006))
    expect(s.observe("s",page("seen",2100,"B",35,true),2105)==DeviceScrollSearch.Step.Stabilize)
    expect(s.observe("s",page("seen2",2500,"B",35,true),2505)==DeviceScrollSearch.Step.Found)
    expect(s.confirmedScrolls==1 && !s.current(2505))
    fun verifiedLeg()=start().also { seek->
        val issued=(seek.observe("s",a,1100) as DeviceScrollSearch.Step.Review).request
        expect(seek.reply(receipt.copy(actionId=issued.actionId),2005))
    }
    val delayed=verifiedLeg()
    // Even if the old rows satisfy the predicate while loading, no next input/success is issued.
    expect(delayed.observe("s",page("load",2100,"loading",35,true).copy(loading=true),2101)==DeviceScrollSearch.Step.AwaitList)
    expect(delayed.observe("s",page("clear",2200,"B",35,true),2201)==DeviceScrollSearch.Step.AwaitList)
    expect(delayed.observe("s",page("ready",2500,"B",35,true),2501)==DeviceScrollSearch.Step.Stabilize)
    expect(delayed.observe("s",page("confirmed-goal",2800,"B",35,true),2801)==DeviceScrollSearch.Step.Found)
    val privateWait=verifiedLeg()
    expect(privateWait.observe("s",page("private",2200,"loading").copy(loading=true,protected=true),2201) is DeviceScrollSearch.Step.Stop)
    val timeoutWait=verifiedLeg()
    expect(timeoutWait.observe("s",page("wait1",2100,"loading").copy(loading=true),2101)==DeviceScrollSearch.Step.AwaitList)
    expect(timeoutWait.observe("s",page("wait2",5110,"loading").copy(loading=true),5111) is DeviceScrollSearch.Step.Stop)
    val falseProof=start();val f=(falseProof.observe("s",a,1100) as DeviceScrollSearch.Step.Review).request
    expect(!falseProof.reply(receipt.copy(actionId=f.actionId,evidence=listOf("semantic_fingerprint_changed")),1910))
    expect(falseProof.observe("s",page("x",2000,"C"),2001) is DeviceScrollSearch.Step.Stop)
    val duplicate=start();duplicate.observe("s",a,1100)
    expect(duplicate.observe("s",page("r",1500,"B"),1505) is DeviceScrollSearch.Step.Stop)
    val moved=start();val m=page("dest",1200,"X",visible=true)
    expect(moved.observe("s",m,1205)==DeviceScrollSearch.Step.Stabilize)
    val target=m.elements.last()
    expect(moved.observe("s",page("r",1500,"Y"),1500) is DeviceScrollSearch.Step.Stop)
    val dup=m.copy(elements=m.elements+target.copy(id="dest:4"))
    expect(start().observe("s",dup,1200) is DeviceScrollSearch.Step.Stop)
    for(bad in listOf(a.copy(windowId=9),a.copy(rotation=1),a.copy(protected=true),a.copy(keyboardVisible=true),
            a.copy(elements=a.elements+target.copy(id="a:9",role="dialog")),a.copy(elements=a.elements+target.copy(id="a:9",role="progress",label="Loading")),
            a.copy(elements=a.elements+target.copy(id="a:8",packageName="other")),a.copy(multiWindow=true),
            a.copy(elements=a.elements+a.elements.first().copy(id="a:8")),a.copy(elements=a.elements.dropLast(1))))
        expect(start().observe("s",bad,1100) is DeviceScrollSearch.Step.Stop)
    val stopped=start();stopped.cancel()
    expect(stopped.observe("s",a,1100) is DeviceScrollSearch.Step.Stop)
    expect(start().observe("new-session",a,1100) is DeviceScrollSearch.Step.Stop)
    expect(start().observe("s",a,60000) is DeviceScrollSearch.Step.Stop)
    val cap=start()
    for(i in 0..2){
        val obs=page("a$i",1100L+i*600,"F$i",i*15)
        val req=(cap.observe("s",obs,obs.createdAtMs) as DeviceScrollSearch.Step.Review).request
        expect(cap.reply(receipt.copy(actionId=req.actionId,beforeObservationId=obs.id,afterObservationId="p$i"),obs.createdAtMs+500))
    }
    expect(cap.observe("s",page("end",3800,"D",40),3801) is DeviceScrollSearch.Step.Stop)
    for(cmd in listOf("scroll down until you see Library","Scroll down to the Library tab","neeche scroll karo jab tak library dikhe","नीचे स्क्रॉल करो जब तक लाइब्रेरी दिखे"))
        expect(DeviceScrollSearch.spoken(cmd)==g)
    expect(DeviceScrollSearch.spoken("scroll up until Photos appears")==DeviceScrollSearch.Goal("Photos",DeviceActionType.SCROLL_BACKWARD))
    for(cmd in listOf("do not scroll down until Library appears","scroll down until balance appears","scroll down to Library then send","scroll left until Videos"))
        expect(DeviceScrollSearch.spoken(cmd)==null)
    // One spoken direction shares the same real list-verifier logic as a bounded seek.
    // Two labels inside one clickable row must never count as two moving rows.
    for (words in listOf("scroll down","Please scroll down!","Thoda neeche scroll karo","नीचे स्क्रॉल करो।"))
        expect(DeviceScrollSearch.singleDirection(words)==DeviceActionType.SCROLL_FORWARD)
    expect(DeviceScrollSearch.singleDirection("ऊपर स्क्रॉल करो")==DeviceActionType.SCROLL_BACKWARD)
    for (words in listOf("do not scroll down","scroll down then send","scroll down until you see Library","scroll left"))
        expect(DeviceScrollSearch.singleDirection(words)==null)
    fun nested(o:DeviceObservation):DeviceObservation{
        val list=o.elements.first()
        val rows=o.elements.drop(1).mapIndexed{i,n->n.copy(role="button",className="android.widget.FrameLayout",resourceId="item",
            label="",clickable=true,childIds=listOf("${o.id}:${3+i}"))}
        val children=o.elements.drop(1).mapIndexed{i,n->n.copy(id="${o.id}:${3+i}",resourceId="title",parentId=rows[i].id)}
        return o.copy(elements=listOf(list)+rows+children)
    }
    val wrappers=nested(a)
    val once=checkNotNull(DeviceScrollSearch.single("s",wrappers,DeviceActionType.SCROLL_FORWARD,1120))
    expect(once.targetElementId==a.elements.first().id)
    val movedRows=nested(page("new",1450,"B",40))
    expect(DeviceActionVerifier.verify(once,wrappers,movedRows,true,1200,1455){false}.verified)
    // Animated descendant moved but the parent did not: never treated as a scroll.
    val labelsOnly=movedRows.copy(elements=movedRows.elements.mapIndexed{i,n->if(i in 1..2)n.copy(bounds=wrappers.elements[i].bounds) else n})
    expect(!DeviceActionVerifier.verify(once,wrappers,labelsOnly,true,1200,1455){false}.verified)
    val sharedRow=wrappers.copy(elements=wrappers.elements.mapIndexed{i,n->when(i){
        1->n.copy(childIds=listOf("a:3","a:4"));2->n.copy(childIds=emptyList());4->n.copy(parentId="a:1");else->n}})
    expect(DeviceScrollSearch.single("s",sharedRow,DeviceActionType.SCROLL_FORWARD,1120)==null)
    for(bad in listOf(wrappers.copy(windowId=-1),wrappers.copy(keyboardVisible=true),wrappers.copy(protected=true),
        wrappers.copy(elements=wrappers.elements+wrappers.elements[0].copy(id="a:10"))))
        expect(DeviceScrollSearch.single("s",bad,DeviceActionType.SCROLL_FORWARD,1120)==null)
    expect(DeviceScrollSearch.single("s",wrappers,DeviceActionType.TAP,1120)==null &&
        DeviceScrollSearch.single("s",wrappers,DeviceActionType.SCROLL_BACKWARD,3400)==null)
    // Entirely synthetic, unfamiliar package: two side-by-side lists. Source order,
    // labels and unchanged sidebar movement do not establish the user's scroll target.
    fun panes(id:String,t:Long,fp:String,dy:Int=0,otherDy:Int=0):DeviceObservation {
        val base=page(id,t,fp,dy)
        val left=base.elements.mapIndexed{i,e->e.copy(
            bounds=if(i==0)DeviceBounds(0,0,171,640) else e.bounds.copy(right=161),focused=i==1)}
        val right=listOf(DeviceElement("$id:4",pkg,1,"list",DeviceBounds(184,0,380,640),resourceId="library_list",
            className=left.first().className,scrollable=true,childIds=listOf("$id:5","$id:6"),actions=left.first().actions),
            DeviceElement("$id:5",pkg,1,"button",DeviceBounds(200,80-otherDy,360,130-otherDy),label="Library",
                resourceId="library",className="android.widget.Button",parentId="$id:4",clickable=true,actions=setOf("TAP")),
            DeviceElement("$id:6",pkg,1,"text",DeviceBounds(200,220-otherDy,360,260-otherDy),label="Explore",
                resourceId="tab",className="android.widget.TextView",parentId="$id:4"))
        return base.copy(elements=right+left)
    }
    val split=panes("split",1100,"start")
    val rq=checkNotNull(DeviceScrollSearch.single("s",split,g.direction,1110))
    expect(rq.targetElementId=="split:0")
    val unchanged=panes("u",1450,"sidebar-only",otherDy=30)
    expect(!DeviceActionVerifier.verify(rq,split,unchanged,true,1201,1452){false}.verified)
    val changed=panes("m",1500,"active",dy=32)
    expect(DeviceActionVerifier.verify(rq,split,changed,true,1201,1502){false}.verified)
    fun mutate(o:DeviceObservation,fn:(DeviceElement)->DeviceElement)=o.copy(elements=o.elements.map(fn))
    fun notOffered(o:DeviceObservation)=DeviceScrollSearch.single("s",o,g.direction,1110)==null
    expect(notOffered(mutate(split){it.copy(focused=false)}))
    expect(notOffered(mutate(split){if(it.id.endsWith(":5"))it.copy(focused=true) else it}))
    expect(notOffered(mutate(split){if(it.focused)it.copy(parentId=null) else it}))
    expect(notOffered(mutate(split){if(it.id.endsWith(":0"))it.copy(childIds=listOf("split:2")) else it}))
    expect(notOffered(mutate(split){if(it.focused)it.copy(parentId=it.id,childIds=listOf(it.id)) else it}))
    expect(notOffered(mutate(split){if(it.focused)it.copy(editable=true) else it}))
    expect(notOffered(mutate(split){if(it.id.endsWith(":4"))it.copy(resourceId="list") else it}))
    expect(notOffered(mutate(split){if(it.id.endsWith(":0"))it.copy(actions=emptySet()) else it}))
    expect(notOffered(mutate(split){if(it.focused)it.copy(visible=false) else it}))
    // Nearest containing scroll surface, not outer recycler or a sibling.
    val outer=DeviceElement("split:8",pkg,1,"list",box,resourceId="container",scrollable=true,
        className="android.widget.ScrollView",childIds=listOf("split:0","split:4"),actions=setOf("SCROLL_FORWARD"))
    val nestedSplit=split.copy(elements=split.elements.map{if(it.scrollable)it.copy(parentId=outer.id) else it}+outer)
    expect(DeviceScrollSearch.single("s",nestedSplit,g.direction,1110)?.targetElementId=="split:0")
    // A matching labelled sidebar control is not a finding inside the chosen pane.
    val seek=checkNotNull(DeviceScrollSearch.start("s",split,g,1105))
    val scroll=(seek.observe("s",split,1105) as DeviceScrollSearch.Step.Review).request
    expect(scroll.targetElementId=="split:0")
    val pp=DeviceActionVerifier.Poll(scroll,split,true,1201,{false})
    expect(pp.sample(changed,1502)==null)
    val proof=checkNotNull(pp.sample(panes("m2",1800,"active",dy=32),1802))
    expect(seek.reply(proof,1802))
    val switched=mutate(panes("next",2000,"again",dy=32)){it.copy(focused=it.id.endsWith(":5"))}
    expect(seek.observe("s",switched,2002) is DeviceScrollSearch.Step.Stop)
    // A focus change after review cannot spend the staged grant. A new target needs new review.
    var ms=1000L;val gate=DeviceActionPolicy{ms};expect(gate.startFromNativeUser("s",pkg))
    ms=1100;val t0=checkNotNull(gate.stage(rq,split).ticket);ms=1250
    expect(!gate.approveFromNativeUser(t0,rq,mutate(panes("fs",1250,"start")){it.copy(focused=it.id.endsWith(":5"))}))
    fun blurred(id:String,t:Long,fp:String="panes")=mutate(panes(id,t,fp)){it.copy(focused=false)}
    val noFocus=blurred("i",1100)
    fun newChoice()=checkNotNull(DeviceScrollSearch.PaneChoice.offer("s",noFocus,g.direction,1105))
    val menu=newChoice()
    expect(menu.labels==listOf("library list · middle right","list · middle left"))
    val second=blurred("j",1400)
    val selected=checkNotNull(menu.choose(1,"s",second,1410))
    expect(selected.observationId=="j" && selected.targetElementId=="j:0" &&
        selected.type==DeviceActionType.SCROLL_FORWARD && selected.arguments.isEmpty())
    expect(menu.choose(0,"s",second,1411)==null)
    expect(newChoice().choose(-1,"s",second,1410)==null)
    expect(newChoice().choose(0,"different-session",second,1410)==null)
    expect(newChoice().choose(0,"s",noFocus,1410)==null)
    expect(newChoice().choose(0,"s",blurred("j",1100),1410)==null)
    expect(newChoice().choose(0,"s",second,9150)==null)
    expect(newChoice().choose(0,"s",blurred("j",1400,"layout after dialog"),1410)==null)
    for(bad in listOf(second.copy(rotation=1),second.copy(multiWindow=true),second.copy(protected=true),
        second.copy(keyboardVisible=true),second.copy(windowId=9),second.copy(elements=second.elements.reversed()),
        mutate(second){if(it.scrollable && it.resourceId=="library_list")it.copy(resourceId="list") else it})){
        expect(newChoice().choose(0,"s",bad,1410)==null)
    }
    expect(DeviceScrollSearch.PaneChoice.offer("s",noFocus,DeviceActionType.TAP,1105)==null)
    // Real seek controller, policy and verifier on a focusless split-screen fixture.
    // Library is visible in the right pane; choosing the left must not "find" that sibling.
    val chooser=newChoice()
    val leftSeek=checkNotNull(chooser.chooseForSearch(1,"s",second,1410,g))
    expect(chooser.choose(0,"s",second,1411)==null)
    val leftRq=(leftSeek.observe("s",second,1410) as DeviceScrollSearch.Step.Review).request
    expect(leftRq.targetElementId=="j:0")
    val panePoll=DeviceActionVerifier.Poll(leftRq,second,true,1450,{false})
    fun shifted(id:String,at:Long)=mutate(panes(id,at,"moved",dy=32)){it.copy(focused=false)}
    expect(panePoll.sample(shifted("snap1",1520),1525)==null)
    val proved=checkNotNull(panePoll.sample(shifted("snap2",1810),1814))
    expect(leftSeek.reply(proved,1815) && leftSeek.confirmedScrolls==1 && !leftSeek.reply(proved,1816))
    fun foundHere(id:String,at:Long)=mutate(shifted(id,at)){n->if(n.id.endsWith(":1"))
        n.copy(role="button",className="android.widget.Button",label="Library",clickable=true,actions=setOf("TAP")) else n}.copy(fingerprint="found")
    expect(leftSeek.observe("s",foundHere("later",1850),1855)==DeviceScrollSearch.Step.Stabilize)
    expect(leftSeek.observe("s",foundHere("confirmed",2130),2135)==DeviceScrollSearch.Step.Found)
    expect(!leftSeek.current(2136))
    // Choice of the other pane yields only a confirmed discovery, never an implicit tap or scroll.
    val rightSeek=checkNotNull(newChoice().chooseForSearch(0,"s",second,1410,g))
    expect(rightSeek.observe("s",second,1410)==DeviceScrollSearch.Step.Stabilize)
    expect(rightSeek.observe("s",blurred("confirmed-right",1750),1755)==DeviceScrollSearch.Step.Found)
    expect(rightSeek.confirmedScrolls==0)
    expect(newChoice().chooseForSearch(0,"s",second,1410,g.copy(direction=DeviceActionType.SCROLL_BACKWARD))==null)
    for(bad in listOf(
        mutate(blurred("lost",1500)){if(it.id.endsWith(":4"))it.copy(resourceId="different") else it},
        mutate(blurred("focuschanged",1500)){it.copy(focused=it.id.endsWith(":5"))},
        mutate(blurred("moved",1500)){if(it.id.endsWith(":0"))it.copy(bounds=it.bounds.copy(right=160)) else it},
        blurred("dialog",1500).copy(keyboardVisible=true),blurred("window",1500).copy(windowId=7))){
        val local=checkNotNull(newChoice().chooseForSearch(1,"s",second,1410,g))
        expect(local.observe("s",bad,1510) is DeviceScrollSearch.Step.Stop && !local.current(1511))
    }
    val cancelledSeek=checkNotNull(newChoice().chooseForSearch(1,"s",second,1410,g))
    cancelledSeek.cancel()
    expect(cancelledSeek.observe("s",second,1411) is DeviceScrollSearch.Step.Stop)
    // Human pane selection and native action approval are deliberately separate.
    var time=1000L;val freshGate=DeviceActionPolicy{time};expect(freshGate.startFromNativeUser("s",pkg))
    time=1410;val decision=freshGate.stage(selected,second)
    expect(decision.status==DeviceStatus.CONFIRMATION_REQUIRED && decision.ticket!=null)
    expect(freshGate.consume(checkNotNull(decision.ticket),selected,blurred("k",1450))==null)
    run {
    // Native risk-based consent is optional and cannot be serialized or reassigned to model output.
    fun bordered(id:String,t:Long,fp:String,pos:Int=0,title:String="Home"):DeviceObservation {
        val p=page(id,t,fp,pos)
        val list=p.elements.first().copy(bounds=p.elements.first().bounds.copy(top=65))
        val header=DeviceElement("$id:8",pkg,1,"text",DeviceBounds(12,5,180,54),label=title,
            resourceId="toolbar_title",className="android.widget.TextView")
        return p.copy(elements=listOf(list)+p.elements.drop(1)+header)
    }
    val a=bordered("a",1100,"A")
    fun boundedTrial()=checkNotNull(DeviceScrollSearch.start("s",a,g,1100)).let{
        it to (it.observe("s",a,1100) as DeviceScrollSearch.Step.Review).request}

    val (auto,firstScroll)=boundedTrial()
    expect(auto.offersBoundedScroll(firstScroll,a,1110) && !auto.hasBoundedScroll(firstScroll,a,1110))
    expect(!auto.claimBoundedScroll(firstScroll,a,1111) && !auto.enableBoundedScrollFromUser(firstScroll.copy(),a,1111))
    expect(auto.enableBoundedScrollFromUser(firstScroll,a,1112) && !auto.enableBoundedScrollFromUser(firstScroll,a,1113))
    expect(!auto.hasBoundedScroll(firstScroll,a.copy(loading=true),1113) && !auto.hasBoundedScroll(firstScroll,a.copy(keyboardVisible=true),1113))
    expect(!auto.hasBoundedScroll(firstScroll.copy(type=DeviceActionType.TAP),a,1113))
    var asc=1000L;val policy=DeviceActionPolicy{asc}
    expect(policy.startFromNativeUser("s",pkg));asc=1130
    val ticket=checkNotNull(policy.stage(firstScroll,a).ticket)
    val rebound=bordered("refresh",1140,"A");asc=1145
    expect(policy.approveBoundedScroll(ticket,firstScroll,rebound,a,auto))
    val lease=checkNotNull(policy.consume(ticket,firstScroll,rebound));expect(policy.isCurrent(lease))
    expect(!auto.claimBoundedScroll(firstScroll,a,1146) && !policy.approveBoundedScroll(ticket,firstScroll,rebound,a,auto))
    policy.finish(lease)
    val vPoll=DeviceActionVerifier.Poll(firstScroll,a,true,1146,{false})
    expect(vPoll.sample(bordered("v1",1300,"B",35),1301)==null)
    val vProof=checkNotNull(vPoll.sample(bordered("v2",1560,"B",35),1561))
    auto.onVerifiedPoll(firstScroll,vProof,vPoll)
    expect(auto.reply(vProof,1562))
    val nextFrame=bordered("v3",1600,"B",35)
    val nextScroll=(auto.observe("s",nextFrame,1602) as DeviceScrollSearch.Step.Review).request
    expect(auto.hasBoundedScroll(nextScroll,nextFrame,1603) && !auto.hasBoundedScroll(firstScroll,a,1603))
    var nextTime=1000L;val nextGate=DeviceActionPolicy{nextTime};expect(nextGate.startFromNativeUser("s",pkg))
    nextTime=1610;val secondTicket=checkNotNull(nextGate.stage(nextScroll,nextFrame).ticket)
    val changedPane=bordered("changed",1620,"X",35);nextTime=1622
    expect(!nextGate.approveBoundedScroll(secondTicket,nextScroll,changedPane,nextFrame,auto))
    expect(nextGate.consume(secondTicket,nextScroll,changedPane)==null)
    auto.cancel();expect(!auto.boundedScrollEnabled() && !auto.claimBoundedScroll(nextScroll,nextFrame,1630))
    val (unverified,unknown)=boundedTrial();expect(unverified.enableBoundedScrollFromUser(unknown,a,1120))
    expect(unverified.claimBoundedScroll(unknown,a,1121))
    expect(!unverified.reply(vProof.copy(actionId=unknown.actionId,status=DeviceStatus.EXECUTED_UNVERIFIED,verified=false),1562))
    expect(!unverified.current(1563))
    // Same package/window/recycler ID/geometry and even a deliberately constant fixture
    // fingerprint do NOT identify the old fragment when its public page header changes.
    fun scopedAfterFirst():DeviceScrollSearch{
        val (seek,req)=boundedTrial()
        expect(seek.enableBoundedScrollFromUser(req,a,1120) && seek.claimBoundedScroll(req,a,1121))
        val proof=DeviceActionVerifier.Poll(req,a,true,1146,{false})
        expect(proof.sample(bordered("p1",1300,"same",35),1301)==null)
        val result=checkNotNull(proof.sample(bordered("p2",1560,"same",35),1561))
        seek.onVerifiedPoll(req,result,proof);expect(seek.reply(result,1562))
        return seek
    }
    val replaced=scopedAfterFirst()
    expect(replaced.observe("s",bordered("different-fragment",1620,"same",35,"Videos"),1621) is DeviceScrollSearch.Step.Stop)
    expect(!replaced.boundedScrollEnabled())
    expect(scopedAfterFirst().observe("s",bordered("new-state",1620,"changed",35),1621) is DeviceScrollSearch.Step.Stop)
    val missingHeader=page("noheader",1100,"A")
    val seekNoHeader=checkNotNull(DeviceScrollSearch.start("s",missingHeader,g,1100))
    val manual=(seekNoHeader.observe("s",missingHeader,1100) as DeviceScrollSearch.Step.Review).request
    expect(!seekNoHeader.offersBoundedScroll(manual,missingHeader,1101))
    // Signed-looking receipt copies alone must not authorize the next preauthorised step.
    val (noPoll,unbound)=boundedTrial()
    expect(noPoll.enableBoundedScrollFromUser(unbound,a,1120) && noPoll.claimBoundedScroll(unbound,a,1121))
    expect(!noPoll.reply(vProof.copy(actionId=unbound.actionId),1562))
    val (expired,expReq)=boundedTrial();expect(expired.enableBoundedScrollFromUser(expReq,a,1120))
    expect(!expired.claimBoundedScroll(expReq,a,46_101))
    val (fabricated,fakeReq)=boundedTrial();expect(fabricated.enableBoundedScrollFromUser(fakeReq,a,1120))
    expect(!fabricated.reply(vProof.copy(actionId=fakeReq.actionId),1562)) // never claimed; no linked dispatch
    }
    // Unknown public catalogue: none of these item names are in Arrow's public
    // control vocabulary. Exercise the actual native Page -> redacted projection
    // -> review proposal -> post-observation movement proof without releasing text.
    fun anonymous(id:String,at:Long,first:Int):DeviceObservation{
        val parent=AgentScreenPolicy.Node("r","androidx.recyclerview.widget.RecyclerView","list",
            AgentScreenPolicy.Box(0,0,320,420),forward=true,backward=true,
            collection=AgentScreenPolicy.CollectionAxis.VERTICAL)
        val children=(0..3).map {position ->
            val index=first+position
            AgentScreenPolicy.Node("r/$position","android.widget.TextView","item",
                AgentScreenPolicy.Box(0,position*100,320,position*100+90),
                labels=listOf("Fictional mineral "+('A'.code+index%26).toChar()),
                row=index,column=0)
        }
        val data=AgentScreenPolicy.Page("org.example.unseen_cabinet",7,AgentScreenPolicy.Box(0,0,320,420),
            listOf(parent)+children,at,AgentScreenPolicy.WindowContext(false,null,0,320,420))
        return checkNotNull(DeviceScreenProjection.snapshot(data,emptyMap(),true,id))
    }
    val aa=anonymous("an",3010,14)
    expect(aa.elements.first().verticalCollection && aa.elements.drop(1).map{it.singleColumnRow}==listOf(14,15,16,17))
    expect(aa.elements.drop(1).all{it.label.isEmpty() && it.description.isEmpty()} && "mineral" !in aa.toString() &&
        aa.elements.drop(1).all{it.actions.isEmpty()})
    val ar=checkNotNull(DeviceScrollSearch.single("s",aa,g.direction,3020))
    val bb=anonymous("bn",3300,15)
    fun proofI(o:DeviceObservation,r:DeviceActionRequest=ar,notify:Boolean=true,from:Int?=null,
               sourcePkg:String=aa.packageName,sourceWindow:Int=aa.windowId,direction:Int?=null,
               eventTime:Long=3200):DeviceActionResult{
        val poll=DeviceActionVerifier.Poll(r,aa,true,3100,{false})
        val first=from ?: o.elements.mapNotNull{it.singleColumnRow}.minOrNull() ?: 0
        if(notify)poll.scrollEvent(sourcePkg,sourceWindow,"androidx.recyclerview.widget.RecyclerView",
            first,first+3,100,direction ?: if(r.type==DeviceActionType.SCROLL_FORWARD)100 else -100,
            eventTime,3100,3250,3250)
        // Real reducer requires two stable independently acquired observations
        // and only returns timeout after its finite sample budget on rejected evidence.
        for(step in 0..7){
            val at=3300L+300L*step
            val id=o.id+"-"+step
            fun rebind(x:String)=id+x.removePrefix(o.id)
            val current=o.copy(id=id,createdAtMs=at,elements=o.elements.map{e->
                e.copy(id=rebind(e.id),parentId=e.parentId?.let(::rebind),childIds=e.childIds.map(::rebind))})
            poll.sample(current,at+1)?.let{return it}
        }
        error("Verifier did not terminate within budget")
    }
    expect(!proofI(bb,notify=false).verified) // silent dataset refresh ≠ reviewed scroll
    expect(!proofI(bb,from=2).verified) // event belongs to another visible range
    expect(!proofI(bb,sourcePkg="org.example.wrong").verified)
    expect(!proofI(bb,sourceWindow=99).verified)
    expect(!proofI(bb,eventTime=3099).verified)
    expect(!proofI(bb,direction=-1).verified)
    val changes=mutableListOf<Boolean>();var failClose=true
    val failedSub=DeviceActionVerifier.ScrollEventScope{enable->changes+=enable
        if(enable)throw IllegalStateException("Android did not acknowledge") else !failClose}
    expect(!failedSub.begin(false) && changes.isEmpty())
    expect(!failedSub.begin(true) && changes==listOf(true,false))
    expect(!failedSub.begin(true) && changes==listOf(true,false))
    failClose=false;failedSub.close();failedSub.close()
    expect(changes==listOf(true,false,false))
    val normal=mutableListOf<Boolean>()
    val subscription=DeviceActionVerifier.ScrollEventScope{enable->normal+=enable;true}
    expect(subscription.begin(true) && !subscription.begin(true))
    subscription.close();subscription.close();expect(normal==listOf(true,false))
    val cancelledPoll=DeviceActionVerifier.Poll(ar,aa,true,3100,{true})
    expect(!cancelledPoll.acceptsScrollSignals() && cancelledPoll.sample(bb,3350)?.status==DeviceStatus.CANCELLED)
    val neverDispatched=DeviceActionVerifier.Poll(ar,aa,false,3100,{false})
    expect(!neverDispatched.acceptsScrollSignals() && neverDispatched.sample(bb,3350)?.executed==false)
    val ai=proofI(bb)
    expect(ai.verified && "visible_native_collection_range_shifted" in ai.evidence)
    val reverseAr=checkNotNull(DeviceScrollSearch.single("s",aa,DeviceActionType.SCROLL_BACKWARD,3020))
    expect(proofI(anonymous("bn",3300,13),reverseAr).verified)
    expect(!proofI(anonymous("bn",3300,13)).verified)
    expect(!proofI(anonymous("bn",3300,19)).verified) // no overlap
    expect(!proofI(anonymous("bn",3300,17)).verified) // only one common frame
    expect(!proofI(anonymous("bn",3300,14)).verified) // merely rebound rows
    expect(!proofI(mutate(bb){if(it.singleColumnRow==16)it.copy(singleColumnRow=15) else it}).verified)
    expect(!proofI(mutate(bb){if(it.singleColumnRow==16)it.copy(singleColumnRow=null) else it}).verified)
    expect(!proofI(mutate(bb){if(it.singleColumnRow==16)it.copy(className="android.widget.Button") else it}).verified)
    expect(!proofI(mutate(bb){if(it.singleColumnRow==16)it.copy(bounds=it.bounds.copy(top=it.bounds.top+7,bottom=it.bounds.bottom+7)) else it}).verified)
    expect(!proofI(mutate(bb){if(it.singleColumnRow==16)it.copy(label="Search") else it}).verified)
    expect(!proofI(mutate(bb){if(it.scrollable)it.copy(verticalCollection=false) else it}).verified)
    expect(!proofI(mutate(bb){if(it.scrollable)it.copy(resourceId="other") else it}).verified)
    // Test the real Page -> device projection, not a pre-populated DTO: the
    // ambiguous generic "Scroll" label must stay suppressed while explicitly
    // identified native panes remain eligible through the visible pane card.
    val pb=AgentScreenPolicy.Box(0,0,360,540)
    fun group(sameId:Boolean=false,owned:Boolean=true):AgentScreenPolicy.Page{
        val paneRows=(0..1).flatMap {idx->
            val l=180*idx
            val pane=AgentScreenPolicy.Node("root/$idx","androidx.recyclerview.widget.RecyclerView",
                if(idx==0 || sameId)"catalog_list" else "library_list",AgentScreenPolicy.Box(l,0,l+170,480),
                appOwnedId=owned,forward=true,backward=true,collection=AgentScreenPolicy.CollectionAxis.VERTICAL)
            val rows=listOf("Photos","Videos").mapIndexed {j,n->AgentScreenPolicy.Node("root/$idx/$j","android.widget.TextView","item",
                AgentScreenPolicy.Box(l,20+j*120,l+150,110+j*120),labels=listOf(n))}
            listOf(pane)+rows
        }
        return AgentScreenPolicy.Page(pkg,3,pb,listOf(AgentScreenPolicy.Node("root","android.widget.FrameLayout","",pb))+paneRows,
            3100,AgentScreenPolicy.WindowContext(false,null,0,360,540))
    }
    val grouped=group()
    expect(grouped.targets.none{"forward" in it.verbs})
    fun projected(p:AgentScreenPolicy.Page,id:String)=checkNotNull(DeviceScreenProjection.snapshot(p,emptyMap(),true,id))
    val eligible=projected(grouped,"group")
    expect(eligible.elements.count{"SCROLL_FORWARD" in it.actions}==2 &&
        DeviceScrollSearch.single("s",eligible,g.direction,3110)==null)
    expect(checkNotNull(DeviceScrollSearch.PaneChoice.offer("s",eligible,g.direction,3110)).labels.size==2)
    expect(projected(group(true),"dup").elements.none{"SCROLL_FORWARD" in it.actions})
    expect(projected(group(owned=false),"foreign").elements.none{"SCROLL_FORWARD" in it.actions})
    val noOrd=mutate(aa){it.copy(singleColumnRow=null)}
    expect(DeviceScrollSearch.single("s",noOrd,g.direction,3020)==null)
    // Horizontal movement is a native collection operation, not a screen swipe.
    // The setup uses arbitrary panes and resource IDs; no named media app is needed.
    val rightward=DeviceActionType.SCROLL_RIGHT
    val leftward=DeviceActionType.SCROLL_LEFT
    for(words in listOf("scroll the carousel right","Please scroll carousel right!","carousel right scroll karo","कैरोसेल दाएँ स्क्रॉल करो"))
        expect(DeviceScrollSearch.spokenDirection(words)==rightward)
    for(words in listOf("scroll left","scroll carousel left","कैरोसेल बाएं स्क्रॉल करो"))
        expect(DeviceScrollSearch.spokenDirection(words)==leftward)
    for(words in listOf("don't scroll carousel right","scroll carousel left then share","swipe right","next item","scroll left and send"))
        expect(DeviceScrollSearch.spokenDirection(words)==null)
    fun carousel(id:String,t:Long,fp:String,dx:Int=0,dy:Int=0):DeviceObservation{
        val src=page(id,t,fp)
        return src.copy(elements=src.elements.mapIndexed {i,n->if(i==0)n.copy(
            className="android.widget.HorizontalScrollView",actions=setOf("SCROLL_LEFT","SCROLL_RIGHT"))
            else n.copy(bounds=DeviceBounds(50+(i-1)*120+dx,100+dy,130+(i-1)*120+dx,160+dy))})
    }
    val strip=carousel("horizontal",1100,"source")
    val right=checkNotNull(DeviceScrollSearch.single("s",strip,rightward,1101))
    expect(right.targetElementId=="horizontal:0")
    expect(DeviceScrollSearch.single("s",strip,g.direction,1101)==null)
    expect(DeviceScrollSearch.single("s",mutate(strip){if(it.scrollable)it.copy(verticalCollection=true) else it},rightward,1101)==null)
    expect(DeviceScrollSearch.single("s",mutate(strip){if(it.scrollable)it.copy(actions=setOf("SCROLL_LEFT")) else it},rightward,1101)==null)
    expect(DeviceScrollSearch.single("s",mutate(strip){if(it.id.endsWith(":2"))it.copy(bounds=DeviceBounds(172,240,252,300)) else it},rightward,1101)==null)
    val rightPoll=DeviceActionVerifier.Poll(right,strip,true,1200,{false})
    expect(rightPoll.sample(carousel("hr1",1500,"shift",-23),1501)==null)
    val rightProof=checkNotNull(rightPoll.sample(carousel("hr2",1800,"shift",-23),1801))
    expect(DeviceScrollSearch.confirmedScroll(right,rightProof))
    for(bad in listOf(rightProof.copy(verified=false),rightProof.copy(executed=false),
        rightProof.copy(sessionId="foreign"),rightProof.copy(actionId="old"),
        rightProof.copy(afterObservationId=right.observationId),rightProof.copy(beforeObservationId="old"),
        rightProof.copy(status=DeviceStatus.CANCELLED),rightProof.copy(evidence=rightProof.evidence-"confirmed_on_second_sample"),
        rightProof.copy(evidence=rightProof.evidence-"scoped_content_moved_in_requested_direction")))
        expect(!DeviceScrollSearch.confirmedScroll(right,bad))
    for(frame in listOf(carousel("wrongway",1500,"shift",23),carousel("crossaxis",1500,"shift",0,23),
        carousel("diagonal",1500,"shift",-23,12),carousel("newwin",1500,"shift",-23).copy(windowId=3),
        carousel("rotated",1500,"shift",-23).copy(rotation=1)))
        expect(!DeviceActionVerifier.verify(right,strip,frame,true,1200,1550){false}.verified)
    var halted=false
    val haltProof=DeviceActionVerifier.Poll(right,strip,true,1200,{halted})
    expect(haltProof.sample(carousel("hs1",1500,"shift",-23),1501)==null);halted=true
    expect(!DeviceScrollSearch.confirmedScroll(right,checkNotNull(haltProof.sample(carousel("hs2",1800,"shift",-23),1801))))
    println("$cases scoped scroll-search, independent movement, fresh visible-control proof and cancellation assertions passed")
}
