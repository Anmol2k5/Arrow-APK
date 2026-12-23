package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P

/** Cross-component regression: a reviewed native Page and a fresh Page with new IDs work together. */
fun main() {
    val policy=DeviceActionPolicy{4000}
    val pkg="dev.arrow.catalog"
    val box=P.Box(0,0,360,720)
    val node=P.Node("r/0","android.widget.Button","browse",box,listOf("Browse books"),tap=true)
    val page=P.Page(pkg,5,box,listOf(node),4000)
    fun observe(p:P.Page=page)=checkNotNull(DeviceScreenProjection.snapshot(p))
    check(policy.startFromNativeUser("session",pkg))
    val before=observe()
    val after=observe()
    check(before.id!=after.id && before.fingerprint==after.fingerprint)
    val req=DeviceActionRequest(sessionId="session",actionId="browse",observationId=before.id,targetPackage=pkg,
        type=DeviceActionType.TAP,targetElementId=DeviceScreenProjection.elementIdForIndex(before,0))
    val ticket=checkNotNull(policy.stage(req,before).ticket)
    check(policy.approveFromNativeUser(ticket,req,after))
    val lease=checkNotNull(policy.consume(ticket,req,after));check(policy.isCurrent(lease))
    policy.finish(lease);check(!policy.isCurrent(lease))
    check(policy.startFromNativeUser("session",pkg))
    val old=checkNotNull(policy.stage(req,before).ticket)
    val replaced=observe(P.Page(pkg,5,box,listOf(node.copy(selected=true)),4000))
    check(!policy.approveFromNativeUser(old,req,replaced))
    val afterChange=checkNotNull(policy.stage(req,before).ticket)
    val withheld=observe(P.Page(pkg,5,box,listOf(node.copy(labels=listOf("Sensitive private title"))),4000))
    check(!policy.approveFromNativeUser(afterChange,req,withheld))
    println("DeviceEngineSafetyIntegratedTest: projected native receipts and selection change verified")
}
