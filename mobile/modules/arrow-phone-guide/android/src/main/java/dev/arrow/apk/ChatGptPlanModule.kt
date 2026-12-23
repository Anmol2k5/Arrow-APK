package dev.arrow.apk

// Browser flow adapted from Freedive 5eb6c77 (MIT, copyright 2026 Larry Wang).
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.arrow.apk.ChatGptProtocol as P
import expo.modules.kotlin.Promise
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

private class PlanRequest(
    val promise: Promise, val signingIn:Boolean=false,
) {
    @Volatile var closed=false
    @Volatile var socket:ServerSocket?=null
    @Volatile var connection:HttpsURLConnection?=null

    fun cancel(){
        closed=true
        runCatching{socket?.close()}
        connection?.let { thread { runCatching { it.disconnect() } } }
    }

    fun <T> request(endpoint:String,body:String?=null,session:P.Session?=null,read:(InputStream)->T):T{
        check(!closed)
        val http=URL(endpoint).openConnection() as HttpsURLConnection
        connection=http
        try{
            val chat=endpoint==P.resource+"/responses"
            http.instanceFollowRedirects=false
            http.useCaches=false
            http.connectTimeout=10000
            http.readTimeout=if(chat)45000 else 14000
            http.setRequestProperty("Accept",if(chat)"text/event-stream" else "application/json")
            if(session!=null){
                require(endpoint==P.resource+"/models" || chat)
                http.setRequestProperty("Authorization","Bearer "+session.access)
            }
            check(!closed)
            if(body!=null){
                val bytes=body.toByteArray()
                http.doOutput=true
                http.setFixedLengthStreamingMode(bytes.size)
                http.setRequestProperty("Content-Type",if(chat)"application/json" else "application/x-www-form-urlencoded")
                http.outputStream.use { check(!closed);it.write(bytes) }
            }
            check(http.responseCode==200 && !closed)
            return http.inputStream.use(read)
        }finally{http.disconnect();connection=null}
    }
    fun json(endpoint:String, body:String?=null, session:P.Session?=null):JSONObject =
        request(endpoint,body,session){ stream->
            val bytes=ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true){
                check(!closed)
                val size=stream.read(buffer)
                if(size<0)break
                require(bytes.size()+size<=1024*1024)
                bytes.write(buffer,0,size)
            }
            JSONObject(bytes.toByteArray().decodeToString(throwOnInvalidSequence=true))
        }

    /** Accept only a single state-bound GET sent to this ephemeral loopback port. */
    fun await(listener:ServerSocket,state:String,previous:String?):P.Code{
        val stop=SystemClock.elapsedRealtime()+125000
        while(!closed){
            listener.soTimeout=(stop-SystemClock.elapsedRealtime()).toInt().also{require(it>0)}
            val accepted=listener.accept().use { peer->
                val parsed=runCatching{
                    peer.soTimeout=1500
                    val input=peer.getInputStream().buffered()
                    val buf=ByteArrayOutputStream()
                    while(buf.size()<16384){
                        val byte=input.read()
                        require(byte>=0)
                        buf.write(byte)
                        if(byte==10 && buf.toString("US-ASCII").endsWith("\r\n\r\n"))break
                    }
                    val lines=buf.toString("US-ASCII").also{require(it.endsWith("\r\n\r\n"))}.split("\r\n")
                    val host=lines.drop(1).single{it.startsWith("Host:",true)}.substringAfter(':').trim()
                    require(host=="127.0.0.1:"+listener.localPort)
                    P.callback(lines.first(),state,previous)
                }
                val msg=if(parsed.isSuccess)"Return to Arrow to check sign-in. You can close this tab." else "Invalid request"
                val status=if(parsed.isSuccess)"200 OK" else "400 Bad Request"
                val headers="HTTP/1.1 $status\r\nContent-Type: text/plain\r\nCache-Control: no-store\r\n"+
                    "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'\r\nConnection: close\r\nContent-Length: ${msg.length}\r\n\r\n"
                runCatching{peer.getOutputStream().write((headers+msg).toByteArray())}
                parsed
            }
            if(accepted.isSuccess)return requireNotNull(accepted.getOrNull())
        }
        error("Cancelled")
    }
}

/** Tokens stay in process memory. No caller can set an endpoint or obtain a bearer. */
class ChatGptPlanModule:Module(){
    private val main=Handler(Looper.getMainLooper())
    private var active:PlanRequest?=null
    private var session:P.Session?=null
    private var models:List<String> = emptyList()

    private fun cancel(){
        val request=active?:return
        active=null
        main.removeCallbacksAndMessages(request)
        request.cancel()
        request.promise.reject("PLAN_STOP","Request stopped.",null)
    }

