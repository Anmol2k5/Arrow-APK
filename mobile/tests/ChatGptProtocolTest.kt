package dev.arrow.apk

import org.json.JSONObject

fun main() {
    val protocol = ChatGptProtocol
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
    val event = """data: {"type":"response.completed","response":{"status":"completed","output":[{"type":"message","role":"assistant","status":"completed","content":[{"type":"output_text","text":"ok"}]}]}}""" + "\n"
    check(protocol.answer(event.byteInputStream()) == "ok")
    check(runCatching { protocol.answer(event.replace("completed", "incomplete").byteInputStream()) }.isFailure)
}
