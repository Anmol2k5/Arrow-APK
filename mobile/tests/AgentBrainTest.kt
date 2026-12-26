package dev.arrow.apk

import dev.arrow.apk.AgentBrain as B
import org.json.JSONObject

private class Rig : B.Device, B.Model {
    var time = 0L
    val brain = B(this, this) { time }
    val prompts = mutableListOf<String>()
    val actions = mutableListOf<B.Request>()
    val answers = ArrayDeque<Int>()
    val outcomes = ArrayDeque<B.Outcome>()
    var observeCount = 0
    var change = true
    var verified = true
    var wrong = false
    var stopAt = ""
    var enabled = true
    var stale = false
    override fun active() = enabled
    var cancelled = 0
    var label = "Search"
    var noOptionsAfterFirst = false
    var beforeObserve:(()->Unit)?=null
    var whileChoosing:(()->Unit)?=null
    var whileExecuting:(()->Unit)?=null
    var toolbar = listOf(B.Tool.OPEN, B.Tool.SEARCH, B.Tool.TAP, B.Tool.PLAY, B.Tool.PAUSE)
    override fun observe(session: String, goal: String): B.Frame {
        beforeObserve?.invoke()
        if (stopAt == "observe") brain.cancel()
        observeCount++
        return B.Frame(if (stale) "old" else "private-frame-$observeCount", "YouTube",
            if (change) "private-$observeCount" else "same", (if(noOptionsAfterFirst && observeCount>1) emptyList() else toolbar).mapIndexed { i, tool ->
                B.Option("private-key-$observeCount-$i", tool, listOf("YouTube",label,"Ronnie Gaming","Latest","Pause")[i])
            })
    }
    override fun choose(prompt: String): String {
        prompts += prompt
        whileChoosing?.invoke()
        if (stopAt == "model") brain.cancel()
        if (stopAt == "revoke") enabled = false
        if (stopAt == "expire") time += 91_000
        return """{"choice":${answers.removeFirst()}}"""
    }
    override fun execute(request: B.Request): B.Receipt {
        actions += request
        whileExecuting?.invoke()
        if (stopAt == "execute") brain.cancel()
        return B.Receipt(if (wrong) request.copy(action="unrelated") else request,
            outcomes.removeFirstOrNull() ?: B.Outcome.VERIFIED)
    }
    override fun goalMet(goal: String, latest: B.Receipt, observation: String) =
        verified && observation == "private-frame-$observeCount" && latest.request == actions.last()
    override fun cancel(session: String) { cancelled++ }
    override fun cancel() { cancelled++ }
    fun turn(goal: String, vararg choices: Int): B.Result {
        answers.addAll(choices.toList())
        return brain.turn(goal)
    }
}

// No channel or app names are encoded in production. The fixture changes menus after each step.
private class SearchFixture : B.Device, B.Model {
    var state = 0
    val trail = mutableListOf<String>()
    override fun observe(session: String, goal: String): B.Frame {
        val next = when (state) {
            0 -> B.Option("launch", B.Tool.OPEN, "Video app")
            1 -> B.Option("find", B.Tool.SEARCH, "Ronnie Gaming")
            2 -> B.Option("channel", B.Tool.TAP, "Ronnie Gaming channel")
            else -> null
        }
        val menu = listOf(B.Option("wrong", B.Tool.TAP, "Library"))
        return B.Frame("frame-$state", if (state==0) "Launcher" else "Video app",
            "hash-$state", if (state==1) listOfNotNull(next)+menu else menu+listOfNotNull(next))
    }
    override fun choose(prompt: String): String {
        val data = JSONObject(prompt.substringAfter("Data:\n"))
        val options = data.getJSONArray("choices")
        val expected = listOf("OPEN","SEARCH","TAP").getOrNull(state)
        val index = (0 until options.length()).firstOrNull {
            val item = options.getJSONObject(it)
            item.getString("tool")==expected && item.getString("label")!="Library"
        }
        return """{"choice":${index?.plus(1) ?: -1}}"""
    }
    override fun execute(request: B.Request): B.Receipt {
        check(request.observation=="frame-$state")
        trail += request.key
        state++
        return B.Receipt(request, B.Outcome.VERIFIED)
    }
    override fun goalMet(goal: String, latest: B.Receipt, observation: String) =
        observation=="frame-3" && latest.request.key=="channel"
    override fun cancel(session: String) {}
    override fun cancel() {}
}

