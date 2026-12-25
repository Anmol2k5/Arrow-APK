package dev.arrow.apk

import android.os.Handler
import android.os.Looper
import dev.arrow.apk.ChatGptProtocol as P
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

internal open class PlanningHttp {
    @Volatile var closed=false
    @Volatile var connection:HttpsURLConnection?=null

    open fun cancel(){
        closed=true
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
            val status=http.responseCode
            check(!closed)
            if(status!=200)throw P.HttpFailure(status)
            return http.inputStream.use(read)
        }finally{http.disconnect();connection=null}
    }
}

/**
 * A signed-in account can offer a navigation preview. No network request occurs until
 * the user approves the exact prompt. Never expose the grant to JS or the accessibility service.
 */
internal object PhonePlanning {
    /** No credentials or routing data. A fresh registration gets a fresh identity even if the
     * account and display model happen to have the same name. Never serialize to JS or disk. */
    class NavigationSelection internal constructor(val model: String)
    private class Access(grant: P.Session, val model: String) {
        val selection = NavigationSelection(model)
        @Volatile var grant: P.Session? = grant
        val pending = mutableSetOf<PlanningHttp>()
        fun valid() = (grant?.expires ?: 0L) > System.currentTimeMillis()/1000 + 30
    }
    private var access: Access? = null

    @Synchronized fun register(grant: P.Session, model: String) {
        revoke(access?.grant)
        access = Access(grant, model)
    }

    @Synchronized fun revoke(grant: P.Session?) {
        val current = access ?: return
        if (grant !== current.grant) return
        access = null
        synchronized(current) {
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
    private class ChoiceModel(private val account: Access) : AgentBrain.Model {
        private val budget=ChoiceBudget()
        private val call = PlanningHttp()
        override fun active() = !call.closed && account.valid()
        override fun cancel() = call.cancel()
        override fun choose(prompt: String): String {
            synchronized(account) {
                check(account.valid() && !call.closed && account.pending.add(call))
            }
            try {
                budget.claim()
                val body = P.planning(account.model, prompt)
                val answer = try {
                    call.request(P.resource+"/responses", body, checkNotNull(account.grant), P::answer)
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

    // Caller must obtain separate consent for sharing goals and redacted options.
    @Synchronized fun brain(device: AgentBrain.Device, approvedSelection: NavigationSelection): AgentBrain? {
        val current = access?.takeIf { it.valid() && it.selection === approvedSelection } ?: return null
        return AgentBrain(device, ChoiceModel(current))
    }

    @Synchronized fun navigation(): NavigationPlanner? {
        val current = access?.takeIf { it.valid() } ?: return null
        return object : NavigationPlanner {
            private val main = Handler(Looper.getMainLooper())
            private var pending: ChoiceModel? = null
            private var budget = 6
            override val remaining get() = if (current.valid()) budget else 0
            override val endpoint = P.resource
            override val provider = "ChatGPT · " + current.model
            override val previewEveryRequest = true

            override fun cancel() {
                pending?.cancel()
                pending = null
            }

            override fun ask(route: AgentRoute, done: (AgentPlanner.Proposal?) -> Unit) {
                if (remaining <= 0 || pending != null) { done(null); return }
                budget--
                val request = ChoiceModel(current)
                pending = request
                thread(name="Arrow navigation", isDaemon=true) {
                    val choice = runCatching { route.resolve(request.choose(route.prompt)) }.getOrNull()
                    main.post {
                        if (pending === request) {
                            pending = null
                            done(choice.takeIf { current.valid() })
                        }
                    }
                }
            }
        }
    }
}
