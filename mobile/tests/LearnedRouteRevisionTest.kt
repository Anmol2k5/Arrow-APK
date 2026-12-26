package dev.arrow.apk
fun main(){
    val pkg="example.app"
    val records=listOf("VL:1:Daily Study","QF:2:")
    val r=LearnedRouteRevision.of(pkg,"stamp1",records)
    check(r.matches(Regex("[a-f0-9]{64}")))
    check(r==LearnedRouteRevision.of(pkg,"stamp1",records))
    for(other in listOf(LearnedRouteRevision.of("example.other","stamp1",records),
        LearnedRouteRevision.of(pkg,"stamp2",records),LearnedRouteRevision.of(pkg,"stamp1",records.reversed()),
        LearnedRouteRevision.of(pkg,"stamp1",records.dropLast(1)),
        LearnedRouteRevision.of(pkg,"stamp1",listOf("VL:3:Daily Study","QF:2:")))){
        check(r!=other && LearnedRouteRevision.reviewed("review:$r:delete:VL",other)==null)
    }
    check(LearnedRouteRevision.reviewed("review:$r:name:VL:Daily Study",r)=="name:VL:Daily Study")
    check(LearnedRouteRevision.reviewed("review:$r:delete:VL",r)=="delete:VL")
    check(LearnedRouteRevision.reviewed("delete:VL",r)==null)
    check(LearnedRouteRevision.reviewed("review:$r:clearAll",r)==null)
    val pending=LearnedRouteRevision.Pending<Any>()
    val old=Any();val other=Any();val foreign=Any()
    pending.bind(old,pkg,r);pending.bind(other,pkg,r);pending.bind(foreign,"other.app",r)
    check(pending.has(old)&&pending.has(other)&&pending.has(foreign))
    pending.retire(pkg) // must fence identical successful write, including equal clock value
    check(!pending.has(old)&&!pending.has(other)&&pending.has(foreign))
    check(!pending.claim(old,pkg,r) && !pending.claim(other,pkg,r) && pending.claim(foreign,"other.app",r))
    pending.bind(old,pkg,r);check(!pending.claim(old,"other.app",r) && !pending.claim(old,pkg,r))
    pending.bind(old,pkg,r);check(!pending.claim(old,pkg,LearnedRouteRevision.of(pkg,"stamp1",records.reversed())))
    pending.bind(old,pkg,r);check(pending.claim(old,pkg,r) && !pending.claim(old,pkg,r))
    pending.bind(old,pkg,r);pending.discard(old);check(!pending.claim(old,pkg,r))
    println("PASS reviewed route snapshot replay, expiry/list/owner and enrollment replacement fences")
}
