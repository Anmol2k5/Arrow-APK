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
    println("$cases scoped scroll-search, independent movement, fresh visible-control proof and cancellation assertions passed")
}
