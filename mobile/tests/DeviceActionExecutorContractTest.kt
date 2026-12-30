package dev.arrow.apk

/** The production dispatch gate, run on a JVM. The Android OS callback is instrumented
 * here; these tests do not claim to exercise a third-party app or Android's input stack. */
fun main() {
    val pkg = "dev.arrow.fixture"
    val frame = DeviceBounds(0,0,300,500)
    val control = DeviceElement("o:0",pkg,7,"button",DeviceBounds(10,12,160,60),
        label="Search",clickable=true,actions=setOf("TAP"))
    val page = DeviceObservation("o",pkg,7,frame,1000,"local",listOf(control))
    val tap = DeviceActionRequest(sessionId="s",actionId="a",observationId="o",targetPackage=pkg,
        type=DeviceActionType.TAP,targetElementId=control.id)
    var now = 1100L
    var scope = true
    var seen = 0
    var sent = 0
    var cases = 0
    fun run(r:DeviceActionRequest=tap,p:DeviceObservation=page,ack:Boolean=true,
            beforeVisit:()->Unit={},repeat:Boolean=false,staleTarget:Boolean=false,
            rejected:DeviceStatus?=null,throws:Boolean=false,obscured:Boolean=false):DeviceActionResult {
        seen=0;sent=0
        return DeviceActionExecutor.checked(r,p,{now},{scope}) { element, offer ->
            check(element.id==r.targetElementId)
            seen++
            beforeVisit()
            if(staleTarget)false else {
                val operation=DeviceActionExecutor.NativeOperation(rejected,obscured){sent++; if(throws)throw IllegalStateException();ack}
                val v=offer(operation)
                if(repeat)check(!offer(operation))
                v
            }
        }
    }
    fun expect(status:DeviceStatus, sentCount:Int, res:DeviceActionResult) {
        cases++
        check(res.status==status) { "Expected $status, got ${res.status}" }
        check(sent==sentCount) { "Unexpected native call count: $sent" }
        check(!res.verified && !res.retryable)
        check(res.executed == (status == DeviceStatus.EXECUTED_UNVERIFIED))
        check(res.actionId.isNotEmpty() && res.afterObservationId==null && res.evidence.isEmpty())
    }
    val covered=run(obscured=true)
    expect(DeviceStatus.BLOCKED,0,covered)
    check("overlaps" in covered.reason && !covered.executed && !covered.retryable)
    check(DeviceScreenObservation.coverage(frame,listOf(DeviceBounds(20,20,30,30)))==DeviceScreenObservation.Coverage.OBSCURED)
    check(DeviceScreenObservation.coverage(frame,listOf(DeviceBounds(300,0,410,500)))==DeviceScreenObservation.Coverage.CLEAR)
    check(DeviceScreenObservation.coverage(frame,listOf(DeviceBounds(12,25,12,25)))==DeviceScreenObservation.Coverage.UNKNOWN)
    check(DeviceScreenObservation.coverage(frame,List(40){DeviceBounds(20,20,30,30)})==DeviceScreenObservation.Coverage.UNKNOWN)
    // A quantified cover does not outrank cancellation or turn a refusal into a click.
    expect(DeviceStatus.CANCELLED,0,run(obscured=true,beforeVisit={scope=false}));scope=true
    expect(DeviceStatus.EXECUTED_UNVERIFIED,1,run(repeat=true))
    expect(DeviceStatus.FAILED,1,run(ack=false))
    expect(DeviceStatus.FAILED,1,run(throws=true))
    expect(DeviceStatus.STALE_OBSERVATION,0,run(staleTarget=true))
    expect(DeviceStatus.UNSUPPORTED,0,run(rejected=DeviceStatus.UNSUPPORTED))
    expect(DeviceStatus.CANCELLED,0,run(beforeVisit={scope=false}));scope=true
    expect(DeviceStatus.TIMEOUT,0,run(beforeVisit={now+=5000}));now=1100
    expect(DeviceStatus.STALE_OBSERVATION,0,run(tap.copy(observationId="another")))
    expect(DeviceStatus.APP_CHANGED,0,run(tap.copy(targetPackage="other.app")))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(protected=true)))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(multiWindow=true)))
    now=900;expect(DeviceStatus.STALE_OBSERVATION,0,run());now=14000
    expect(DeviceStatus.STALE_OBSERVATION,0,run());now=1100
    expect(DeviceStatus.BLOCKED,0,run(tap.copy(arguments=mapOf("x" to "100","y" to "100"))))
    expect(DeviceStatus.TARGET_NOT_FOUND,0,run(p=page.copy(elements=listOf(control,control))))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(elements=listOf(control.copy(source="vision")))))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(elements=listOf(control.copy(bounds=DeviceBounds(-1,0,3,3))))))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(elements=listOf(control.copy(sensitive=true)))))
    expect(DeviceStatus.BLOCKED,0,run(p=page.copy(elements=listOf(control.copy(label="Send")))))
    expect(DeviceStatus.UNSUPPORTED,0,run(p=page.copy(elements=listOf(control.copy(checked=false)))))
    for(t in listOf(DeviceActionType.VISUAL_TAP,DeviceActionType.LONG_PRESS,DeviceActionType.DOUBLE_TAP,
        DeviceActionType.HOME,DeviceActionType.RECENTS,DeviceActionType.REPLACE_TEXT,DeviceActionType.CLEAR_TEXT,
        DeviceActionType.SUBMIT_SEARCH))expect(DeviceStatus.UNSUPPORTED,0,run(tap.copy(type=t)))
    val search=control.copy(role="search_field",editable=true,clickable=false,actions=setOf("TYPE_TEXT"))
    val typed=tap.copy(type=DeviceActionType.TYPE_TEXT,arguments=mapOf("text" to "electric cars"))
    expect(DeviceStatus.EXECUTED_UNVERIFIED,1,run(typed,page.copy(elements=listOf(search))))
    for(text in listOf("","123456","verify OTP","name@example.com","https://example.org"))
        expect(DeviceStatus.BLOCKED,0,run(typed.copy(arguments=mapOf("text" to text)),page.copy(elements=listOf(search))))
    for(t in listOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD,
        DeviceActionType.SCROLL_LEFT,DeviceActionType.SCROLL_RIGHT)){
        val view=control.copy(role="list",label="Scroll",clickable=false,scrollable=true,actions=setOf(t.name))
        expect(DeviceStatus.EXECUTED_UNVERIFIED,1,run(tap.copy(type=t),page.copy(elements=listOf(view))))
    }
    expect(DeviceStatus.BLOCKED,0,run(tap.copy(type=DeviceActionType.PLAY_MEDIA)))
    expect(DeviceStatus.EXECUTED_UNVERIFIED,1,run(tap.copy(type=DeviceActionType.PLAY_MEDIA),
        page.copy(elements=listOf(control.copy(label="Play")))))
    val back=tap.copy(type=DeviceActionType.BACK,targetElementId=null)
    fun backRun(r:DeviceActionRequest=back,b:DeviceObservation=page,
                f:DeviceObservation?=page.copy(id="fresh",createdAtMs=1050), allowed:Boolean=true,ack:Boolean=true):DeviceActionResult {
        sent=0
        return DeviceActionExecutor.checkedBack(r,b,f,1100,{allowed}){sent++;ack}
    }
    expect(DeviceStatus.EXECUTED_UNVERIFIED,1,backRun())
    expect(DeviceStatus.FAILED,1,backRun(ack=false))
    expect(DeviceStatus.CANCELLED,0,backRun(allowed=false))
    expect(DeviceStatus.STALE_OBSERVATION,0,backRun(f=page.copy(id="fresh",createdAtMs=1050,fingerprint="changed")))
    expect(DeviceStatus.BLOCKED,0,backRun(r=back.copy(type=DeviceActionType.HOME)))
    expect(DeviceStatus.TARGET_NOT_FOUND,0,backRun(r=back.copy(type=DeviceActionType.DISMISS_KEYBOARD)))
    expect(DeviceStatus.EXECUTED_UNVERIFIED,1,backRun(r=back.copy(type=DeviceActionType.DISMISS_KEYBOARD),
        b=page.copy(keyboardVisible=true), f=page.copy(id="fresh",createdAtMs=1050,keyboardVisible=true)))
    // An invalid input has no action ID to echo; it is not an executable receipt.
    val malformed=backRun(r=back.copy(actionId=""))
    check(malformed.status==DeviceStatus.BLOCKED && malformed.actionId.isEmpty() && !malformed.executed &&
        !malformed.verified && !malformed.retryable && malformed.evidence.isEmpty() && sent==0)
    cases++
    val imeSource=page.copy(keyboardVisible=true,rotation=1,widthPx=800,heightPx=500)
    val imeWindow=AgentScreenPolicy.WindowContext(keyboard=AgentScreenPolicy.Box(0,250,800,500),rotation=1,screenWidth=800,screenHeight=500)
    fun held(context:AgentScreenPolicy.WindowContext?,window:Int?=7)=
        DeviceActionExecutor.currentBackWindow(DeviceActionType.DISMISS_KEYBOARD,imeSource,window,context)
    check(held(imeWindow));check(!held(null));check(!held(imeWindow,8))
    check(!held(imeWindow.copy(keyboard=null)));check(!held(imeWindow.copy(rotation=2)));check(!held(imeWindow.copy(multiWindow=true)))
    check(!held(imeWindow.copy(screenWidth=500)));check(!held(imeWindow.copy(screenHeight=null)))
    val editor=DeviceActionExecutor.EditorAnchor(pkg,7,"$pkg:id/search_box","android.widget.EditText",frame,1,true)
    check(DeviceActionExecutor.sameEditor(editor,editor,pkg,7));cases++
    for(changed in listOf(editor.copy(owner=null),editor.copy(window=8),editor.copy(resource=null),
        editor.copy(klass="Other"),editor.copy(box=DeviceBounds(1,0,300,500)),editor.copy(inputType=129),
        editor.copy(focused=false))){
        check(!DeviceActionExecutor.sameEditor(editor,changed,pkg,7));cases++
    }
    check(!DeviceActionExecutor.sameEditor(editor,editor,"other.app",7));cases++
    check(!DeviceActionExecutor.sameEditor(editor,editor,pkg,8));cases++
    // A native handle can be rebound while the rest of an unfamiliar screen is being scanned.
    // An action's semantics and role matter even if the center point and resource ID stay put.
    val nativeAnchor=DeviceActionExecutor.ControlAnchor(pkg,7,"android.widget.Button","tab",frame,true,false,false,false,
        listOf("","Photos",""),16,"")
    check(DeviceActionExecutor.sameControlAnchor(nativeAnchor,nativeAnchor,pkg,7));cases++
    for(other in listOf(null,nativeAnchor.copy(owner="other.app"),nativeAnchor.copy(window=9),nativeAnchor.copy(klass="other.View"),
        nativeAnchor.copy(resource="recycled"),nativeAnchor.copy(box=DeviceBounds(1,2,14,24)),nativeAnchor.copy(clickable=false),
        nativeAnchor.copy(scrollable=true),nativeAnchor.copy(selected=true),nativeAnchor.copy(focused=true),
        nativeAnchor.copy(captions=listOf("","Videos","")),nativeAnchor.copy(action=64),nativeAnchor.copy(effect="Other"))){
        check(!DeviceActionExecutor.sameControlAnchor(nativeAnchor,other,pkg,7));cases++
    }
    for(value in listOf("Delete", "PIN code", "OTP", "a".repeat(81))){
        check(DeviceActionExecutor.safeNativeCaption(value)==null);cases++
    }
    check(DeviceActionExecutor.safeNativeCaption(null)=="" && DeviceActionExecutor.safeNativeCaption(" Photos ")=="Photos");cases++
    println("Reviewed device executor: $cases production-gate cases passed (native callback fixture, not a device)")
}
