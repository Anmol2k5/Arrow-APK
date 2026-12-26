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
    println("PASS reviewed route snapshot replay, expiry/list/owner and enrollment replacement fences")
}
