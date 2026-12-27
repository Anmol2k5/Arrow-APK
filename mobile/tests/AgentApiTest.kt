package dev.arrow.apk

import java.io.ByteArrayOutputStream
import java.net.URL
import java.net.URLStreamHandler
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import dev.arrow.apk.AgentBrain as B

// This suite runs in its own JVM. No request may leave the process.
private class Wire(url:URL):HttpsURLConnection(url){
    val sent=ByteArrayOutputStream()
    var code=200
    var onReply:()->Unit={}
    override fun getOutputStream()=sent
    override fun getResponseCode()=code
    override fun getInputStream():java.io.InputStream {
        onReply()
        val json=if(url.host=="api.anthropic.com")
            """{"role":"assistant","content":[{"type":"text","text":"{\"choice\":1}"}],"stop_reason":"end_turn","usage":{"input_tokens":13,"output_tokens":4}}"""
        else """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{\"choice\":1}"}}],"usage":{"prompt_tokens":12,"completion_tokens":3,"total_tokens":15}}"""
        return json.byteInputStream()
    }
    override fun connect(){}
    override fun disconnect(){}
    override fun usingProxy()=false
    override fun getCipherSuite()="test"
    override fun getLocalCertificates()=null
    override fun getServerCertificates()=null
}

private class ExampleDevice:B.Device{
    var reads=0
    var sent=0
    override fun observe(session:String,goal:String)=B.Frame("private-${++reads}","Gallery","frame-$reads",
        if(sent>0)emptyList() else listOf(B.Option("private-target",B.Tool.TAP,"Photos")))
    override fun execute(request:B.Request):B.Receipt{
        check(request.key=="private-target")
        sent++
        return B.Receipt(request,B.Outcome.VERIFIED)
    }
    override fun goalMet(goal:String,latest:B.Receipt,observation:String)=sent==1 && reads>=2
    override fun cancel(session:String){}
}
private class RoutedDevice(val labels:List<String>,val results:List<B.Outcome>):B.Device{
    var actions=0
    override fun contract(goal:String)=B.Contract.DESTINATION
    override fun observe(session:String,goal:String):B.Frame {
        val choices=labels.getOrNull(actions)?.split("|")?.mapIndexed{i,label->
            B.Option("private-$actions-$i",B.Tool.TAP,label)
        }.orEmpty()
        return B.Frame("private-$actions","Gallery","rotating-$actions",choices)
    }
    override fun execute(request:B.Request):B.Receipt {
        check(request.key=="private-$actions-0")
        return B.Receipt(request,results[actions++])
    }
    override fun goalMet(goal:String,latest:B.Receipt,observation:String)=
        actions==labels.size && latest.outcome==B.Outcome.VERIFIED
    override fun cancel(session:String){}
}

