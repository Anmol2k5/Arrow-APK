package dev.arrow.apk

import android.os.Handler
import android.os.SystemClock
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
    val previewEveryRequest: Boolean get() = true
    val lastIssue: NavigationProviderIssue? get()=null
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
    private val ledger=NavigationRequestLedger()
    override val remaining get()=ledger.remaining
    override var lastIssue:NavigationProviderIssue?=null
        private set
    private var expiry:Runnable?=null
    override fun cancel(){
        ledger.cancel()
        expiry?.let{main.removeCallbacks(it)};expiry=null
        val old=active ?: return
        active=null
        thread(isDaemon=true){runCatching{old.disconnect()}}
    }
    private class RemoteStatus(val code:Int):Exception()
    override fun ask(route:AgentRoute,done:(AgentPlanner.Proposal?)->Unit) {
        check(Looper.myLooper()==Looper.getMainLooper())
        if(active!=null){done(null);return}
        val lease=ledger.begin(route.prompt,SystemClock.elapsedRealtime())
        if(lease==null){lastIssue=NavigationProviderIssue.BUDGET;done(null);return}
        lastIssue=null
        val c=try{url.openConnection() as HttpsURLConnection}catch(e:Exception){
            ledger.cancel();lastIssue=NavigationProviderIssue.NETWORK;done(null);return
        }
        active=c
        val deadline=Runnable{if(active===c){cancel();lastIssue=NavigationProviderIssue.TIMEOUT;done(null)}}
        expiry=deadline;main.postDelayed(deadline,10000)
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
                val status=c.responseCode
                if(status!=200)throw RemoteStatus(status)
                check(c.contentType?.substringBefore(';')?.trim()=="application/x-ndjson")
                val data=c.inputStream.use { input->
                    val bytes=java.io.ByteArrayOutputStream()
                    val chunk=ByteArray(1024)
                    while(active===c){
                        val n=input.read(chunk)
                        if(n<0)break
                        require(bytes.size()+n<=16384)
                        bytes.write(chunk,0,n)
                    }
                    bytes.toByteArray()
                }
                route.providerChoice(NavigationRelayReply.decode(data))
            }
            runCatching{c.disconnect()}
            main.post{if(active===c){
                main.removeCallbacks(deadline);expiry=null;active=null
                if(!ledger.finish(lease,SystemClock.elapsedRealtime())){lastIssue=NavigationProviderIssue.TIMEOUT;done(null)}
                else {
                    lastIssue=when(val e=result.exceptionOrNull()){
                        is RemoteStatus -> NavigationProviderIssue.status(e.code)
                        is NavigationRelayReply.Incomplete -> NavigationProviderIssue.TEMPORARY
                        is java.net.SocketTimeoutException -> NavigationProviderIssue.TIMEOUT
                        is java.io.IOException -> NavigationProviderIssue.NETWORK
                        null -> null
                        else -> NavigationProviderIssue.INVALID
                    }
                    done(result.getOrNull())
                }
            }}
        }
    }
}
