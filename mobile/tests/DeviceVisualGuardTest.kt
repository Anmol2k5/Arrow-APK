package dev.arrow.apk

fun main(){
    val scope="org.example.reader"
    val bounds=DeviceBounds(10,30,1010,1530)
    val el=DeviceElement("e",scope,9,"button",DeviceBounds(120,140,280,200))
    val o=DeviceObservation("obs",scope,9,bounds,100,"revision",listOf(el),1,1200,1600)
    val r=DeviceVisualRequest("session","obs",scope,DeviceBounds(100,100,600,350),100)
    val frame=checkNotNull(DeviceVisualGuard.frame(r,o,105))
    check(frame.width==100 && frame.height==50)
    check(frame.local(el.bounds)==DeviceBounds(4,8,36,20))
    check(frame.screen(checkNotNull(frame.local(el.bounds)))==el.bounds)
    check(frame.local(DeviceBounds(99,100,150,150))==null)
    check(frame.screen(DeviceBounds(0,0,101,50))==null)
    val candidate=checkNotNull(DeviceVisualGuard.candidate(o,frame,DeviceBounds(4,8,36,20)))
    check(candidate.bounds==el.bounds && candidate.source=="local_visual_guide" && candidate.actions.isEmpty())
    check(!candidate.enabled && !candidate.clickable && !candidate.editable && !candidate.scrollable)
    check(candidate.id=="obs:guide:1" && candidate.label=="Visual guide 1")
    check(DeviceVisualGuard.visibleCandidate(candidate,{true}){it==el.bounds}===candidate)
    check(DeviceVisualGuard.visibleCandidate(candidate,{true}){false}==null)
    var live=true
    check(DeviceVisualGuard.visibleCandidate(candidate,{live}){live=false;true}==null)
    check(DeviceVisualGuard.visibleCandidate(candidate.copy(actions=setOf("TAP")),{true}){true}==null)
    check(DeviceVisualGuard.visibleCandidate(candidate.copy(enabled=true),{true}){true}==null)
    val privateTab=checkNotNull(LocalTabWords.reviewed("North", "s",scope,o.windowId,1,2,99))
    check(DeviceVisualGuard.frame(r,o.copy(localTabWords=privateTab),105)==null)
    check(DeviceVisualGuard.frame(r,o.copy(localTabShape="X"),105)==null)
    check(DeviceVisualGuard.candidate(o.copy(localTabWords=privateTab),frame,DeviceBounds(4,8,36,20))==null)
    listOf(o.copy(protected=true),o.copy(keyboardVisible=true),o.copy(multiWindow=true),
        o.copy(id="old"),o.copy(elements=emptyList()),o.copy(elements=listOf(el.copy(sensitive=true))),
        o.copy(elements=listOf(el.copy(editable=true))),o.copy(elements=listOf(el.copy(windowId=10))),
        o.copy(elements=listOf(el.copy(packageName="other.app"))),o.copy(widthPx=0),
        o.copy(bounds=DeviceBounds(0,0,Int.MAX_VALUE,Int.MAX_VALUE)),o.copy(rotation=4),o.copy(windowId=-1),
        o.copy(fingerprint=""),o.copy(createdAtMs=106)).forEach{check(DeviceVisualGuard.frame(r,it,105)==null)}
    check(DeviceVisualGuard.frame(r,o,100+DeviceVisualGuard.MAX_AGE+1)==null)
    listOf(r.copy(sessionId=""),r.copy(observationId="other"),r.copy(maximumSide=4096),r.copy(maximumSide=0),
        r.copy(crop=DeviceBounds(10,30,1011,1530)),r.copy(crop=DeviceBounds(150,80,145,90)),
        r.copy(crop=DeviceBounds(101,101,102,102))).forEach{check(DeviceVisualGuard.frame(it,o,105)==null)}
    val search=o.copy(elements=listOf(el.copy(editable=true,role="search_field")))
    check(DeviceVisualGuard.frame(r,search,105)!=null)
    check(DeviceVisualGuard.masks(search)==listOf(DeviceBounds(116,136,284,204)))
    check(DeviceVisualGuard.candidate(search,frame,DeviceBounds(3,7,4,9))==null)
    check(DeviceVisualGuard.candidate(search,frame,DeviceBounds(70,30,80,40))!=null)
    check(DeviceVisualGuard.frame(r,search.copy(elements=listOf(search.elements.single().copy(bounds=DeviceBounds(-1,2,100,80)))),105)==null)
    val restricted="com.android.permissioncontroller"
    check(DeviceVisualGuard.frame(r.copy(packageName=restricted),o.copy(packageName=restricted),105)==null)
    // Screen crop offset and nonintegral rounding conservatively enclose original bounds.
    val full=checkNotNull(DeviceVisualGuard.frame(r.copy(crop=null,maximumSide=719),o,105))
    for (i in 0..100) {
        val a=DeviceBounds(10+i,30+i,25+i,47+i)
        val b=checkNotNull(full.screen(checkNotNull(full.local(a))))
        check(b.left<=a.left && b.top<=a.top && b.right>=a.right && b.bottom>=a.bottom)
    }
    println("DeviceVisualGuard: fresh scope, privacy, bounded crop, mapping and inert evidence passed")
}