fun main(){
    val wires=mutableListOf<Wire>()
    var status=200
    var beforeReply:()->Unit={}
    URL.setURLStreamHandlerFactory { scheme ->
        if(scheme!="https")return@setURLStreamHandlerFactory null
        object:URLStreamHandler(){
            override fun openConnection(url:URL)=Wire(url).also{
                it.onReply=beforeReply;it.code=status;wires.add(it)
            }
        }
    }
    val token="fixture-only-token"
    fun api(origin:String)=AgentApi(AgentApi.CUSTOM,"example",token,origin)
    for(host in listOf("http://api.example","https://user@api.example","https://api.example/foo",
        "https://api.example?foo","https://127.0.0.1","https://localhost","https://api.example#test"))
        check(runCatching{api(host)}.isFailure)
    check(runCatching{AgentApi("OpenAI","model",token,"https://api.example")}.isFailure)
    check(runCatching{AgentApi("OpenAI","model","bad\nheader")}.isFailure)
    for(name in AgentApi.endpoints.keys+AgentApi.CUSTOM){
        val config=if(name==AgentApi.CUSTOM)api("https://api.example") else AgentApi(name,"fixture/model",token)
        val registration=PhonePlanning.activate(config)
        val device=ExampleDevice()
        val brain=checkNotNull(PhonePlanning.brain(device,registration))
        PhonePlanning.revoke(null)
        check(PhonePlanning.selection()===registration && brain.active())
        val count=wires.size
        check(brain.turn("Open Photos")==B.Result.COMPLETE){"$name ${brain.lastProviderIssue}"}
        check(device.sent==1 && wires.size==count+1)
        val wire=wires.last()
        check(wire.url.toString()==config.endpoint && !wire.instanceFollowRedirects)
        check(wire.getRequestProperty("Content-Type")=="application/json")
        if(name=="Anthropic")check(wire.getRequestProperty("x-api-key")==token && wire.getRequestProperty("Authorization")==null)
        else check(wire.getRequestProperty("Authorization")=="Bearer $token")
        val body=wire.sent.toString("UTF-8")
        check(!body.contains(token) && !body.contains("private-target") && body.contains("Photos"))
        check(JSONObject(body).getString("model")==config.model)
        val pending=checkNotNull(PhonePlanning.brain(device,registration))
        PhonePlanning.activate(config)
        check(!pending.active() && PhonePlanning.brain(device,registration)==null)
    }
    val dual=AgentApi("OpenAI","fast",token,recoveryModel="strong")
    for(invalid in listOf("fast","a b","https://evil.example",token))
        check(runCatching{AgentApi("OpenAI","fast",token,recoveryModel=invalid)}.isFailure)
    fun route(config:AgentApi,labels:List<String>,results:List<B.Outcome>,expected:B.Result,models:List<String>){
        val start=wires.size
        val device=RoutedDevice(labels,results)
        val brain=checkNotNull(PhonePlanning.brain(device,PhonePlanning.activate(config)))
        check(brain.turn("Open Photos")==expected)
        val calls=wires.drop(start)
        check(calls.all{it.url.toString()==config.endpoint && "private-" !in it.sent.toString("UTF-8")})
        check(calls.map{JSONObject(it.sent.toString("UTF-8")).getString("model")}==models)
        check(device.actions==results.size)
    }
    val stale=B.Outcome.STALE_OBSERVATION
    val missing=B.Outcome.TARGET_NOT_FOUND
    val ok=B.Outcome.VERIFIED
    route(dual,listOf("Menu","Menu","Browse"),listOf(stale,missing,ok),B.Result.COMPLETE,listOf("fast","strong","fast"))
    route(dual,listOf("Menu","Browse","Menu"),listOf(ok,ok,ok),B.Result.COMPLETE,listOf("fast","fast","strong"))
    route(dual,listOf("Menu","Menu","Menu"),listOf(stale,missing),B.Result.LIMIT,listOf("fast","strong"))
    route(dual,listOf("Menu|Browse","Browse|Menu"),listOf(B.Outcome.NO_CHANGE,ok),B.Result.COMPLETE,listOf("fast","strong"))
    route(dual,listOf("Menu","Menu"),listOf(B.Outcome.NO_CHANGE),B.Result.LIMIT,listOf("fast"))
    route(dual,listOf("Menu","Browse"),listOf(B.Outcome.EXECUTED_UNVERIFIED),B.Result.UNVERIFIED,listOf("fast"))
    route(AgentApi("OpenAI","fast",token),listOf("Menu","Menu"),listOf(stale,ok),B.Result.COMPLETE,listOf("fast","fast"))
    val revoked=RoutedDevice(listOf("Menu","Browse"),listOf(stale))
    val first=wires.size
    beforeReply={if(wires.size==first+2)PhonePlanning.disableApi()}
    val pendingRecovery=checkNotNull(PhonePlanning.brain(revoked,PhonePlanning.activate(dual)))
    check(pendingRecovery.turn("Open Photos")!=B.Result.COMPLETE)
    check(revoked.actions==1 && wires.size==first+2 && !pendingRecovery.active())
    beforeReply={}
    val entry=api("https://api.example")
    for(bad in listOf("""{"choices":[]}""","""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"{}"}}]}""",
        """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{}","tool_calls":[]}}]}""",
        """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{}","content":"{}"}}]}""",
        "x".repeat(65537)))check(runCatching{entry.answer(bad.byteInputStream())}.isFailure)
    for(http in listOf(301,401,403,429,500,200)){
        status=http
        if(http==200)beforeReply={PhonePlanning.disableApi()}
        val device=ExampleDevice()
        val count=wires.size
        val brain=checkNotNull(PhonePlanning.brain(device,PhonePlanning.activate(entry)))
        check(brain.turn("Open Photos")!=B.Result.COMPLETE)
        check(device.sent==0 && wires.size==count+1)
    }
    check(PhonePlanning.selection()==null)
    beforeReply={}
    val active=PhonePlanning.activate(entry)
    val probe=checkNotNull(PhonePlanning.apiProbe(active))
    val before=wires.size
    ArrowIslandSessions.stopAll()
    check(runCatching{probe.choose("Open Photos")}.isFailure && wires.size==before)
    check(B.parse(checkNotNull(PhonePlanning.apiProbe(active)).choose("Open Photos"),1)==1)
    PhonePlanning.disableApi()
    // A new native runtime/brain does not reset the activation ceiling. A failed
    // transport counts and one recovery model cannot evade the same budget.
    status=200;beforeReply={}
    val limited=AgentApi("OpenAI","fast",token,recoveryModel="strong",requestLimit=2)
    val scope=PhonePlanning.activate(limited)
    val opened=wires.size
    check(checkNotNull(PhonePlanning.brain(ExampleDevice(),scope)).turn("Open Photos")==B.Result.COMPLETE)
    val firstUsage=checkNotNull(PhonePlanning.apiUsage(scope))
    check(firstUsage.attempts==1 && firstUsage.remaining==1 && firstUsage.measured==1 && firstUsage.inputTokens==12L && firstUsage.outputTokens==3L)
    status=429
    check(checkNotNull(PhonePlanning.brain(ExampleDevice(),scope)).turn("Open Photos")!=B.Result.COMPLETE)
    check(wires.size==opened+2 && PhonePlanning.apiUsage(scope)?.remaining==0)
    status=200
    val blocked=ExampleDevice()
    val exhausted=checkNotNull(PhonePlanning.brain(blocked,scope))
    check(exhausted.turn("Open Photos")!=B.Result.COMPLETE && exhausted.lastProviderIssue==B.ProviderIssue.BUDGET)
    check(blocked.sent==0 && wires.size==opened+2)
    val renewal=PhonePlanning.activate(limited)
    check(PhonePlanning.apiUsage(scope)==null && PhonePlanning.apiUsage(renewal)?.remaining==2 && !exhausted.active())
    val probe2=checkNotNull(PhonePlanning.apiProbe(renewal))
    check(B.parse(probe2.choose("Open Photos"),1)==1 && PhonePlanning.apiUsage(renewal)?.remaining==1)
    PhonePlanning.disableApi()
    val localBudget=limited.usage()
    localBudget.claim()
    val badUsage="""{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{\"choice\":1}"}}],"usage":{"prompt_tokens":-1,"completion_tokens":3,"total_tokens":2}}"""
    check(B.parse(limited.answer(badUsage.byteInputStream(),localBudget),1)==1)
    check(localBudget.snapshot().finished==1 && localBudget.snapshot().measured==0)
    val anthropic=AgentApi("Anthropic","fixture-model",token)
    val anthropicBudget=anthropic.usage();anthropicBudget.claim()
    val usageReply="""{"role":"assistant","content":[{"type":"text","text":"{\"choice\":1}"}],"stop_reason":"end_turn","usage":{"input_tokens":7,"output_tokens":2}}"""
    check(B.parse(anthropic.answer(usageReply.byteInputStream(),anthropicBudget),1)==1)
    check(anthropicBudget.snapshot().inputTokens==7L && anthropicBudget.snapshot().outputTokens==2L)
    for(n in listOf(0,61,-1))check(runCatching{AgentApi("OpenAI","model",token,requestLimit=n)}.isFailure)
    println("V12 activation budget: successful/failed attempts, no silent reset, renewal, probe, invalid and typed usage metadata passed.")
    println("Seven API planning routes verified with simulated HTTPS, no login, opt-in same-provider recovery, malformed responses and revocation.")
}
