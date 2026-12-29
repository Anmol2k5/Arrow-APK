package dev.arrow.apk

import org.json.JSONObject

fun main() {
    val protocol = ChatGptProtocol
    val grant=JSONObject().put("token_type","Bearer").put("access_token","fixture-no-credential").put("expires_in",3600)
    grant.put("scope",protocol.plan)
    val limited=ChatGptProtocol.Session("fixture-client",grant)
    check(!limited.canInvoke && protocol.failureCode(runCatching{limited.requireModelScope()}.exceptionOrNull(),false)=="PLAN_DENIED")
    grant.put("scope",protocol.plan+" resource.invoke")
    ChatGptProtocol.Session("fixture-client",grant).requireModelScope()
    val verifier = protocol.random()
    val url = protocol.authorize("phone", "http://localhost/auth/callback", null, "state", "nonce", verifier)
    check("code_challenge_method=S256" in url && verifier !in url)
    fun callback(query: String) = protocol.callback("GET /auth/callback?$query HTTP/1.1", "state", null)
    val valid = "code=ok&client_id=test&state=state"
    check(callback(valid)?.value == "ok")
    check(callback("error=access_denied&state=state") == null)
    for (bad in listOf("$valid&state=other", "$valid&iss=other", valid + "wrong")) {
        check(runCatching { callback(bad) }.isFailure)
    }
    val catalog = JSONObject("""{"models":[{"visibility":"list","slug":"gpt-test"},{"visibility":"hidden","slug":"hidden"}]}""")
    check(protocol.catalog(catalog) == listOf("gpt-test"))
    val listed=JSONObject("""{"object":"list","data":[{"object":"model","id":"gpt-test"},{"object":"model","id":"bad/value"},{"object":"model","visibility":"hidden","id":"hidden"}]}""")
    check(protocol.catalog(listed)==listOf("gpt-test"))
    check(runCatching {protocol.catalog(listed.put("models",org.json.JSONArray()))}.isFailure)
    check(protocol.failureCode(ChatGptProtocol.HttpFailure(403),false)=="PLAN_DENIED")
    check(protocol.failureCode(ChatGptProtocol.HttpFailure(429),false)=="PLAN_LIMIT")
    check(protocol.failureCode(java.net.SocketTimeoutException("secret"),false)=="PLAN_TIMEOUT")
    check(protocol.failureCode(java.io.IOException("secret"),false)=="PLAN_NETWORK")
    val chat="""[{"role":"user","content":"Moon"},{"role":"assistant","content":"Satellite"},{"role":"user","content":"Why?"}]"""
    val body=JSONObject(protocol.conversation("gpt-test",chat))
    check(!body.getBoolean("store") && body.getJSONArray("input").length()==3 && !body.has("tools"))
    for (bad in listOf("[]",chat.replace("assistant","system"),chat.replace("Why?",""),
        chat.replace("Moon","a".repeat(1501)),chat.replace("user","assistant"),
        (1..3).joinToString(",","[","]"){chat.drop(1).dropLast(1)})) {
        check(runCatching{protocol.conversation("gpt-test",bad)}.isFailure)
    }
    val event = """data: {"type":"response.completed","response":{"status":"completed","output":[{"type":"message","role":"assistant","status":"completed","content":[{"type":"output_text","text":"ok"}]}]}}""" + "\n"
    check(protocol.answer(event.byteInputStream()) == "ok")
    check(runCatching { protocol.answer(event.replace("completed", "incomplete").byteInputStream()) }.isFailure)
    val malformed = listOf(
        event.replace("\"status\":\"completed\"", "\"status\":\"failed\",\"status\":\"completed\""),
        event.replace("\"role\":\"assistant\"", "\"role\":\"system\",\"r\\u006fle\":\"assistant\""),
        event.replace("\"type\":\"message\"", "'type':'message'"),
        event.replace("\"type\":\"message\"", "/* malformed */\"type\":\"message\""),
        event.replace("\"status\":\"completed\"", "\"status\":\"completed\",\"x\":01"),
        "data: {\"type\":\"response.function_call_arguments.delta\"}\n"+event,
        "data: {\"type\":\"response.refusal.delta\"}\n"+event
    )
    for (bad in malformed) check(runCatching {protocol.answer(bad.byteInputStream())}.isFailure)
    check(protocol.strictObject("""{"array":[null,true,false,-1.5e+4,{"key":"value"}]}""").has("array"))
    check(runCatching{protocol.strictObject("{"+"\"x\":"+"[".repeat(41)+"0"+"]".repeat(41)+"}")}.isFailure)
    for (bad in listOf("{\"a\":1,}","{\"a\":NaN}","{\"a\":1} {}","{\"a\":1,\"\\u0061\":2}"))
        check(runCatching{protocol.strictObject(bad)}.isFailure)
    println("ChatGPT strict transport: duplicate/escaped keys, refusal/tool events and malformed/deep data rejected")
}
