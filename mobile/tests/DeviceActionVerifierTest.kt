package dev.arrow.apk

import dev.arrow.apk.DeviceActionType as A
import dev.arrow.apk.DeviceStatus as S

/** Pure deterministic postcondition regressions. These are not emulator or external-app claims. */
fun main() {
    // The event is solely a bounded scheduling hint. It cannot satisfy poll.sample,
    // generate a receipt, stage an action, or accelerate more than one observation.
    fun arm()=DeviceActionVerifier.FirstSampleHint("fixture.unseen",7,1000L)
    val first=arm()
    check(first.earlierDelay("other.app",7,1010,1020)==null)
    check(first.earlierDelay("fixture.unseen",6,1010,1020)==null)
    check(first.earlierDelay("fixture.unseen",7,999,1020)==null)
    check(first.earlierDelay("fixture.unseen",7,1021,1020)==null)
    check(first.earlierDelay("fixture.unseen",7,1010,1020)==76L)
    check(first.earlierDelay("fixture.unseen",7,1010,1021)==null)
    check(arm().earlierDelay("fixture.unseen",7,1001,1275)==null)
    check(arm().earlierDelay("fixture.unseen",7,1260,1275)==48L)
    check(arm().earlierDelay("fixture.unseen",7,1280,1360)==null)
    val cancelledHint=arm();cancelledHint.stop()
    check(cancelledHint.earlierDelay("fixture.unseen",7,1001,1002)==null)

    val pkg = "dev.arrow.catalog"
    val frame = DeviceBounds(0,0,300,500)
    val box = DeviceBounds(0,0,100,40)
    fun elem(i: String="0", label:String="Search", role:String="button", rect:DeviceBounds=box) =
        DeviceElement(i,pkg,1,role,rect,label=label,resourceId="search",clickable=true,actions=setOf("TAP"))
    fun obs(id:String,time:Long,fingerprint:String, vararg elements:DeviceElement, keyboard:Boolean=false, window:Int=1) =
        DeviceObservation(id,pkg,window,frame,time,fingerprint,elements.map { t -> t.copy(id="$id:${t.id}",
            parentId=t.parentId?.let { "$id:$it" }, childIds=t.childIds.map { "$id:$it" }, windowId=window) },keyboardVisible=keyboard)
    val button=elem();val old=obs("b",90,"A",button);val base=DeviceActionRequest(sessionId="s",actionId="a",observationId="b",targetPackage=pkg,type=A.TAP,targetElementId="b:0")
    val now=200L;val after=obs("n",190,"B",button.copy(checked=true)); val toggleOld=obs("b",90,"A",button.copy(checked=false))
    fun verify(q:DeviceActionRequest=base,b:DeviceObservation=old,n:DeviceObservation?=after,ok:Boolean=true,
               at:Long=now, match:((DeviceObservation,String,String)->Boolean)?=null, stop:()->Boolean={ false }) =
        DeviceActionVerifier.verify(q,b,n,ok,100,at,match,stop)
    var tests=0
    fun expect(r:DeviceActionResult, status:S, executed:Boolean=true) {
        check(r.status==status && r.executed==executed && r.verified==(status==S.VERIFIED) && !r.retryable) {"Expected $status/$executed; got $r"};tests++
    }
    val nav=base.copy(expected=DeviceExpected(revealedNavigationGoal="Videos"))
    val menu=elem(label="मेन्यू").copy(resourceId="menu")
    val opened=elem("1","वीडियो").copy(resourceId="videos")
    val landing=obs("b",90,"M",menu)
    val videos=obs("n",190,"V",opened)
    val receipt=verify(nav,landing,videos);expect(receipt,S.VERIFIED)
    check("unique_public_navigation_control_appeared" in receipt.evidence)
    for (distractor in listOf(opened.copy(clickable=false),opened.copy(enabled=false),opened.copy(checked=true),
        opened.copy(label="Hindi वीडियो suggestions"),opened.copy(actions=emptySet()),opened.copy(sensitive=true)))
        expect(verify(nav,landing,obs("n",190,"V",distractor)),S.EXECUTED_UNVERIFIED)
    expect(verify(nav,landing,obs("n",190,"V",opened,opened.copy(id="2",label="Videos"))),S.EXECUTED_UNVERIFIED)
    expect(verify(nav,landing,obs("n",190,"V",opened,window=2)),S.EXECUTED_UNVERIFIED)
    expect(verify(nav,obs("b",90,"M",menu,opened.copy(label="Videos")),videos),S.EXECUTED_UNVERIFIED)
    expect(verify(nav,obs("b",90,"M",menu,menu.copy(id="2",label="Menu")),videos),S.EXECUTED_UNVERIFIED)
    expect(verify(nav,obs("b",90,"M",menu.copy(label="Delete")),videos),S.EXECUTED_UNVERIFIED)
    expect(verify(nav.copy(expected=DeviceExpected(revealedNavigationGoal="Payments")),landing,videos),S.EXECUTED_UNVERIFIED)
    expect(verify(nav.copy(type=A.LONG_PRESS),landing,videos),S.EXECUTED_UNVERIFIED)
    val held=DeviceActionVerifier.Poll(nav,landing,true,100,{false})
    check(held.sample(videos,200)==null)
    val settledNav=held.sample(obs("n2",490,"V",opened),500);expect(checkNotNull(settledNav),S.VERIFIED)
    check("confirmed_on_second_sample" in settledNav.evidence)
    expect(verify(b=toggleOld),S.VERIFIED)
    expect(verify(b=toggleOld,n=obs("n",190,"B",button.copy(label="Recycled row",checked=true))),S.EXECUTED_UNVERIFIED)
    expect(verify(b=toggleOld,n=obs("n",190,"B",button.copy(bounds=box.copy(top=10),checked=true))),S.EXECUTED_UNVERIFIED)
    expect(verify(),S.EXECUTED_UNVERIFIED) // null->true isn't proof of a switch transition
    expect(verify(n=obs("n",190,"A",button)),S.NO_CHANGE)
    expect(verify(ok=false,b=toggleOld),S.FAILED,false)
    expect(verify(n=null),S.EXECUTED_UNVERIFIED)
    expect(verify(b=toggleOld,stop={true}),S.CANCELLED)
    expect(verify(b=toggleOld,stop={error("scope lost")}),S.CANCELLED)
    expect(verify(q=base.copy(timeoutMs=20)),S.TIMEOUT)
    expect(verify(at=99),S.TIMEOUT)
    fun age(btime:Long, atime:Long, time:Long, timeout:Long=12_000L)=DeviceActionVerifier.verify(base.copy(timeoutMs=timeout),
        toggleOld.copy(createdAtMs=btime), after.copy(createdAtMs=atime),true,12_000L,time){false}
    expect(age(1,12_001,12_002),S.VERIFIED) // review age 11,999 ms valid
    expect(age(0,12_001,12_002),S.STALE_OBSERVATION) // expires at 12,000 ms
    expect(age(11_990,12_001,17_000),S.VERIFIED) // post-action age 4,999 ms valid
    expect(age(11_990,12_001,17_001),S.STALE_OBSERVATION)
    expect(age(11_990,23_999,24_000),S.TIMEOUT) // exact 12s verification deadline is terminal
    expect(verify(q=base.copy(schemaVersion=9)),S.BLOCKED)
    expect(verify(q=base.copy(targetPackage="other")),S.APP_CHANGED)
    expect(verify(n=after.copy(packageName="other")),S.APP_CHANGED)
    expect(verify(b=old.copy(protected=true)),S.BLOCKED)
    expect(verify(n=after.copy(protected=true)),S.BLOCKED)
    expect(verify(n=after.copy(multiWindow=true)),S.BLOCKED)
    expect(verify(n=after.copy(createdAtMs=100)),S.STALE_OBSERVATION)
    expect(verify(n=after.copy(createdAtMs=201)),S.STALE_OBSERVATION)
    expect(verify(n=after.copy(id="b")),S.STALE_OBSERVATION)
    expect(verify(n=after.copy(fingerprint="")),S.STALE_OBSERVATION)
    expect(verify(q=base.copy(observationId="other")),S.STALE_OBSERVATION)
    expect(verify(q=base.copy(targetElementId="other:0")),S.TARGET_NOT_FOUND)
    expect(verify(b=obs("b",90,"A",button.copy(sensitive=true))),S.TARGET_NOT_FOUND)
    expect(verify(n=after.copy(windowId=2),b=toggleOld),S.EXECUTED_UNVERIFIED)
    expect(verify(n=after.copy(rotation=1),b=toggleOld),S.EXECUTED_UNVERIFIED)
    for (q in listOf(A.PLAY_MEDIA,A.PAUSE_MEDIA,A.PREPARE_DIAL,A.PREPARE_SMS,A.PREPARE_SHARE,A.OPEN_CAMERA,A.VISUAL_TAP,A.RECENTS))
        expect(verify(q=base.copy(type=q)),S.EXECUTED_UNVERIFIED)
    val loading=elem("4","Loading","progress").copy(className="android.widget.ProgressBar",resourceId="progress")
    expect(verify(b=toggleOld,n=obs("n",190,"B",button.copy(checked=true),loading)),S.EXECUTED_UNVERIFIED)
    expect(verify(b=toggleOld,n=obs("n",190,"B",button.copy(checked=true),loading.copy(label=""))),S.VERIFIED)
    expect(verify(b=toggleOld,n=obs("n",190,"B",button.copy(checked=true),elem("4","Menu","dialog"))),S.BLOCKED)
    val delayed=DeviceActionVerifier.Poll(base,toggleOld,true,100,{false})
    check(delayed.sample(obs("n",190,"B",button.copy(checked=true),loading),200)==null)
    check(delayed.sample(obs("d1",290,"C",button.copy(checked=true)),300)==null)
    expect(delayed.sample(obs("d2",590,"C",button.copy(checked=true)),600)!!,S.VERIFIED)
    val ctrl = elem("0","Play").copy(resourceId="play_button")
    val status = elem("1","Paused","text").copy(clickable=false,resourceId="playback_state")
    val controlOn=ctrl.copy(label="Pause");val stateOn=status.copy(label="Playing")
    val paused=obs("b",90,"A",ctrl,status);val playing=obs("n",190,"B",controlOn,stateOn)
    expect(verify(base.copy(type=A.PLAY_MEDIA),paused,playing),S.VERIFIED)
    expect(verify(base.copy(type=A.PAUSE_MEDIA),obs("b",90,"A",controlOn,stateOn),obs("n",190,"B",ctrl,status)),S.VERIFIED)
    expect(verify(base.copy(type=A.PLAY_MEDIA),paused,obs("n",190,"B",controlOn,status)),S.EXECUTED_UNVERIFIED)
    expect(verify(base.copy(type=A.PLAY_MEDIA),paused,obs("n",190,"B",controlOn,stateOn.copy(resourceId="advertisement"))),S.EXECUTED_UNVERIFIED)
    expect(verify(b=toggleOld,n=after.copy(elements=after.elements.map { it.copy(id="stale:0") })),S.EXECUTED_UNVERIFIED)
    val notClickable=button.copy(clickable=false,actions=emptySet(),parentId="1");val parent=button.copy(id="1",role="other",resourceId="container",childIds=listOf("0"))
    val parentReview=verify(n=obs("n",190,"B",notClickable,parent));expect(parentReview,S.EXECUTED_UNVERIFIED);check(parentReview.alternatives==listOf("n:1"))
    expect(verify(q=base.copy(type=A.SUBMIT_SEARCH,expected=DeviceExpected(elementLabel="Search results")),n=obs("n",190,"B",elem("1","Recent searches","heading"))),S.EXECUTED_UNVERIFIED)
    val duplicate=obs("n",190,"B",button.copy(checked=true),button.copy(id="1",checked=true))
    val ambiguous=verify(b=toggleOld,n=duplicate);expect(ambiguous,S.EXECUTED_UNVERIFIED);check(ambiguous.alternatives==listOf("n:0","n:1"))
    expect(verify(q=base.copy(expected=DeviceExpected(screenChanged=true))),S.EXECUTED_UNVERIFIED)
    val results=elem("1","Results","heading").copy(resourceId="results",clickable=false)
    val resultPage=obs("n",190,"B",results)
    for(changed in listOf(obs("n",190,"B",results,window=2),resultPage.copy(rotation=2),resultPage.copy(widthPx=301))) {
        val oldTap=base.copy(expected=DeviceExpected(elementLabel="Results",elementGone="Search"))
        expect(verify(q=oldTap,n=changed),S.EXECUTED_UNVERIFIED)
    }
    expect(verify(q=base.copy(expected=DeviceExpected(elementLabel="Results",elementGone="Search",screenChanged=true)),n=resultPage),S.VERIFIED)
    expect(verify(q=base.copy(expected=DeviceExpected(elementLabel="Results",keyboardVisible=true)),n=resultPage),S.EXECUTED_UNVERIFIED)
    expect(verify(q=base.copy(expected=DeviceExpected(elementGone="Search")),n=obs("n",190,"B")),S.EXECUTED_UNVERIFIED)
    expect(verify(q=base.copy(expected=DeviceExpected(selectedElement="Search")),b=toggleOld),S.VERIFIED)
    expect(verify(q=base.copy(expected=DeviceExpected(selectedElement="Missing")),b=toggleOld),S.EXECUTED_UNVERIFIED)
    val structural=button.copy(checked=null,publicTabMember=true)
    val structuralOld=obs("b",90,"tab",structural)
    val expectTab=base.copy(expected=DeviceExpected(selectedElement="Search"))
    expect(verify(q=expectTab,b=structuralOld,n=obs("n",190,"selected tab",structural.copy(selected=true))),S.VERIFIED)
    expect(verify(q=expectTab,b=structuralOld,n=obs("n",190,"loose selected control",structural.copy(publicTabMember=false,selected=true))),S.EXECUTED_UNVERIFIED)
    val sibling=structural.copy(id="1",label="Library",bounds=box.copy(top=100,bottom=140),selected=true)
    val sharedIdOld=obs("b",90,"native tabs",structural,sibling)
    val sharedIdNew=obs("n",190,"selected native tab",structural.copy(selected=true),sibling.copy(selected=false))
    expect(verify(q=expectTab,b=sharedIdOld,n=sharedIdNew),S.VERIFIED)
    expect(verify(q=expectTab,b=sharedIdOld,n=obs("n",190,"ambiguous tabs",structural.copy(selected=true),sibling.copy(label="Search",selected=false))),S.EXECUTED_UNVERIFIED)
    expect(verify(q=expectTab,b=sharedIdOld,n=obs("n",190,"wrong role",structural.copy(selected=true,publicTabMember=false),sibling.copy(selected=false))),S.EXECUTED_UNVERIFIED)


    expect(verify(q=base.copy(type=A.WAIT_ELEMENT,expected=DeviceExpected(elementLabel="Search")),ok=false),S.VERIFIED,false)
    expect(verify(q=base.copy(type=A.WAIT_ELEMENT,expected=DeviceExpected()),ok=false),S.NO_CHANGE,false)
    expect(verify(q=base.copy(type=A.WAIT_SCREEN,expected=DeviceExpected(screenChanged=true)),ok=false),S.VERIFIED,false)
    expect(verify(q=base.copy(type=A.READ_SCREEN),ok=false),S.VERIFIED,false)
    expect(verify(q=base.copy(type=A.READ_SCREEN),n=obs("n",190,"B",button.copy(sensitive=true)),ok=false),S.NO_CHANGE,false)
    expect(verify(q=base.copy(type=A.OPEN_APP,expected=DeviceExpected(packageName=pkg))),S.VERIFIED)
    expect(verify(q=base.copy(type=A.OPEN_APP,expected=DeviceExpected(packageName="other"))),S.EXECUTED_UNVERIFIED)
    expect(verify(q=base.copy(type=A.DISMISS_KEYBOARD),b=old.copy(keyboardVisible=true)),S.VERIFIED)
    expect(verify(q=base.copy(type=A.DISMISS_KEYBOARD)),S.EXECUTED_UNVERIFIED)
    val secret="private search words";val field=elem(role="search_field").copy(editable=true,focused=true)
    val fOld=obs("b",90,"A",field);val fNew=obs("n",190,"B",field)
    val typing=base.copy(type=A.TYPE_TEXT,arguments=mapOf("text" to secret),expected=DeviceExpected(textEquals=secret))
    expect(verify(typing,fOld,fNew),S.EXECUTED_UNVERIFIED)
    var readbacks=0
    val typed=verify(typing,fOld,fNew,match={o,id,value->readbacks++;o===fNew && id=="n:0" && value==secret});expect(typed,S.VERIFIED);check(secret !in typed.toString() && readbacks==1)
    expect(verify(typing.copy(expected=DeviceExpected(textEquals="other")),fOld,fNew,match={_,_,_->error("must not be called")}),S.EXECUTED_UNVERIFIED)
    expect(verify(typing,fOld,fNew,match={_,_,_->false}),S.EXECUTED_UNVERIFIED)
    expect(verify(typing,fOld,fNew,match={_,_,_->error("no private content")}),S.EXECUTED_UNVERIFIED)
    var cancelled=false;expect(verify(typing,fOld,fNew,match={_,_,_->cancelled=true;true},stop={cancelled}),S.CANCELLED)
    expect(verify(typing.copy(type=A.CLEAR_TEXT,arguments=emptyMap(),expected=DeviceExpected(textEquals="")),fOld,fNew,match={_,_,v->v.isEmpty()}),S.VERIFIED)
    expect(verify(typing,fOld,obs("n",190,"B",field.copy(source="visual")),match={_,_,_->error("must not be called")}),S.EXECUTED_UNVERIFIED)
    expect(verify(typing,fOld,obs("n",190,"B",field.copy(enabled=false)),match={_,_,_->error("must not be called")}),S.EXECUTED_UNVERIFIED)
    val list=elem(role="list",rect=frame).copy(resourceId="list",scrollable=true,childIds=listOf("1","2"))
    val r1=elem("1","Videos","text",DeviceBounds(40,120,180,150)).copy(resourceId="title",parentId="0")
    val r2=elem("2","Albums","text",DeviceBounds(40,170,180,200)).copy(resourceId="title",parentId="0")
    val scrollOld=obs("b",90,"A",list,r1,r2)
    fun move(x:DeviceElement,dx:Int,dy:Int) = x.copy(bounds=x.bounds.run { DeviceBounds(left+dx,top+dy,right+dx,bottom+dy) })
    fun scrollPage(x:Int,y:Int) = obs("n",190,"B",list,move(r1,x,y),move(r2,x,y))
    for ((t,dx,dy) in listOf(Triple(A.SCROLL_FORWARD,0,-20),Triple(A.SCROLL_BACKWARD,0,20),Triple(A.SCROLL_LEFT,20,0),Triple(A.SCROLL_RIGHT,-20,0))) {
        expect(verify(base.copy(type=t),scrollOld,scrollPage(dx,dy)),S.VERIFIED)
        expect(verify(base.copy(type=t),scrollOld,scrollPage(-dx,-dy)),S.EXECUTED_UNVERIFIED)
    }
    expect(verify(base.copy(type=A.SCROLL_FORWARD),scrollOld,obs("n",190,"B",list,move(r1,0,-20),move(r2,0,-20).copy(label="Other"))),S.EXECUTED_UNVERIFIED)
    expect(verify(base.copy(type=A.SCROLL_FORWARD),scrollOld,obs("n",190,"B",list,move(r1,0,-20),move(r2,0,-20).copy(parentId=null))),S.EXECUTED_UNVERIFIED)
    // Unlabelled native row containers, with differently labelled descendants.
    val wrapper=elem("3","","other",DeviceBounds(0,100,250,160)).copy(clickable=false,
        className="android.widget.LinearLayout",resourceId="result_item",parentId="0",childIds=listOf("1"))
    val w2=wrapper.copy(id="4",bounds=DeviceBounds(0,160,250,220),childIds=listOf("2"))
    val n1=r1.copy(parentId="3"); val n2=r2.copy(parentId="4")
    val wrapped=list.copy(childIds=listOf("3","4"))
    val wrappedOld=obs("b",90,"A",wrapped,wrapper,w2,n1,n2)
    val wrappedAfter=obs("n",190,"B",wrapped,move(wrapper,0,-20),move(w2,0,-20),move(n1,0,-20),move(n2,0,-20))
    val down=base.copy(type=A.SCROLL_FORWARD)
    expect(verify(down,wrappedOld,wrappedAfter),S.VERIFIED)
    // Row reuse with only title animation, nested carousel, or two texts inside a single
    // independently moving row do not prove that the containing list scrolled.
    expect(verify(down,wrappedOld,obs("n",190,"B",wrapped,wrapper,w2,move(n1,0,-20),move(n2,0,-20))),S.EXECUTED_UNVERIFIED)
    val nested=wrapper.copy(scrollable=true)
    expect(verify(down,obs("b",90,"A",wrapped,nested,w2,n1,n2),wrappedAfter),S.EXECUTED_UNVERIFIED)
    val alone=wrapped.copy(childIds=listOf("3"));val tall=wrapper.copy(bounds=DeviceBounds(0,100,250,220),childIds=listOf("1","2"))
    val also=n2.copy(parentId="3")
    expect(verify(down,obs("b",90,"A",alone,tall,n1,also),
        obs("n",190,"B",alone,move(tall,0,-20),move(n1,0,-20),move(also,0,-20))),S.EXECUTED_UNVERIFIED)
    val ime=base.copy(type=A.DISMISS_KEYBOARD,targetElementId=null,expected=DeviceExpected(keyboardVisible=false))
    val shown=fOld.copy(keyboardVisible=true)
    check(DeviceActionVerifier.recoverableKeyboard(shown))
    for(page in listOf(shown.copy(protected=true),shown.copy(multiWindow=true),shown.copy(packageName="com.android.settings"),
        obs("b",90,"A",field,field.copy(id="1"),keyboard=true),obs("b",90,"A",field.copy(focused=false),keyboard=true),
        obs("b",90,"A",field.copy(resourceId=""),keyboard=true),obs("b",90,"A",field.copy(sensitive=true),keyboard=true)))
        check(!DeviceActionVerifier.recoverableKeyboard(page))
    expect(verify(ime,shown,fNew),S.VERIFIED)
    val withDims=shown.copy(widthPx=300,heightPx=700,bounds=DeviceBounds(0,0,300,430))
    val expanded=fNew.copy(widthPx=300,heightPx=700,bounds=DeviceBounds(0,0,300,700))
    expect(verify(ime,withDims,expanded),S.VERIFIED)
    expect(verify(ime,withDims,expanded.copy(widthPx=600)),S.EXECUTED_UNVERIFIED)
    expect(verify(ime,withDims,expanded.copy(bounds=DeviceBounds(10,0,300,700))),S.EXECUTED_UNVERIFIED)
    expect(verify(ime,shown,obs("n",190,"B",field.copy(bounds=box.copy(top=10)))),S.EXECUTED_UNVERIFIED)
    var gateTime=1L;val keyboardGate=DeviceActionPolicy{gateTime}
    check(keyboardGate.startFromNativeUser(ime.sessionId,pkg));gateTime=95L
    check(keyboardGate.stage(ime,shown).status==S.CONFIRMATION_REQUIRED)
    check(keyboardGate.stage(ime.copy(expected=null),shown).ticket==null)
    check(keyboardGate.stage(ime,shown.copy(keyboardVisible=false)).ticket==null)
    check(keyboardGate.stage(ime,obs("b",90,"A",button,keyboard=true)).ticket==null)
    check(keyboardGate.stage(ime,obs("b",90,"A",field.copy(focused=false),keyboard=true)).ticket==null)
    check(keyboardGate.stage(ime,obs("b",90,"A",field.copy(bounds=box.copy(top=-1)),keyboard=true)).ticket==null)
    expect(verify(ime,shown,fNew.copy(rotation=1)),S.EXECUTED_UNVERIFIED)
    expect(verify(ime,shown,obs("n",190,"B",button)),S.EXECUTED_UNVERIFIED)
    expect(verify(ime,shown,obs("n",190,"B",field.copy(resourceId="different"))),S.EXECUTED_UNVERIFIED)
    var stoppedIme=false
    val imePoll=DeviceActionVerifier.Poll(ime,shown,true,100,{stoppedIme})
    check(imePoll.sample(fNew,200)==null);stoppedIme=true
    expect(imePoll.sample(obs("n2",490,"B",field),500)!!,S.CANCELLED)
    fun poll()=DeviceActionVerifier.Poll(base,toggleOld,true,100,{false})
    val stable=poll();check(stable.sample(after,200)==null);check(stable.sample(obs("s1",250,"B",button.copy(checked=true)),251)==null)
    val won=stable.sample(obs("s2",489,"B",button.copy(checked=true)),490)!!;expect(won,S.VERIFIED);check(stable.sample(null,999)==won)
    // Switching away from and back to a visually identical app window does not
    // resurrect a pending review or its prior verified result.
    fun window()=DeviceActionVerifier.ReviewWindow("dev.arrow.fixture",7,100)
    val same=window();check(same.stateEvent("com.android.inputmethod",99,110,115) && same.foreground(7))
    check(same.stateEvent("dev.arrow.fixture",8,95,115) && same.stateEvent("dev.arrow.fixture",7,111,115))
    check(!same.stateEvent("dev.arrow.fixture",8,112,115) && !same.foreground(7))
    val switched=window();check(switched.foreground(7) && !switched.foreground(8) && !switched.foreground(7))
    val unavailable=window();check(!unavailable.foreground(null) && !unavailable.foreground(7))
    check(DeviceActionVerifier.ReviewWindow.forAction(base.copy(type=A.BACK,targetElementId=null),toggleOld,100)==null)
    var expired=false;val late=DeviceActionVerifier.Poll(base,toggleOld,true,100,{expired})
    check(late.sample(after,200)==null)
    val original=checkNotNull(late.sample(obs("late1",500,"B",button.copy(checked=true)),501))
    expect(original,S.VERIFIED);expired=true
    val revoked=checkNotNull(late.sample(null,502));expect(revoked,S.CANCELLED)
    check(revoked.executed && !revoked.verified && revoked.evidence.isEmpty() && original.verified)
    expired=false;expect(checkNotNull(late.sample(null,503)),S.CANCELLED)
    val recheck=poll();check(recheck.sample(after,200)==null);check(recheck.sample(null,250)==null);check(recheck.sample(obs("s2",620,"B",button.copy(checked=true)),630)==null)
    val repeats=poll();check(repeats.sample(after,200)==null);expect(repeats.sample(after,210)!!,S.STALE_OBSERVATION)
    val outOfOrder=poll();check(outOfOrder.sample(null,210)==null);expect(outOfOrder.sample(null,200)!!,S.STALE_OBSERVATION)
    val budget=poll();repeat(7){check(budget.sample(null,151L+it)==null)};expect(budget.sample(null,200)!!,S.TIMEOUT)
    val timeout=poll();expect(timeout.sample(null,5200)!!,S.TIMEOUT)
    val interrupt=DeviceActionVerifier.Poll(base,toggleOld,true,100,{true});expect(interrupt.sample(after,200)!!,S.CANCELLED)
    println("DeviceActionVerifier: $tests native assertion groups passed (plus binding, redaction, one-shot and stable-poll invariants).")
}
