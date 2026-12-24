package dev.arrow.apk

import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** One constrained model call at a time. The credential only travels in a header
 * to Google's fixed host. Never propagate response bodies or HTTP exceptions to UI. */
internal object BuddyGemini {
    fun validModel(id: String) = Regex("gemini-[a-z0-9.-]{2,60}").matches(id) && ".." !in id
    fun request(prompt: String): String {
        require(prompt.length in 1..8192)
        return JSONObject().put("contents", JSONArray().put(JSONObject().put("parts",
            JSONArray().put(JSONObject().put("text",prompt)))))
            .put("generationConfig",JSONObject().put("temperature",0)
                .put("responseMimeType","application/json")
                .put("responseSchema",JSONObject().put("type","OBJECT")
                    .put("properties",JSONObject().put("choice",JSONObject().put("type","INTEGER")))
                    .put("required",JSONArray().put("choice")))).toString()
    }
    fun response(raw: String): String {
        val items=JSONObject(raw).getJSONArray("candidates")
        require(items.length()==1)
        val candidate=items.getJSONObject(0)
        require(candidate.getString("finishReason")=="STOP")
        val parts=candidate.getJSONObject("content").getJSONArray("parts")
        require(parts.length()==1)
        val text=parts.getJSONObject(0).getString("text")
        require(AgentBrain.parse(text,32)!=null)
        return text
    }

    class Call(private val model:String, private val credential:()->String?) : AgentBrain.Model {
        @Volatile private var stopped=false
        @Volatile private var connection:HttpsURLConnection?=null
        override fun active() = !stopped && credential()!=null
        override fun cancel(){
            stopped=true
            connection?.let { kotlin.concurrent.thread { runCatching { it.disconnect() } } }
        }
        override fun choose(prompt:String):String {
            check(validModel(model) && active())
            val http=URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .openConnection() as HttpsURLConnection
            connection=http
            try {
                http.instanceFollowRedirects=false
                http.useCaches=false
                http.connectTimeout=5000
                http.readTimeout=12000
                http.requestMethod="POST"
                http.setRequestProperty("Content-Type","application/json")
                http.setRequestProperty("x-goog-api-key",checkNotNull(credential()))
                http.doOutput=true
                val bytes=request(prompt).toByteArray()
                http.setFixedLengthStreamingMode(bytes.size)
                check(active())
                http.outputStream.use { check(active()); it.write(bytes) }
                check(http.responseCode==200 && active())
                val data=http.inputStream.use { stream ->
                    val buf=ByteArray(32768)
                    var n=0
                    while(n<buf.size){
                        val len=stream.read(buf,n,buf.size-n)
                        if(len<0)break
                        n+=len
                    }
                    check(n<buf.size && active())
                    String(buf,0,n,Charsets.UTF_8)
                }
                return response(data)
            } finally { connection=null; http.disconnect() }
        }
    }
}