    private fun launch(promise:Promise,signingIn:Boolean=false,run:(PlanRequest,Activity)->Any){
        val activity=appContext.currentActivity
        if(activity==null || !activity.hasWindowFocus() || !ArrowShortcutOverlayService.available(activity) || active!=null){
            promise.reject("PLAN_UNAVAILABLE","Open Arrow Overlay first.",null)
            return
        }
        val request=PlanRequest(promise,signingIn)
        active=request
        main.postAtTime({if(active===request)cancel()},request,SystemClock.uptimeMillis()+if(signingIn)180000L else 65000L)
        thread(name="Arrow plan"){
            val result=runCatching{run(request,activity)}
            main.post{
                if(active!==request)return@post
                main.removeCallbacksAndMessages(request)
                active=null
                val value=result.getOrNull()
                if(value==null)promise.reject("PLAN_REQUEST","Request could not be verified.",null)
                else promise.resolve(value)
            }
        }
    }

    private fun login(request:PlanRequest, activity:Activity, change:Boolean):List<String>{
        val store=activity.getSharedPreferences("arrow_plan_registration",Context.MODE_PRIVATE)
        val host=store.getString("installation",null)?:"urn:uuid:${UUID.randomUUID()}".also{
            check(store.edit().putString("installation",it).commit())
        }
        val previous=if(change)null else store.getString("client",null)
        val state=P.random()
        val nonce=P.random()
        val verifier=P.random()
        val redirect:String
        val code=ServerSocket(0,4,InetAddress.getByName("127.0.0.1")).use{ server->
            request.socket=server
            check(!request.closed)
            redirect="http://127.0.0.1:${server.localPort}/auth/callback"
            val url=P.authorize(host,redirect,previous,state,nonce,verifier)
            main.post {
                if(active!==request)return@post
                runCatching {
                    check(activity.hasWindowFocus() && !activity.isDestroyed)
                    activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                }.onFailure {cancel()}
            }
            request.await(server,state,previous)
        }
        request.socket=null
        val tokens=request.json(P.token,P.form("grant_type" to "authorization_code","code" to code.value,
            "client_id" to code.client,"code_verifier" to verifier,"redirect_uri" to redirect,"resource" to P.resource))
        val subject=P.identity(tokens.getString("id_token"),request.json(P.issuer+"/.well-known/jwks.json"),code.client,nonce)
        if(previous!=null)require(store.getString("subject",null)==subject)
        val grant=P.Session(code.client,tokens)
        check(!request.closed && store.edit().putString("client",code.client).putString("subject",subject).commit())
        val list=P.catalog(request.json(P.resource+"/models",session=grant))
        main.post{if(active===request){session=grant;models=list}}
        return list
    }
    private fun submit(model:String,promise:Promise,buildBody:()->String){
        val grant=session
        if(grant==null || model !in models)promise.reject("PLAN_LOGIN","Sign in again.",null)
        else launch(promise){request,_->
            val body=buildBody()
            val current=if(grant.expires>System.currentTimeMillis()/1000+30)grant else {
                require(grant.refresh.isNotEmpty())
                val response=request.json(P.token,P.form("grant_type" to "refresh_token","client_id" to grant.client,
                    "refresh_token" to grant.refresh,"resource" to P.resource))
                P.Session(grant.client,response,grant.refresh).also{fresh->
                    main.post{if(active===request)session=fresh}
                }
            }
            request.request(P.resource+"/responses",body,current,P::answer)
        }
    }

    override fun definition()=ModuleDefinition{
        Name("ArrowChatGptPlan")
        AsyncFunction("available"){
            appContext.currentActivity?.let{ArrowShortcutOverlayService.available(it)}==true
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("login"){change:Boolean,promise:Promise->
            launch(promise,true){request,activity->login(request,activity,change)}
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("ask"){model:String,question:String,promise:Promise->
            submit(model,promise){P.question(model,question)}
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("askConversation"){model:String,history:String,promise:Promise->
            submit(model,promise){P.conversation(model,history)}
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("stop"){cancel()}.runOnQueue(Queues.MAIN)
        AsyncFunction("clear"){
            cancel()
            session=null
            models=emptyList()
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("signOut"){promise:Promise->
            cancel()
            val old=session
            session=null
            models=emptyList()
            if(old==null || old.refresh.isEmpty())promise.resolve(false)
            else launch(promise){request,_->
                request.request(P.issuer+"/api/accounts/oauth/revoke",P.form("client_id" to old.client,
                    "token_type_hint" to "refresh_token","token" to old.refresh)){true}
            }
        }.runOnQueue(Queues.MAIN)
        OnActivityEntersBackground {main.post{if(active?.signingIn==false)cancel()}}
        OnActivityDestroys {main.post{cancel();session=null;models=emptyList()}}
        OnDestroy {main.post{cancel();session=null;models=emptyList()}}
    }
}
