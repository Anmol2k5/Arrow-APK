package dev.arrow.apk

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

internal interface NavigationPlanner {
    val endpoint: String
    val provider: String
    val remaining: Int
    val previewEveryRequest: Boolean get() = false
    fun cancel()
    fun ask(route: AgentRoute, done: (AgentPlanner.Proposal?) -> Unit)
}

/** Bound to a single Assist plan. Never persist the token, follow redirects or log the response. */
internal class AgentRouteClient(override val endpoint:String, private val token:String, override val provider:String) : NavigationPlanner {
    private val url=URI(endpoint).also {
        require(endpoint.length<=2048 && it.scheme=="https" && it.host!=null && it.rawUserInfo==null &&
            it.rawPath=="/v1/chat" && it.rawQuery==null && it.rawFragment==null)
        require(token.matches(Regex("[A-Za-z0-9_-]{32,128}")) && !token.startsWith("sk-"))
        require(provider in setOf("openai","gemini","anthropic","compatible","openrouter","deepseek"))
    }.toURL()
    private val main=Handler(Looper.getMainLooper())
    @Volatile private var active:HttpsURLConnection?=null
    override var remaining=6
        private set
    override fun cancel(){
        val old=active ?: return
        active=null
        thread(isDaemon=true){runCatching{old.disconnect()}}
    }
    override fun ask(route:AgentRoute,done:(AgentPlanner.Proposal?)->Unit) {
        check(remaining>0 && active==null)
        remaining--
        val c=url.openConnection() as HttpsURLConnection
        active=c
        thread(isDaemon=true) {
            val result=runCatching {
                val message=JSONObject().put("role","user").put("content",route.prompt)
                val body=JSONObject().put("messages",JSONArray().put(message)).put("provider",provider)
                    .toString().toByteArray()
                c.apply {
                    instanceFollowRedirects=false
                    connectTimeout=5000
                    readTimeout=8000
                    useCaches=false
                    requestMethod="POST"
                    doOutput=true
                    setFixedLengthStreamingMode(body.size)
                    setRequestProperty("Authorization","Bearer $token")
                    setRequestProperty("Content-Type","application/json")
                    setRequestProperty("Accept","application/x-ndjson")
                }
                check(active===c)
                c.outputStream.use { check(active===c); it.write(body) }
                check(c.responseCode==200 && c.contentType?.substringBefore(';')?.trim()=="application/x-ndjson")
                val data=c.inputStream.use { input->
                    val bytes=java.io.ByteArrayOutputStream()
                    val chunk=ByteArray(1024)
                    while(active===c){
                        val n=input.read(chunk)
                        if(n<0)break
                        require(bytes.size()+n<=16384)
                        bytes.write(chunk,0,n)
                    }
                    bytes.toString("UTF-8")
                }
                val answer=StringBuilder()
                var ended=false
                for(line in data.lineSequence().filter{it.isNotBlank()}){
                    require(!ended)
                    val event=JSONObject(line)
                    when(event.getString("type")){
                        "delta"->{require(event.length()==2);answer.append(event.get("text") as String)}
                        "done"->{require(event.length()==1);ended=true}
                        else->error("Unsupported relay event")
                    }
                    require(answer.length<=128)
                }
                require(ended)
                route.resolve(answer.toString())
            }.getOrNull()
            runCatching{c.disconnect()}
            main.post{if(active===c){active=null;done(result)}}
        }
    }
}
