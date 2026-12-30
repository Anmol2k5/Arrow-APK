package dev.arrow.apk

import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import dev.arrow.apk.ChatGptProtocol as P
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

internal open class PlanningHttp {
    @Volatile var closed=false
    @Volatile var connection:HttpsURLConnection?=null
    protected open fun requestCurrent() = !closed

    open fun cancel(){
        closed=true
        connection?.let { thread { runCatching { it.disconnect() } } }
    }

    fun <T> request(endpoint:String,body:String?=null,session:P.Session?=null,read:(InputStream)->T):T {
        check(requestCurrent())
        return send(endpoint,body,session,null,read=read)
    }

    fun infer(api:AgentApi,planning:String,usage:AgentApi.Usage):String {
        val body=api.body(planning)
        check(requestCurrent())
        usage.claim()
        return send(api.endpoint,body,null,api){api.answer(it,usage)}
    }

    fun transcribe(api:AgentApi,wav:ByteArray,beforeWrite:()->Unit):String{
        require(api.vendor=="Sarvam" && wav.size in 3244..224044 &&
            String(wav,0,4,Charsets.US_ASCII)=="RIFF" && String(wav,8,4,Charsets.US_ASCII)=="WAVE")
        check(requestCurrent())
        val http=URL(AgentApi.SPEECH).openConnection() as HttpsURLConnection
        connection=http
        try{
            val boundary="arrow-"+java.util.UUID.randomUUID()
            fun part(name:String,value:String)="--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
            val head=(part("model","saaras:v4")+part("mode","codemix")+
                "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"turn.wav\"\r\nContent-Type: audio/wav\r\n\r\n").toByteArray()
            val end="\r\n--$boundary--\r\n".toByteArray()
            http.instanceFollowRedirects=false
            http.useCaches=false
            http.connectTimeout=5000
            http.readTimeout=10000
            http.doOutput=true
            http.setRequestProperty("Content-Type","multipart/form-data; boundary=$boundary")
            api.authorizeGuide(http)
            http.setFixedLengthStreamingMode(head.size+wav.size+end.size)
            check(requestCurrent())
            beforeWrite()
            http.outputStream.use{check(requestCurrent());it.write(head);it.write(wav);it.write(end)}
            check(requestCurrent() && http.responseCode==200)
            val bytes=java.io.ByteArrayOutputStream()
            http.inputStream.use{stream->
                val buffer=ByteArray(2048)
                while(true){
                    val n=stream.read(buffer)
                    if(n<0)break
                    require(bytes.size()+n<=32768)
                    bytes.write(buffer,0,n)
                }
            }
            check(requestCurrent())
            val result=P.strictObject(bytes.toString("UTF-8"))
            require(!result.has("error"))
            return (result.get("transcript") as String).trim().also{require(it.length in 1..140)}
        }finally{http.disconnect();connection=null}
    }

    fun guideAudio(api:AgentApi,cue:AgentRuntime.Cue,beforeWrite:()->Unit):ByteArray {
        require(api.vendor=="Sarvam")
        val body=org.json.JSONObject().put("model","bulbul:v4-flash").put("speaker","shubh_enhi_ads")
            .put("language_code",if(cue.language=="hi")"hi-IN" else "en-IN")
            .put("text",cue.words).put("output_audio_codec","wav").toString()
        return send(AgentApi.VOICE,body,null,api,beforeWrite){stream->
            val bytes=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(4096)
            while(true){
                val n=stream.read(buffer)
                if(n<0)break
                require(bytes.size()+n<=512000)
                bytes.write(buffer,0,n)
            }
            val audios=P.strictObject(bytes.toString("UTF-8")).getJSONArray("audios")
            require(audios.length()==1)
            java.util.Base64.getDecoder().decode(audios.getString(0)).also{
                require(it.size in 44..384000 && String(it,0,4,Charsets.US_ASCII)=="RIFF" &&
                    String(it,8,4,Charsets.US_ASCII)=="WAVE")
            }
        }
    }

