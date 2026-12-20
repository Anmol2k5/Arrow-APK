package dev.arrow.apk

fun main(){
  val first=AgentStep("type","Search","blue bird")
  val next=AgentStep("tap","Results","")
  check(first.matches("search",listOf("type")) && !first.matches("search",listOf("tap")))
  check(!next.matches("Results now",listOf("tap")))
  check(AgentStep("forward","","").matches("Scroll",listOf("forward")))
  for(args in listOf(listOf("tap","",""),listOf("forward","x",""),listOf("type","Search","otp 4578"),
    listOf("type","Search","abc\nxyz"),listOf("click","X",""),listOf("tap","x","hidden"))) {
    check(runCatching{AgentStep(args[0],args[1],args[2])}.isFailure)
  }
  check(runCatching{AgentPlan(List(7){first})}.isFailure)
  val p=AgentPlan(listOf(first,next))
  check(p.consume(p.review(0),0))
  p.observe(true,false)
  check(p.current==first)
  val expired=p.review(1)
  check(!p.consume(expired,12001))
  val old=p.review(2)
  p.cancelReview()
  check(!p.consume(old,3))
  val token=p.review(4)
  check(!p.consume(old,5) && p.consume(token,6) && !p.consume(token,7))
  check(runCatching{p.review(8)}.isFailure)
  p.observe(false)
  check(p.current==first)
  check(p.consume(p.review(9),10))
  p.observe(true)
  check(p.current==next)
  check(p.consume(p.review(11),12))
  p.observe(true)
  check(p.done && runCatching{p.review(13)}.isFailure)
  println("Agent plan review, stale, single-use, verification and recovery passed.")
}
