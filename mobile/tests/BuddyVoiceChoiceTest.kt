package dev.arrow.apk

fun main() {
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