    private fun <T> send(endpoint:String,body:String?,session:P.Session?,api:AgentApi?,beforeWrite:(()->Unit)?=null,read:(InputStream)->T):T{
        require(api==null || session==null)
        check(requestCurrent())
        // Metadata/catalog access does not grant inference. Recheck before even
        // opening the HTTPS connection (also protects non-Buddy native callers).
        if(endpoint==P.resource+"/responses")PhonePlanning.invocationIssue(session)?.let{throw P.HttpFailure(it)}
        val http=URL(endpoint).openConnection() as HttpsURLConnection
        connection=http
        try{
            val chat=endpoint==P.resource+"/responses"
            http.instanceFollowRedirects=false
            http.useCaches=false
            http.connectTimeout=10000
            http.readTimeout=if(chat)45000 else 14000
            http.setRequestProperty("Accept",if(chat)"text/event-stream" else "application/json")
            if(endpoint==AgentApi.VOICE)checkNotNull(api).authorizeGuide(http) else api?.authorize(http)
            if(session!=null){
                require(endpoint==P.resource+"/models" || chat)
                http.setRequestProperty("Authorization","Bearer "+session.access)
            }
            check(requestCurrent())
            if(body!=null){
                val bytes=body.toByteArray()
                http.doOutput=true
                http.setFixedLengthStreamingMode(bytes.size)
                http.setRequestProperty("Content-Type",if(chat || api!=null)"application/json" else "application/x-www-form-urlencoded")
                beforeWrite?.invoke()
                http.outputStream.use { check(requestCurrent());it.write(bytes) }
            }
            check(requestCurrent())
            val status=http.responseCode
            check(requestCurrent())
            if(status!=200)throw P.HttpFailure(status)
            return http.inputStream.use(read).also{check(requestCurrent())}
        }finally{http.disconnect();connection=null}
    }
}

/**
 * An explicitly selected provider can offer a navigation preview. No network request occurs until
 * the user approves the exact prompt. Never expose the grant to JS or the accessibility service.
 */
internal object PhonePlanning {
    /** No credentials or routing data. A fresh registration gets a fresh identity even if the
     * account and display model happen to have the same name. Never serialize to JS or disk. */
    class NavigationSelection internal constructor(val model:String,val recipient:String="OpenAI",val recovery:String?=null) {
        val reviewModels get()=model + (recovery?.let { " + one recovery step on $it, possibly higher cost" } ?: "")
    }
    // Reserve the whole reviewed phrase batch, but charge only attempts that reach
    // transport. Concurrent STT cannot consume a reserved slot. Failed HTTP attempts
    // count; unstarted requests release their reservation on error, Stop or teardown.
    internal class SpeechQuota{
        data class Snapshot(val attempts:Int,val reserved:Int,val limit:Int=18){
            val available get()=limit-attempts-reserved
            fun summary()="Speech: $attempts/$limit attempts · $available available"
        }
        private var attempts=0
        private var reserved=0
        interface Ticket:AutoCloseable{fun charge()}
        @Synchronized fun reserve(n:Int):Ticket{
            require(n in 1..18)
            check(n<=snapshot().available){"Speech request limit reached"}
            reserved+=n
            return object:Ticket{
                private var left=n
                override fun charge()=synchronized(this@SpeechQuota){
                    check(left>0)
                    left--;reserved--;attempts++
                    Unit
                }
                override fun close()=synchronized(this@SpeechQuota){reserved-=left;left=0}
            }
        }
        @Synchronized fun snapshot()=Snapshot(attempts,reserved)
    }
    private class Access(grant:P.Session?,val model:String,api:AgentApi?=null) {
        val selection=NavigationSelection(model,api?.recipient ?: "OpenAI",api?.recovery?.model)
        val usage=api?.usage()
        val speech=if(api?.vendor=="Sarvam")SpeechQuota() else null
        @Volatile var api:AgentApi?=api
        @Volatile var grant: P.Session? = grant
        val pending = mutableSetOf<PlanningHttp>()
        var cues=emptyMap<AgentRuntime.Cue,ByteArray>()
        fun valid() = api!=null || invocationIssue(grant)==null
    }
    internal fun invocationIssue(grant:P.Session?,nowSeconds:Long=System.currentTimeMillis()/1000):Int?=when{
        grant==null || grant.expires-nowSeconds<=30L -> 401
        !grant.canInvoke -> 403
        else->null
    }
    private var access: Access? = null

