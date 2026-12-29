package dev.arrow.apk

import org.json.JSONObject

/** Host-JVM ownership test of real registration, replacement, revocation and brain creation.
 * No provider requests, credentials, Android UI or mocked provider success. */
fun main() {
    fun account(seconds:Int=3600,invoke:Boolean=true) = ChatGptProtocol.Session("fixture",
        JSONObject().put("access_token","unused-fixture").put("scope",ChatGptProtocol.plan+if(invoke)" resource.invoke" else "")
            .put("expires_in",seconds).put("token_type","Bearer"))
    val device = object : AgentBrain.Device {
        override fun observe(session:String,goal:String):AgentBrain.Frame? = error("Unexpected observation")
        override fun execute(request:AgentBrain.Request):AgentBrain.Receipt = error("Unexpected dispatch")
        override fun goalMet(goal:String,latest:AgentBrain.Receipt,observation:String):Boolean = false
        override fun cancel(session:String) {}
    }
    val budget=PhonePlanning.ChoiceBudget()
    repeat(3){budget.claim()}
    val full=runCatching { budget.claim() }.exceptionOrNull()
    check(full is AgentBrain.ProviderException && full.issue==AgentBrain.ProviderIssue.BUDGET)
    for ((input,expected) in listOf(
        ChatGptProtocol.HttpFailure(401) to AgentBrain.ProviderIssue.SIGN_IN,
        ChatGptProtocol.HttpFailure(403) to AgentBrain.ProviderIssue.DENIED,
        ChatGptProtocol.HttpFailure(429) to AgentBrain.ProviderIssue.RATE_LIMIT,
        ChatGptProtocol.HttpFailure(503) to AgentBrain.ProviderIssue.TEMPORARY,
        java.net.SocketTimeoutException() to AgentBrain.ProviderIssue.TIMEOUT,
        java.io.IOException("Fixture-only private error") to AgentBrain.ProviderIssue.NETWORK,
        IllegalArgumentException() to AgentBrain.ProviderIssue.INVALID_REPLY
    ))check(PhonePlanning.issue(input)==expected)
    val metadataOnly=account(invoke=false)
    check(PhonePlanning.invocationIssue(metadataOnly)==403 && PhonePlanning.invocationIssue(null)==401)
    PhonePlanning.register(metadataOnly,"Example")
    check(PhonePlanning.selection()==null && PhonePlanning.navigation()==null)
    val first = account()
    check(PhonePlanning.invocationIssue(first)==null)
    check(PhonePlanning.invocationIssue(first,first.expires-30)==401)
    PhonePlanning.register(first,"Example")
    val offered = checkNotNull(PhonePlanning.selection())
    val pkg="app.fixture.public";val window=4
    val P=AgentScreenPolicy.Page(pkg,window,AgentScreenPolicy.Box(0,0,300,500),listOf(
        AgentScreenPolicy.Node("r","android.widget.SearchView","",AgentScreenPolicy.Box(0,0,300,70)),
        AgentScreenPolicy.Node("r/0","android.widget.EditText","search_src_text",AgentScreenPolicy.Box(10,5,280,60),
            labels=listOf("Search"),edit=true,value="")),100)
    val ticket=checkNotNull(VoiceSearchDraft.capture(VoiceChoiceCohort.Scope("session",pkg,window,1,1,1),P,
        "Find red pandas please",100))
    // Refusal occurs before the HTTPS path; no authorized or synthetic request sent.
    val unapproved=checkNotNull(PhonePlanning.searchDraftModel(ticket,offered))
    check(runCatching{unapproved.choose(ticket.words)}.exceptionOrNull() is IllegalStateException)
    unapproved.cancel()
    check(runCatching{unapproved.choose(ticket.words)}.isFailure)
    val firstBrain = checkNotNull(PhonePlanning.brain(device,offered))
    check(firstBrain.active() && offered.model=="Example")
    // A second reviewed login can choose the very same visible model name.
    val next = account()
    PhonePlanning.register(next,"Example")
    check(!firstBrain.active() && PhonePlanning.brain(device,offered)==null)
    check(PhonePlanning.searchDraftModel(ticket,offered)==null)
    val fresh = checkNotNull(PhonePlanning.selection())
    check(fresh !== offered)
    PhonePlanning.revoke(first)
    check(PhonePlanning.brain(device,fresh)?.active()==true)
    // Display metadata alone must never recreate an approved generation.
    check(PhonePlanning.brain(device,PhonePlanning.NavigationSelection("Example"))==null)
    // Losing an invocation grant during a renewed login invalidates the previous
    // registration even if it still has an unexpired catalog/model name.
    val inProgress=checkNotNull(PhonePlanning.brain(device,fresh))
    PhonePlanning.register(metadataOnly,"Example")
    check(!inProgress.active() && PhonePlanning.selection()==null)
    PhonePlanning.revoke(next)
    check(PhonePlanning.selection()==null && PhonePlanning.brain(device,fresh)==null)
    val expiring = account(1)
    PhonePlanning.register(expiring,"Example")
    check(PhonePlanning.selection()==null && PhonePlanning.selectedModel()==null)
    PhonePlanning.revoke(expiring)
    println("Navigation consent stays bound to the exact reviewed provider registration.")
}
