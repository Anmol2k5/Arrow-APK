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
            """{"role":"assistant","content":[{"type":"text","text":"{\"choice\":1}"}],"stop_reason":"end_turn"}"""
        else """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{\"choice\":1}"}}]}"""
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
    println("Seven API planning routes verified with simulated HTTPS, no login, no fallback, malformed responses and revocation.")
}