    @Synchronized fun register(grant: P.Session, model: String) {
        check(access?.api==null) { "Disable API navigation before switching accounts" }
        revoke(access?.grant)
        access = if(invocationIssue(grant)==null) Access(grant,model) else null
    }

    @Synchronized fun activate(api:AgentApi):NavigationSelection {
        check(access?.grant==null) { "Disable account navigation before switching providers" }
        disableApi()
        return Access(null,api.model,api).also{access=it}.selection
    }
    @Synchronized fun apiSelection()=access?.takeIf{it.api!=null}?.selection
    @Synchronized fun guideCue(selection:NavigationSelection?,cue:AgentRuntime.Cue):ByteArray? =
        access?.takeIf{it.selection===selection}?.cues?.get(cue)
    @Synchronized fun forgetCues(){access?.cues=emptyMap()}
    fun explainDocument(selected:NavigationSelection,call:PlanningHttp,text:String,language:String,focus:String):AgentDocument.Report {
        val body=AgentDocument.body(selected.model,text,language,focus)
        val account=synchronized(this){checkNotNull(access?.takeIf{it.selection===selected})}
        synchronized(account){check(account.valid() && !call.closed && account.pending.add(call))}
        try {
            val raw=account.api?.let{call.infer(it,body,checkNotNull(account.usage))}
                ?: call.request(P.resource+"/responses",body,checkNotNull(account.grant),P::answer)
            check(!call.closed && selection()===selected)
            return AgentDocument.answer(raw,text)
        }finally{synchronized(account){account.pending.remove(call)}}
    }
    fun transcribeTurn(selection:NavigationSelection,call:PlanningHttp,wav:ByteArray):String {
        val account=synchronized(this){checkNotNull(access?.takeIf{it.selection===selection})}
        val api=synchronized(account){
            val api=checkNotNull(account.api)
            check(api.vendor=="Sarvam" && account.pending.add(call))
            api
        }
        val epoch=ArrowIslandSessions.stopEpoch()
        try {
            return checkNotNull(account.speech).reserve(1).use{ticket->
                call.transcribe(api,wav){
                    check(!call.closed && account.api===api && ArrowIslandSessions.stopEpoch()==epoch)
                    ticket.charge()
                }.also{check(!call.closed && account.api===api && ArrowIslandSessions.stopEpoch()==epoch)}
            }
        }finally{synchronized(account){account.pending.remove(call)}}
    }
    fun prepareCues(selection:NavigationSelection,call:PlanningHttp,epoch:Long){
        val account=synchronized(this){checkNotNull(access?.takeIf{it.selection===selection})}
        val api=synchronized(account){
            val api=checkNotNull(account.api)
            check(api.vendor=="Sarvam" && account.pending.add(call))
            api
        }
        try {
            val cues=AgentRuntime.Cue.values()
            val clips=checkNotNull(account.speech).reserve(cues.size).use{ticket->
                cues.associateWith {
                    check(!call.closed && ArrowIslandSessions.stopEpoch()==epoch && account.api===api)
                    call.guideAudio(api,it){
                        check(!call.closed && account.api===api && ArrowIslandSessions.stopEpoch()==epoch)
                        ticket.charge()
                    }
                }
            }
            synchronized(this){
                check(!call.closed && ArrowIslandSessions.stopEpoch()==epoch && access===account)
                account.cues=clips
            }
        }finally{synchronized(account){account.pending.remove(call)}}
    }
    @Synchronized fun speechUsage(selection:NavigationSelection)=access?.takeIf{it.selection===selection}?.speech?.snapshot()
    @Synchronized fun apiUsage(selection:NavigationSelection)=access?.takeIf{it.api!=null && it.selection===selection}?.usage?.snapshot()
    @Synchronized fun disableApi(){
        val current=access ?: return
        if(current.api!=null)invalidate(current)
    }

