package dev.arrow.apk

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

/** Phone inference only. Neither OAuth tokens nor a destination supplied by a model
 * can enter this adapter. A key belongs to one immutable endpoint for its lifetime. */
internal class AgentApi(val vendor:String,val model:String,private val secret:String,origin:String="",recoveryModel:String="",val requestLimit:Int=24) {
    companion object {
        val endpoints=mapOf(
            "OpenAI" to "https://api.openai.com/v1/chat/completions",
            "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            "Anthropic" to "https://api.anthropic.com/v1/messages",
            "Groq" to "https://api.groq.com/openai/v1/chat/completions",
            "OpenRouter" to "https://openrouter.ai/api/v1/chat/completions",
            "Sarvam" to "https://api.sarvam.ai/v2/chat/completions",
            "DeepSeek" to "https://api.deepseek.com/chat/completions"
        )
        const val SPEECH="https://api.sarvam.ai/speech-to-text"
        const val VOICE="https://api.sarvam.ai/text-to-speech"
        const val CUSTOM="Custom HTTPS"
        private fun custom(origin:String):String {
            require(origin.length in 12..140 && origin.matches(Regex("https://[a-z0-9.-]+")))
            val host=URI(origin).host ?: error("Invalid host")
            require(host.contains('.') && !host.endsWith('.') && host.last().isLetter() &&
                !host.endsWith(".local") && !host.endsWith(".localhost") && !host.contains("xn--"))
            return "$origin/v1/chat/completions"
        }
    }
    val endpoint=if(vendor==CUSTOM)custom(origin) else endpoints.getValue(vendor)
    val recipient=if(vendor==CUSTOM)URI(endpoint).host else vendor
    init {
        require(vendor==CUSTOM || origin.isEmpty())
        require(requestLimit in 1..60)
        require(secret.length in 8..512 && secret.all{it.code in 33..126})
        require(model.matches(Regex("[A-Za-z0-9][A-Za-z0-9_./:-]{0,109}")) &&
            !model.contains("..") && !model.contains("//") && !model.contains(secret) &&
            !model.startsWith("sk-") && !model.startsWith("AIza"))
    }
    val recovery:AgentApi? = recoveryModel.takeIf { it.isNotEmpty() }?.let {
        require(it != model)
        AgentApi(vendor,it,secret,origin,requestLimit=requestLimit)
    }
    /** In-memory, per explicit activation; primary and optional recovery share one ceiling.
     * Count attempts before network even on errors. Token figures are reported by the
     * provider, not a billing estimate; invalid/missing counters remain unknown. */
    class Usage(private val limit:Int) {
        init { require(limit in 1..60) }
        private var attempts=0
        private var finished=0
        private var measured=0
        private var input=0L
        private var output=0L
        data class Snapshot(val limit:Int,val attempts:Int,val finished:Int,val measured:Int,val inputTokens:Long,val outputTokens:Long) {
            val remaining get()=limit-attempts
            fun summary()="$attempts/$limit request attempts · $measured/$finished successful responses reported token usage"+
                if(measured>0)" · $inputTokens input, $outputTokens output tokens" else ""
        }
        @Synchronized fun claim(){
            if(attempts>=limit)throw AgentBrain.ProviderException(AgentBrain.ProviderIssue.BUDGET)
            attempts++
        }
        @Synchronized fun record(counts:Pair<Long,Long>?){
            if(finished>=attempts)return
            finished++
            if(counts!=null){measured++;input+=counts.first;output+=counts.second}
        }
        @Synchronized fun snapshot()=Snapshot(limit,attempts,finished,measured,input,output)
    }
    fun usage()=Usage(requestLimit)
    private fun tokenUsage(response:JSONObject):Pair<Long,Long>? {
        val usage=response.optJSONObject("usage") ?: return null
        fun count(name:String):Long? {
            val raw=usage.opt(name)
            if(raw !is Number)return null
            val n=raw.toLong()
            return n.takeIf{it in 0L..100_000_000L && raw.toDouble()==n.toDouble()}
        }
        val input=count(if(vendor=="Anthropic")"input_tokens" else "prompt_tokens") ?: return null
        val output=count(if(vendor=="Anthropic")"output_tokens" else "completion_tokens") ?: return null
        if(vendor!="Anthropic" && usage.has("total_tokens") && count("total_tokens")!=input+output)return null
        return input to output
    }
    fun authorize(http:HttpsURLConnection) {
        require(http.url.toExternalForm()==endpoint && !http.instanceFollowRedirects)
        if(vendor=="Sarvam")http.setRequestProperty("api-subscription-key",secret)
        else if(vendor=="Anthropic"){
            http.setRequestProperty("x-api-key",secret)
            http.setRequestProperty("anthropic-version","2023-06-01")
        } else http.setRequestProperty("Authorization","Bearer $secret")
    }
    fun authorizeGuide(http:HttpsURLConnection){
        require(vendor=="Sarvam" && http.url.toExternalForm() in setOf(VOICE,SPEECH) && !http.instanceFollowRedirects)
        http.setRequestProperty("api-subscription-key",secret)
    }
    // Share the exact account planner's policies for single, ordered and search responses.
    fun body(planning:String):String {
        val spec=JSONObject(planning)
        require(spec.getString("model")==model)
        val messages=JSONArray()
        val request=JSONObject().put("model",model).put("messages",messages)
        if(vendor=="Sarvam")request.put("reasoning_effort",JSONObject.NULL)
        val instructions=spec.getString("instructions")
        if(vendor=="Anthropic")request.put("system",instructions)
        else messages.put(JSONObject().put("role","system").put("content",instructions))
        messages.put(spec.getJSONArray("input").getJSONObject(0))
        return request.put(if(vendor=="OpenAI")"max_completion_tokens" else "max_tokens",512).toString()
    }
    fun answer(stream:InputStream):String = answer(stream,null)
    fun answer(stream:InputStream,usage:Usage?):String {
        val bytes=ByteArrayOutputStream()
        val chunk=ByteArray(4096)
        while(true){
            val count=stream.read(chunk)
            if(count<0)break
            require(bytes.size()+count<=65536)
            bytes.write(chunk,0,count)
        }
        val raw=bytes.toByteArray().decodeToString(throwOnInvalidSequence=true)
        val response=ChatGptProtocol.strictObject(raw)
        require(!response.has("error"))
        val text=if(vendor=="Anthropic"){
            require(response.get("role")=="assistant" && response.get("stop_reason")=="end_turn")
            val parts=response.getJSONArray("content")
            val part=parts.getJSONObject(0)
            require(parts.length()==1 && part.get("type")=="text")
            part.get("text")
        }else{
            val choices=response.getJSONArray("choices")
            val choice=choices.getJSONObject(0)
            require(choices.length()==1 && choice.get("finish_reason")=="stop")
            val message=choice.getJSONObject("message")
            require(message.get("role")=="assistant" && message.isNull("tool_calls") &&
                message.isNull("function_call") && message.isNull("refusal"))
            message.get("content")
        }
        require(text is String && text.length in 1..2048)
        ChatGptProtocol.strictObject(text)
        usage?.record(tokenUsage(response))
        return text
    }
}
