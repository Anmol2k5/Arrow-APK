package dev.arrow.apk

fun main() {
    check(BuddyGemini.validModel("gemini-2.5-flash"))
    check(!BuddyGemini.validModel("gemini-foo?key=bad"))
    val body=org.json.JSONObject(BuddyGemini.request("goal"))
    check(body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")=="goal")
    val response="""{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"{\"choice\":2}"}]}}]}"""
    check(AgentBrain.parse(BuddyGemini.response(response),5)==2)
    for(bad in listOf(response.replace("STOP","SAFETY"),response.replace(":2}",":999}"),"{}")){
        check(runCatching { BuddyGemini.response(bad) }.isFailure)
    }
    check(BuddyDraft.matches("Hey Arrow, please WhatsApp draft Meet at five!"))
    check(BuddyDraft.body("Hey Arrow, please WhatsApp draft Meet at five!")=="Meet at five!")
    check(BuddyDraft.matches("WhatsApp draft:") && BuddyDraft.body("WhatsApp draft:")==null)
    check(BuddyDraft.matches("Please WhatsApp draft password 7890") && BuddyDraft.body("Please WhatsApp draft password 7890")==null)
    check(BuddyDraft.body("WhatsApp draft I will be late!")=="I will be late!")
    check(BuddyDraft.body("WhatsApp draft password 7890")==null)
    check(BuddyDraft.body("send to Rahul")==null)
    check(BuddyDraft.body("व्हाट्सऐप ड्राफ्ट नमस्ते")=="नमस्ते")
    class FakeModel(val reply: String) : AgentBrain.Model {
        var requests = 0
        override fun choose(prompt: String): String {
            requests++
            check(prompt.contains("Where can I see my saved videos"))
            check(prompt.contains("Videos") && !prompt.contains("com.google"))
            return reply
        }
        override fun cancel() {}
    }
    val index = DeviceBrain.goals.indexOf("Videos")+1
    for (n in listOf(index,0,999)) {
        val device = BuddyVoiceChoice()
        val model = FakeModel("""{"choice":$n}""")
        val brain = AgentBrain(device,model)
        val result = brain.turn("Where can I see my saved videos")
        check(model.requests == 1)
        if (n == index) {
            check(result == AgentBrain.Result.REVIEW && device.proposed(result) == "Videos")
        } else check(device.proposed(result) == null)
        brain.cancel()
        check(device.proposed(result) == null)
    }
    for (text in listOf("send a message", "password 123456", "call John", "delete my photos")) {
        val model = FakeModel("invalid")
        val device = BuddyVoiceChoice()
        check(AgentBrain(device,model).turn(text) == AgentBrain.Result.BLOCKED)
        check(model.requests == 0)
    }
    println("Buddy voice consent boundary and AI nominations passed")
}
