package dev.arrow.apk
fun main(){
 val a=Any();val b=Any();val g=UniversalSceneGrant<Any>()
 fun ok(h:String,x:Any=a,elapsed:Long=6,now:Long=104,expiry:Long=3000,fg:Boolean=true)=g.resolve(h,x,elapsed,now,expiry,fg)!=null
 check(!ok("one"))
 check(g.grant("one",a,"A",5,100,3000,true,true,listOf("A","B"))=="one")
 check(ok("one"));check(!ok("wrong"));check(!ok("one",b));check(!ok("one",fg=false))
 check(!ok("one",elapsed=4));check(!ok("one",elapsed=900005));check(!ok("one",expiry=194))
 for((eligible,fg) in listOf(false to true,true to false))check(runCatching{g.grant("x",a,"A",8,102,3000,eligible,fg,listOf("A"))}.isFailure)
 check(runCatching{g.grant("x",a,"C",8,102,3000,true,true,listOf("A"))}.isFailure)
 g.grant("two",a,"B",8,102,3000,true,true,listOf("A","B"));check(!ok("one",elapsed=9));check(ok("two",elapsed=9))
 g.revoke("one");check(ok("two",elapsed=9));g.revoke("two");check(!ok("two",elapsed=9))
 g.grant("three",b,"A",10,102,3000,true,true,listOf("A"));g.invalidate();check(!ok("three",b,elapsed=11))
 println("Native universal 3D grant: exact owner, model, eligibility, expiry, replacement, revocation and foreground checks passed.")
}