private fun checkReplacementRaces() {
    val r=Rig()
    check(!r.brain.mayReplace() && !r.brain.cancelWhileChoosing())
    val entered=java.util.concurrent.CountDownLatch(1)
    val released=java.util.concurrent.CountDownLatch(1)
    r.beforeObserve={check(!r.brain.cancelWhileChoosing())}
    r.whileChoosing={entered.countDown();check(released.await(4,java.util.concurrent.TimeUnit.SECONDS))}
    val result=java.util.concurrent.FutureTask { r.turn("Find Library",1) }
    val worker=Thread(result).apply { isDaemon=true; start() }
    try {
        check(entered.await(3,java.util.concurrent.TimeUnit.SECONDS))
        check(r.brain.mayReplace() && r.brain.cancelWhileChoosing())
        check(!r.brain.cancelWhileChoosing())
        r.brain.cancel()  // emergency Stop cannot double-run either cancellation
    } finally { released.countDown() }
    check(result.get(3,java.util.concurrent.TimeUnit.SECONDS)==B.Result.CANCELLED)
    worker.join(900)
    check(r.actions.isEmpty() && r.cancelled==2 && !r.brain.active())
    val active=Rig()
    active.whileExecuting={ check(!active.brain.cancelWhileChoosing()) }
    active.whileChoosing={ if(active.prompts.size>1)check(!active.brain.cancelWhileChoosing()) }
    check(active.turn("Find Videos",1,-1)==B.Result.COMPLETE && active.actions.size==1)
    val stale=Rig()
    stale.outcomes.add(B.Outcome.STALE_OBSERVATION)
    stale.whileChoosing={if(stale.prompts.size>1)check(!stale.brain.cancelWhileChoosing())}
    check(stale.turn("Find Videos",1,0)==B.Result.CLARIFY)
    check(stale.brain.lastRetry==B.Retry(1,B.Outcome.STALE_OBSERVATION))
    check(active.brain.lastRetry==null)
}
fun main() {
    for(kind in B.ProviderIssue.values()){
        val r=Rig();r.whileChoosing={throw B.ProviderException(kind)}
        check(r.turn("Open Library",1)==if(kind==B.ProviderIssue.BUDGET)B.Result.LIMIT else B.Result.FAILED)
        check(r.actions.isEmpty() && r.brain.lastProviderIssue==kind && r.brain.untouched())
    }
    val partial=Rig();partial.whileChoosing={if(partial.actions.isNotEmpty())throw B.ProviderException(B.ProviderIssue.TIMEOUT)}
    check(partial.turn("Find Library",1,2)==B.Result.FAILED)
    check(partial.actions.size==1 && !partial.brain.untouched() && partial.brain.lastProviderIssue==B.ProviderIssue.TIMEOUT)

    checkReplacementRaces()
    val fixture = SearchFixture()
    check(B(fixture, fixture).turn("Open Ronnie Gaming channel in Video app")==B.Result.COMPLETE)
    check(fixture.trail==listOf("launch","find","channel"))
    val r = Rig()
    listOf("Open YouTube","Search Ronnie Gaming","Open his channel","Play the latest","Pause it")
        .forEachIndexed { i, goal ->
            check(r.turn(goal, i+1, -1) == B.Result.COMPLETE)
            check(r.actions.last().key == "private-key-${i*2+1}-$i")
        }
    check("Search Ronnie Gaming" in r.prompts[4] && "Open YouTube" !in r.prompts.last())
    check(r.prompts.none { "private-" in it })
    check(r.actions.map { it.session }.distinct().size == 1 && r.actions.map { it.action }.distinct().size == 5)
    r.time += 91_000
    check(r.turn("Next", 1) == B.Result.LIMIT)
    val multi = Rig()
    multi.outcomes.add(B.Outcome.STALE_OBSERVATION)
    check(multi.turn("Search Ronnie Gaming and play latest", 1, 2, 3, 4, -1) == B.Result.COMPLETE)
    check("STALE_OBSERVATION" in multi.prompts[1] && multi.observeCount == 5)
    for (stop in listOf("observe","model","execute")) {
        val test = Rig().apply { stopAt = stop }
        check(test.turn("Search", 1, 2) == B.Result.CANCELLED)
        check(test.actions.size == if (stop == "execute") 1 else 0)
        check(test.turn("Next", 1) == B.Result.CANCELLED && test.cancelled == 2)
    }
    val expired = Rig().apply { stopAt = "expire" }
    check(expired.turn("Open", 1) == B.Result.LIMIT && expired.actions.isEmpty())
    check(Rig().turn("Open", -1) == B.Result.UNVERIFIED)
    check(Rig().apply { verified = false }.turn("Open", 1,-1) == B.Result.UNVERIFIED)
    check(Rig().apply { wrong = true }.turn("Open", 1) == B.Result.UNVERIFIED)
    check(Rig().turn("Open", 0) == B.Result.CLARIFY)
    val loop = Rig().apply { change = false }
    check(loop.turn("Open", 1,1) == B.Result.LIMIT && loop.actions.size == 1)
    val revoked = Rig().apply { stopAt = "revoke" }
    check(revoked.turn("Open", 1) == B.Result.CANCELLED && revoked.actions.isEmpty())
    val finalOnly = Rig().apply { noOptionsAfterFirst=true }
    check(finalOnly.turn("Open",1)==B.Result.COMPLETE && finalOnly.prompts.size==1 && finalOnly.actions.size==1)
    val unresolved = Rig().apply { noOptionsAfterFirst=true; verified=false }
    check(unresolved.turn("Open",1)==B.Result.CLARIFY && unresolved.prompts.size==1 && unresolved.actions.size==1)
    val replay = Rig().apply { stale = true }
    check(replay.turn("Open", 1, 2) == B.Result.UNVERIFIED && replay.actions.size == 1)
    val retry = Rig().apply { change = false; outcomes.add(B.Outcome.NO_CHANGE) }
    check(retry.turn("Search", 1, 2, -1) == B.Result.COMPLETE)
    check(retry.actions.last().key == "private-key-2-1")
    val remaining = JSONObject(retry.prompts[1].substringAfter("Data:\n")).getJSONArray("choices")
    check(remaining.length()==4 && remaining.getJSONObject(0).getInt("choice")==2)
    val ambiguous = Rig().apply { toolbar = listOf(B.Tool.TAP, B.Tool.TAP); label = " YouTube  " }
    check(ambiguous.turn("Open", 1) == B.Result.CLARIFY && ambiguous.actions.isEmpty())
    val private = Rig()
    check(private.turn("Enter OTP 987654",1) == B.Result.BLOCKED && private.prompts.isEmpty())
    for (sensitive in listOf("ओटीपी बताओ", "find ९ ८ ७ ६", "api key", "find 1-2-3-4", "Find www.example.com")) {
        check(private.turn(sensitive, 1) == B.Result.BLOCKED && private.prompts.isEmpty())
        val screen = Rig().apply { label = sensitive }
        check(screen.turn("Search", 1) == B.Result.BLOCKED && screen.prompts.isEmpty())
    }
    for ((code, expected) in listOf(B.Outcome.BLOCKED to B.Result.BLOCKED,
        B.Outcome.CONFIRMATION_REQUIRED to B.Result.REVIEW,
        B.Outcome.EXECUTED_UNVERIFIED to B.Result.UNVERIFIED)) {
        val test = Rig().apply { outcomes.add(code) }
        check(test.turn("Open", 1, 2) == expected && test.actions.size == 1)
    }
    for (bad in listOf("""{"choice":1,"choice":2}""","""{"choice":1,"tap":true}""",
        """{"choice":"1"}""","""{"choice":6}""","""{"choice":-2}""","tap 1")) check(B.parse(bad, 5) == null)
    val body = JSONObject(ChatGptProtocol.planning("test", r.prompts.first()))
    check(!body.getBoolean("store") && body.getBoolean("stream") && !body.has("tools"))
    check(body.getJSONArray("input").getJSONObject(0).getString("content") == r.prompts.first())
    println("Agent brain tests passed")
}
