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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import kotlin.concurrent.thread

private class PlanRequest(
    val promise: Promise, val signingIn:Boolean=false, val sceneOwner:String?=null,
    val stopEpoch:Long=ArrowIslandSessions.stopEpoch(),
) : PlanningHttp() {
    /** A delayed callback cannot revive a request even before main-thread Stop cleanup runs. */
    fun current() = !closed && stopEpoch==ArrowIslandSessions.stopEpoch()
    override fun requestCurrent() = current()
    @Volatile var socket:ServerSocket?=null
    override fun cancel(){
        super.cancel()
        runCatching{socket?.close()}
    }
    fun json(endpoint:String, body:String?=null, session:P.Session?=null):JSONObject =
        request(endpoint,body,session){ stream->
            check(current())
            val bytes=ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true){
                check(current())
                val size=stream.read(buffer)
                if(size<0)break
                require(bytes.size()+size<=1024*1024)
                bytes.write(buffer,0,size)
            }
            P.strictObject(bytes.toByteArray().decodeToString(throwOnInvalidSequence=true))
        }

    /** Accept only a single state-bound GET sent to this ephemeral loopback port. */
    fun await(listener:ServerSocket,state:String,previous:String?):P.Code{
        val stop=SystemClock.elapsedRealtime()+125000
        while(current()){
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
    private var apiDialog:android.app.AlertDialog?=null
    private fun apiLabel()=PhonePlanning.apiSelection()?.let{"${it.recipient} · ${it.model}"}.orEmpty()
    // Foreground only. This opaque handle names exactly one account grant + model,
    // and cannot be used for conversation, navigation, tokens or arbitrary endpoints.
    private val skillGrants=SkillMatchGrant<P.Session>()
    private val stopProviderWork=Runnable {
        val stoppedEpoch=ArrowIslandSessions.stopEpoch()
        val invalidate=Runnable {
            if(ArrowIslandSessions.stopEpoch()==stoppedEpoch){
                apiDialog?.dismiss()
                skillGrants.invalidate()
                sceneGrants.invalidate()
            }
            // Includes ordinary chat and sign-in, not only creative/skill requests.
            // Never cancel a new request started after this Stop.
            if(active?.let{it.stopEpoch < stoppedEpoch}==true)cancel()
        }
        if(Looper.getMainLooper()==Looper.myLooper())invalidate.run() else main.post(invalidate)
    }
    private val sceneGrants=UniversalSceneGrant<P.Session>()
    private var session:P.Session?=null
        set(value) {
            sceneGrants.invalidate()
            skillGrants.invalidate()
            PhonePlanning.revoke(field)
            field=value
        }
    private var models:List<String> = emptyList()

    private fun cancel(timedOut:Boolean=false){
        val request=active?:return
        active=null
        main.removeCallbacksAndMessages(request)
        request.cancel()
        request.promise.reject(if(timedOut)"PLAN_TIMEOUT" else "PLAN_STOP","Request stopped.",null)
    }

    private fun launch(promise:Promise,signingIn:Boolean=false,sceneOwner:String?=null,stillOwned:()->Boolean={true},run:(PlanRequest,Activity)->Any){
        val activity=appContext.currentActivity
        if(activity==null || !activity.hasWindowFocus() || !ArrowShortcutOverlayService.available(activity) || active!=null){
            promise.reject("PLAN_UNAVAILABLE","Open Arrow Overlay first.",null)
            return
        }
        val request=PlanRequest(promise,signingIn,sceneOwner)
        active=request
        main.postAtTime({if(active===request)cancel(timedOut=true)},request,SystemClock.uptimeMillis()+if(signingIn)180000L else if(sceneOwner?.startsWith("skill:")==true || sceneOwner?.startsWith("scene-once:")==true)18_000L else 65000L)
        thread(name="Arrow plan"){
            val result=runCatching{check(request.current());run(request,activity)}
            main.post{
                if(active!==request)return@post
                main.removeCallbacksAndMessages(request)
                active=null
                if(!request.current() || !stillOwned()){promise.reject("PLAN_STOP","Review no longer active.",null);return@post}
                val value=result.getOrNull()
                if(value==null)promise.reject(P.failureCode(result.exceptionOrNull(),signingIn),"Request could not be verified.",null)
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
            check(request.current())
            redirect="http://127.0.0.1:${server.localPort}/auth/callback"
            val url=P.authorize(host,redirect,previous,state,nonce,verifier)
            main.post {
                if(active!==request || !request.current())return@post
                runCatching {
                    check(activity.hasWindowFocus() && !activity.isDestroyed)
                    activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                }.onFailure {cancel()}
            }
            request.await(server,state,previous)
        }
        request.socket=null
        check(request.current())
        val tokens=request.json(P.token,P.form("grant_type" to "authorization_code","code" to code.value,
            "client_id" to code.client,"code_verifier" to verifier,"redirect_uri" to redirect,"resource" to P.resource))
        val subject=P.identity(tokens.getString("id_token"),request.json(P.issuer+"/.well-known/jwks.json"),code.client,nonce)
        if(previous!=null)require(store.getString("subject",null)==subject)
        val grant=P.Session(code.client,tokens)
        grant.requireModelScope() // A visible catalogue or signed-in consumer is not execution permission.
        check(request.current() && store.edit().putString("client",code.client).putString("subject",subject).commit())
        val list=P.catalog(request.json(P.resource+"/models",session=grant))
        main.post{if(active===request && request.current()){session=grant;models=list}}
        return list
    }
    private fun submit(model:String,promise:Promise,buildBody:()->String){
        val grant=session
        if(grant==null || model !in models)promise.reject("PLAN_LOGIN","Sign in again.",null)
        else if(!grant.canInvoke)promise.reject("PLAN_DENIED","Account cannot invoke models.",null)
        else launch(promise){request,_->
            val body=buildBody()
            val current=if(grant.expires>System.currentTimeMillis()/1000+30)grant else {
                require(grant.refresh.isNotEmpty())
                val response=request.json(P.token,P.form("grant_type" to "refresh_token","client_id" to grant.client,
                    "refresh_token" to grant.refresh,"resource" to P.resource))
                P.Session(grant.client,response,grant.refresh).also{fresh->
                    main.post{if(active===request && request.current())session=fresh}
                }
            }
            check(request.current())
            current.requireModelScope() // Refresh can narrow the granted scope. Never send the prompt in that case.
            request.request(P.resource+"/responses",body,current,P::answer)
        }
    }

    private fun grantScene(model:String,prompt:String?):String{
        val account=checkNotNull(session)
        check(active==null)
        return sceneGrants.grant((if(prompt==null)"scene:" else "scene-once:")+UUID.randomUUID().toString(),account,model,SystemClock.elapsedRealtime(),
            System.currentTimeMillis()/1000,account.expires,account.canInvoke,
            appContext.currentActivity?.hasWindowFocus()==true,models,ArrowIslandSessions.stopEpoch(),prompt)
    }
    private fun currentSceneGrant(handle:String):UniversalSceneGrant.Permit<P.Session>?{
        val a=session?:return null
        return sceneGrants.resolve(handle,a,SystemClock.elapsedRealtime(),System.currentTimeMillis()/1000,
            a.expires,appContext.currentActivity?.hasWindowFocus()==true,ArrowIslandSessions.stopEpoch())
    }
    override fun definition()=ModuleDefinition{
        Name("ArrowChatGptPlan")
        OnCreate {ArrowIslandSessions.addStopListener(stopProviderWork)}
        AsyncFunction("reviewSkillMatch"){model:String,prompt:String->
            val a=session?:return@AsyncFunction null
            val id="skill:"+UUID.randomUUID().toString()
            val live=active==null && appContext.currentActivity?.hasWindowFocus()==true &&
                a.canInvoke && model in models && a.expires>System.currentTimeMillis()/1000+30
            skillGrants.review(id,model,a,prompt,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),live)?.also {
                main.postDelayed({skillGrants.revoke(id)},30_000L)
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("sendSkillMatch"){id:String,promise:Promise->
            val a=session
            val live=active==null && appContext.currentActivity?.hasWindowFocus()==true &&
                a!=null && a.canInvoke && a.expires>System.currentTimeMillis()/1000+30
            val p=skillGrants.consume(id,a,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),live)
            if(p==null || p.model !in models){promise.reject("PLAN_LOGIN","Skill review expired.",null)}
            else launch(promise,sceneOwner=id,stillOwned={session===p.account && p.stop==ArrowIslandSessions.stopEpoch() &&
                p.model in models && p.account.expires>System.currentTimeMillis()/1000 &&
                appContext.currentActivity?.hasWindowFocus()==true}){request,_->
                check(request.current()&&p.stop==ArrowIslandSessions.stopEpoch())
                request.request(P.resource+"/responses",P.question(p.model,p.prompt),p.account,P::answer)
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("cancelSkillMatch"){id:String->
            if(id.startsWith("skill:")){
                skillGrants.revoke(id)
                if(active?.sceneOwner==id)cancel()
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("apiNavigationStatus"){apiLabel()}.runOnQueue(Queues.MAIN)
        AsyncFunction("configureApiNavigation"){promise:Promise->
            val activity=appContext.currentActivity
            if(activity==null || apiDialog!=null || active!=null || !activity.hasWindowFocus()){
                promise.reject("API_BUSY","Return to Arrow Settings.",null)
                return@AsyncFunction
            }
            try {
                apiDialog=ApiSetup.show(activity){
                    apiDialog=null
                    promise.resolve(apiLabel())
                }
            }catch(_:Exception){
                promise.reject("API_SETUP","Could not open API settings.",null)
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("available"){
            appContext.currentActivity?.let{ArrowShortcutOverlayService.available(it)}==true
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("login"){change:Boolean,promise:Promise->
            PhonePlanning.revoke(session)
            skillGrants.invalidate()
            sceneGrants.invalidate()
            launch(promise,true){request,activity->login(request,activity,change)}
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("navigation"){model:String ->
            if(model.isEmpty()) {
                PhonePlanning.revoke(session)
                false
            } else {
                val grant=checkNotNull(session)
                check(grant.canInvoke && appContext.currentActivity?.hasWindowFocus()==true && model in models &&
                    active==null && grant.expires>System.currentTimeMillis()/1000+30)
                PhonePlanning.register(grant,model)
                true
            }
        }.runOnQueue(Queues.MAIN)
        // These are only used by the foreground Universal 3D interface. It
        // first explains the data sent and obtains the user's opt-in.
        AsyncFunction("loginScene"){handle:String,promise:Promise->
            if(!handle.matches(Regex("scene-login:[a-z0-9-]{1,48}"))){
                promise.reject("PLAN_LOGIN","Invalid sign-in request.",null)
            }else{
                sceneGrants.invalidate()
                PhonePlanning.revoke(session)
                launch(promise,true,sceneOwner=handle){request,activity->login(request,activity,false)}
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("sceneModels"){
            if(appContext.currentActivity?.hasWindowFocus()==true &&
                session?.canInvoke==true && (session?.expires?:0)>System.currentTimeMillis()/1000+90) models else emptyList<String>()
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("sceneConsent"){model:String->grantScene(model,null)}.runOnQueue(Queues.MAIN)
        AsyncFunction("sceneConsentOnce"){model:String,prompt:String->grantScene(model,prompt)}.runOnQueue(Queues.MAIN)
        AsyncFunction("sceneConsentValid"){handle:String->
            currentSceneGrant(handle)!=null
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("askScene"){handle:String,prompt:String,promise:Promise->
            val grant=currentSceneGrant(handle)
            if(grant==null || !sceneGrants.begin(grant,prompt)){
                promise.reject("PLAN_LOGIN","Enable 3D generation for the current model again.",null)
            }else launch(promise,sceneOwner=handle,stillOwned={currentSceneGrant(handle)===grant}){request,_->
                check(request.current() && grant.stop==ArrowIslandSessions.stopEpoch())
                request.request(P.resource+"/responses",P.question(grant.model,prompt),grant.account,P::answer)
            }
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("stopScene"){handle:String->
            if(active?.sceneOwner==handle)cancel()
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("revokeScene"){handle:String->
            sceneGrants.revoke(handle)
            if(active?.sceneOwner==handle)cancel()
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
        OnActivityEntersBackground {main.post{apiDialog?.dismiss();skillGrants.invalidate();sceneGrants.invalidate();if(active?.signingIn==false)cancel()}}
        OnActivityDestroys {main.post{apiDialog?.dismiss();PhonePlanning.disableApi();cancel();session=null;models=emptyList()}}
        OnDestroy {ArrowIslandSessions.removeStopListener(stopProviderWork);main.post{apiDialog?.dismiss();PhonePlanning.disableApi();cancel();session=null;models=emptyList()}}
    }
}
