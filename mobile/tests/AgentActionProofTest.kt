package dev.arrow.apk

import dev.arrow.apk.AgentActionProof.Result as R
import dev.arrow.apk.AgentScreenPolicy as P

fun main() {
    val frame=P.Box(0,0,300,500)
    fun page(t:Long, nodes:List<P.Node>, win:Int=4, pkg:String="dev.arrow.catalog", bounds:P.Box=frame)=
        P.Page(pkg,win,bounds,nodes,t)
    val browse=P.Node("r/0","button","browse",frame,listOf("Browse books"),tap=true)
    val result=P.Node("r/0","label","results",frame,listOf("Books"))
    val field=P.Node("r/1","edit","search",frame,listOf("Search"),edit=true,value="")
    val row=P.Node("r/1/0","row","row",frame.copy(top=80),listOf("Moon"))
    val list=P.Node("r/1","list","list",frame,forward=true)
    val tap=AgentStep("tap","Browse books","")
    fun proof()=AgentActionProof(page(80,listOf(browse)),0,tap,100)
    fun resultProof(switch:P.Node)=AgentActionProof(page(80,listOf(switch)),0,tap,100)
    val navigation=proof()
    check(navigation.sample(page(200,listOf(result)),200)==R.WAIT)
    check(navigation.sample(page(300,listOf(result)),300)==R.WAIT)
    check(navigation.sample(page(640,listOf(result)),640)==R.NAVIGATION_CHANGE)
    check(navigation.sample(page(800,listOf(result)),800)==R.UNRESOLVED)
    val actuallyToggled=resultProof(browse.copy(checked=false))
    val on=browse.copy(checked=true)
    check(actuallyToggled.sample(page(300,listOf(on)),300)==R.WAIT)
    check(actuallyToggled.sample(page(650,listOf(on)),650)==R.VERIFIED)
    val unstable=proof()
    check(unstable.sample(page(200,listOf(result)),200)==R.WAIT)
    val changed=result.copy(labels=listOf("Another page"))
    check(unstable.sample(page(500,listOf(changed)),500)==R.WAIT)
    check(unstable.sample(page(750,listOf(result)),750)==R.WAIT)
    check(unstable.sample(page(4101,listOf(result)),4101)==R.UNRESOLVED)
    for (wrong in listOf(
        page(201,listOf(result),win=5),
        page(201,listOf(result),pkg="dev.arrow.otherapp"),
        page(201,listOf(result),bounds=frame.copy(bottom=320)),
        page(100,listOf(result)),
        page(999,listOf(result)),
        null,
    )) check(proof().sample(wrong,300)==R.UNRESOLVED)

    val type=AgentStep("type","Search","Moon")
    fun typing()=AgentActionProof(page(80,listOf(field)),0,type,100)
    val exact=typing()
    val desired=field.copy(value="Moon")
    check(exact.sample(page(200,listOf(desired)),200)==R.WAIT)
    check(exact.sample(page(600,listOf(desired)),600)==R.VERIFIED)
    val wrongText=typing()
    val notDesired=field.copy(value="Sun")
    check(wrongText.sample(page(200,listOf(notDesired)),200)==R.WAIT)
    check(wrongText.sample(page(650,listOf(notDesired)),650)==R.WAIT)

    val forward=AgentStep("forward","","")
    val scrolling=AgentActionProof(page(80,listOf(list,row)),0,forward,100)
    val moved=row.copy(box=row.box.copy(top=50))
    check(scrolling.sample(page(200,listOf(list,moved)),200)==R.WAIT)
    check(scrolling.sample(page(650,listOf(list,moved)),650)==R.VERIFIED)

    val searchTap=AgentStep("tap","Search","")
    val searchButton=browse.copy(labels=listOf("Search"))
    val search=AgentActionProof(page(80,listOf(searchButton)),0,searchTap,100,true,type)
    check(search.sample(page(200,listOf(field)),200)==R.WAIT)
    check(search.sample(page(650,listOf(field)),650)==R.VERIFIED)
    println("Agent proof checks fresh stable navigation, exact operations, unsafe scopes and no replay.")
}