    @Synchronized fun revoke(grant: P.Session?) {
        val current = access ?: return
        if (grant==null || grant !== current.grant) return
        invalidate(current)
    }
    private fun invalidate(current:Access){
        access = null
        synchronized(current) {
            current.api=null
            current.grant = null
            current.pending.forEach { it.cancel() }
            current.pending.clear()
        }
    }

    /** Claims a request before attempting transport, including a failed connection; never automatically refunds or retries. */
    internal class ChoiceBudget(private val limit:Int=3) {
        init {require(limit in 1..3)}
        private var used=0
        @Synchronized fun claim(){if(used>=limit)throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.BUDGET);used++}
    }

    internal fun issue(error:Exception):AgentBrain.ProviderIssue=when(P.failureCode(error,false)){
        "PLAN_LOGIN" -> AgentBrain.ProviderIssue.SIGN_IN
        "PLAN_DENIED" -> AgentBrain.ProviderIssue.DENIED
        "PLAN_LIMIT" -> AgentBrain.ProviderIssue.RATE_LIMIT
        "PLAN_SERVICE" -> AgentBrain.ProviderIssue.TEMPORARY
        "PLAN_TIMEOUT" -> AgentBrain.ProviderIssue.TIMEOUT
        "PLAN_NETWORK" -> AgentBrain.ProviderIssue.NETWORK
        else -> AgentBrain.ProviderIssue.INVALID_REPLY
    }
    private class ChoiceModel(private val account: Access,private val milestones:Boolean=false,
        private val draft:VoiceSearchDraft?=null) : AgentBrain.AdaptiveModel {
        private val budget=ChoiceBudget(if(draft==null)3 else 1)
        private val epoch=ArrowIslandSessions.stopEpoch()
        private val call:PlanningHttp=object:PlanningHttp(){
            override fun requestCurrent()=!closed && epoch==ArrowIslandSessions.stopEpoch() && account.valid()
        }
        override fun active() = !call.closed && account.valid() && epoch==ArrowIslandSessions.stopEpoch()
        override fun cancel() = call.cancel()
        override fun choose(prompt: String) = chooseStep(prompt,false)
        override fun chooseStep(prompt:String,recover:Boolean):String {
            synchronized(account) {
                check(account.valid() && !call.closed && account.pending.add(call))
            }
            try {
                budget.claim()
                val primary=account.api
                val api=if(recover && draft==null && !milestones)primary?.recovery ?: primary else primary
                val body = if(draft!=null){
                    check(prompt==draft.words && draft.claimSend())
                    P.searchDraft(account.model,prompt)
                }else P.planning(api?.model ?: account.model, prompt, milestones)
                val answer = try {
                    if(api!=null)call.infer(api,body,checkNotNull(account.usage))
                    else call.request(P.resource+"/responses", body, checkNotNull(account.grant), P::answer)
                } catch (e:AgentBrain.ProviderException) {
                    throw e
                } catch (e:Exception) {
                    // Never surface or retain remote error bodies, payloads or credentials.
                    throw AgentBrain.ProviderException(issue(e))
                }
                check(account.valid() && !call.closed)
                return answer
            } finally {
                synchronized(account) { account.pending.remove(call) }
            }
        }
    }

    @Synchronized fun selection() = access?.takeIf { it.valid() }?.selection
    @Synchronized fun selectedModel() = selection()?.model

    /** Separate explicit setup probe. Fixed synthetic data, no device or voice context. */
    @Synchronized fun apiProbe(selection:NavigationSelection): AgentBrain.Model? {
        val owner=access?.takeIf{it.api!=null && it.selection===selection} ?: return null
        return ChoiceModel(owner)
    }

    // Caller must obtain separate consent for sharing goals and redacted options.
    @Synchronized fun brain(device: AgentBrain.Device, approvedSelection: NavigationSelection): AgentBrain? {
        val current = access?.takeIf { it.valid() && it.selection === approvedSelection } ?: return null
        val model=ChoiceModel(current,device is BuddyVoiceChoice && device.acceptsMilestones)
        // For voice nomination, the reviewed live cohort owns a one-send lease. Other
        // selected-app planner sessions retain their own native action/provider bounds.
        return AgentBrain(device,(device as? BuddyVoiceChoice)?.scopedModel(model) ?: model)
    }

    @Synchronized fun searchDraftModel(ticket:VoiceSearchDraft,approvedSelection:NavigationSelection):AgentBrain.Model? {
        val account=access?.takeIf{it.valid()&&it.selection===approvedSelection} ?: return null
        return ChoiceModel(account,draft=ticket)
    }

    @Synchronized fun runtimeModel(selection:NavigationSelection):AgentBrain.AdaptiveModel? =
        access?.takeIf { it.valid() && it.selection===selection }?.let { ChoiceModel(it) }

    @Synchronized fun navigation(): NavigationPlanner? {
        val current = access?.takeIf { it.valid() } ?: return null
        return object : NavigationPlanner {
            private val main = Handler(Looper.getMainLooper())
            private var pending: ChoiceModel? = null
            private val ledger=NavigationRequestLedger()
            private var expiry:Runnable?=null
            override var lastIssue:NavigationProviderIssue?=null
                private set
            override val remaining get() = if (current.valid()) ledger.remaining else 0
            override val endpoint = current.api?.endpoint ?: P.resource
            override val provider = current.selection.recipient + " · " + current.model
            override val previewEveryRequest = true

            override fun cancel() {
                ledger.cancel();expiry?.let{main.removeCallbacks(it)};expiry=null
                pending?.cancel()
                pending = null
            }

            override fun ask(route: AgentRoute, done: (AgentPlanner.Proposal?) -> Unit) {
                if (!current.valid()) {lastIssue=NavigationProviderIssue.CONFIG;done(null);return}
                if(pending!=null){done(null);return}
                val lease=ledger.begin(route.prompt,SystemClock.elapsedRealtime())
                if(lease==null){lastIssue=NavigationProviderIssue.BUDGET;done(null);return}
                lastIssue=null
                val request = ChoiceModel(current)
                pending = request
                val deadline=Runnable{if(pending===request){cancel();lastIssue=NavigationProviderIssue.TIMEOUT;done(null)}}
                expiry=deadline;main.postDelayed(deadline,10000L)
                thread(name="Arrow navigation", isDaemon=true) {
                    val choice = runCatching { route.providerChoice(request.choose(route.prompt)) }
                    main.post {
                        if (pending === request) {
                            pending = null;main.removeCallbacks(deadline);expiry=null
                            val inTime=ledger.finish(lease,SystemClock.elapsedRealtime())
                            lastIssue=when{
                                !inTime->NavigationProviderIssue.TIMEOUT
                                !current.valid()->NavigationProviderIssue.CONFIG
                                choice.isFailure->when((choice.exceptionOrNull() as? AgentBrain.ProviderException)?.issue){
                                    AgentBrain.ProviderIssue.RATE_LIMIT->NavigationProviderIssue.LIMITED
                                    AgentBrain.ProviderIssue.TIMEOUT->NavigationProviderIssue.TIMEOUT
                                    AgentBrain.ProviderIssue.NETWORK->NavigationProviderIssue.NETWORK
                                    AgentBrain.ProviderIssue.SIGN_IN->NavigationProviderIssue.CONFIG
                                    AgentBrain.ProviderIssue.DENIED->NavigationProviderIssue.DENIED
                                    AgentBrain.ProviderIssue.TEMPORARY->NavigationProviderIssue.TEMPORARY
                                    AgentBrain.ProviderIssue.BUDGET->NavigationProviderIssue.BUDGET
                                    else->NavigationProviderIssue.INVALID
                                }
                                else->null
                            }
                            done(choice.getOrNull().takeIf {lastIssue==null})
                        }
                    }
                }
            }
        }
    }
}
