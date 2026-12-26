package dev.arrow.apk

fun main() {
    val g=SkillMatchGrant<Any>();val a=Any();val other=Any()
    val id="skill:00000000-0000-4000-8000-000000000001"
    val otherId=id.dropLast(1)+"2";val prompt="Choose a single Arrow first-party review tool · synthetic request"
    fun issue()=check(g.review(id,"eligible",a,prompt,100,2,true)==id)
    check(g.review(id,"eligible",a,prompt,100,2,false)==null)
    check(g.review(id,"eligible",a,"different payload",100,2,true)==null)
    issue();check(g.consume(otherId,a,101,2,true)==null);check(g.consume(id,a,101,2,true)?.prompt==prompt);check(g.consume(id,a,101,2,true)==null)
    for((elapsed,stop) in listOf(99L to 2L,30_100L to 2L,101L to 3L)){issue();check(g.consume(id,a,elapsed,stop,true)==null);check(g.consume(id,a,102,2,true)==null)}
    issue();check(g.consume(id,other,101,2,true)==null)
    issue();check(g.consume(id,a,101,2,false)==null)
    issue();g.revoke(otherId);check(g.consume(id,a,101,2,true)?.model=="eligible")
    issue();g.invalidate();check(g.consume(id,a,101,2,true)==null)
    issue();check(g.review(otherId,"second",a,prompt,200,2,true)==otherId)
    g.revoke(id);check(g.consume(id,a,201,2,true)==null);check(g.consume(otherId,a,201,2,true)?.model=="second")
    println("Native one-use reviewed account skill prompt: owner, exact payload, supersession, expiry, Stop, cancellation and eligibility passed.")
}
