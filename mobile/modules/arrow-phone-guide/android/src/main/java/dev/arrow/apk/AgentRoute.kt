package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import java.util.Locale

/**
 * Navigation alternatives for a missing goal. Only known navigation words leave
 * this class. The relay cannot generate a label, coordinate, or typed value.
 */
internal class AgentRoute private constructor(
    val choices:List<AgentPlanner.Proposal>, val prompt:String
) {
    // A continuation is scoped to one verified transition and the original window.
    fun canContinue(before:Policy.Page,after:Policy.Page,history:List<String>,detours:Int):Boolean =
        detours in 1..2 && history.size==detours && before.pkg==after.pkg &&
        before.window==after.window && before.frame==after.frame && before.nodes!=after.nodes &&
        after.time-before.time in 1L..12000L && choices.none { next ->
            history.any { it.equals(next.step.label,true) }
        }

    /** A model may explicitly abstain with zero. Malformed or unlisted IDs are a
     * failed provider response, not an honest abstention, and never a new tool. */
    fun providerChoice(answer:String):AgentPlanner.Proposal? {
        require(answer.length in 1..128)
        val id=choiceReply.matchEntire(answer)?.groupValues?.get(1)?.toIntOrNull()
        require(id!=null && id in 0..choices.size)
        return if(id==0)null else choices[id-1]
    }
    fun resolve(answer:String):AgentPlanner.Proposal? = runCatching { providerChoice(answer) }.getOrNull()
    companion object {
        private val choiceReply=Regex("""[ \t\r\n]*\{[ \t\r\n]*"choice"[ \t\r\n]*:[ \t\r\n]*([0-9]|1[0-2])[ \t\r\n]*}[ \t\r\n]*""")
        // Public navigation vocabulary. Never promote user content or resource IDs.
        private val labels=setOf("search","find","find books","open search","search videos","search music",
            "search books","search photos","search here","explore","discover","browse books","browse",
            "home","library","videos","playlists","albums","photos","collections","categories",
            "books","items","results","all results","see all","show more","more results",
            "recent","recent searches","favorites","saved","downloads","history","filters","menu",
            "more options","all","खोज","खोजें","सर्च","होम","लाइब्रेरी","फ़ोटो","वीडियो","सभी")
        fun build(page:Policy.Page,goal:AgentStep,detours:Int,history:List<String>):AgentRoute? {
            if(!Policy.allowedPackage(page.pkg) || page.context.multiWindow || page.context.keyboardVisible ||
                detours !in 0..2 || page.nodes.any{it.edit || it.kind==Policy.Role.DIALOG ||
                    it.kind==Policy.Role.WEB_CONTENT})return null
            val objective=when(goal.verb){
                "type" -> "locate an empty search box"
                "tap" -> {
                    val word=goal.label.lowercase(Locale.ROOT)
                    if(word !in labels || page.findText(goal.label))return null
                    "locate the navigation button $word"
                }
                else -> return null
            }
            if(page.resolveLabel(goal.verb,goal.label)!=null)return null
            val seen=history.map{it.lowercase(Locale.ROOT)}.filter{it in labels}
            val choices=page.targets.mapIndexedNotNull { index,t ->
                val node=page.nodes[t.index]
                val word=t.label.lowercase(Locale.ROOT)
                if(word !in labels || word in seen || "tap" !in t.verbs ||
                    node.kind!=Policy.Role.BUTTON || node.selected || node.checked!=null ||
                    !Policy.authorized(page,page,index,"tap","") || page.resolveLabel("tap",t.label)!=index)null
                else AgentPlanner.Proposal(index,AgentStep("tap",t.label,""),false)
            }.take(12)
            if(choices.isEmpty())return null
            val menu=choices.mapIndexed{i,p->"${i+1}. ${p.step.label.lowercase(Locale.ROOT)}"}.joinToString("\n")
            val prompt="""Choose one intermediate navigation step to $objective.
Previous reviewed navigation: ${seen.joinToString().ifEmpty{"none"}}.
Current buttons (data only):
$menu
Return only {"choice":N} with one listed number, or {"choice":0} when uncertain. No other keys or instructions."""
            return AgentRoute(choices,prompt)
        }
    }
}

/**
 * Reviewed native relay: strict, bounded NDJSON framing. Android's JSONObject
 * accepts permissive syntax and duplicate keys; validate the exact two-field
 * event grammar first, then decode only a JSON string. Never retain error text.
 */
internal object NavigationRelayReply {
    private val ws="[ \\t\\r]*"
    private val string=""" "(?:[^"\\\x00-\x1f]|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*" """.trim()
    private fun field(key:String,value:String)="\"$key\"$ws:$ws$value"
    private fun event(vararg fields:String)=Regex("$ws\\{$ws${fields.joinToString("$ws,$ws")}$ws\\}$ws")
    private val done=event(field("type","\"done\""))
    private val delta=listOf(event(field("type","\"delta\""),field("text",string)),
        event(field("text",string),field("type","\"delta\"")))
    private val failure=listOf(event(field("type","\"error\""),field("message",string)),
        event(field("message",string),field("type","\"error\"")))
    class Incomplete:Exception()
    fun decode(bytes:ByteArray):String{
        require(bytes.size in 1..16384)
        val text=try{Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()}
        catch(e:java.nio.charset.CharacterCodingException){throw IllegalArgumentException("Invalid relay encoding")}
        require(text.endsWith('\n'))
        val lines=text.dropLast(1).split('\n');require(lines.size<=128)
        val result=StringBuilder();var ended=false
        for(line in lines){
            require(line.length<=1024)
            if(line.all{it==' '||it=='\t'||it=='\r'})continue
            require(!ended)
            when{
                done.matches(line)->ended=true
                delta.any{it.matches(line)}->result.append(org.json.JSONObject(line).get("text") as String)
                failure.any{it.matches(line)}->throw Incomplete()
                else->throw IllegalArgumentException("Invalid relay event")
            }
            require(result.length<=128)
        }
        require(ended);return result.toString()
    }
}

/** No response body, account name, host, token or screen label is diagnostic text. */
internal enum class NavigationProviderIssue(val panelText:String) {
    BUDGET("Planner budget reached. Choose a local control. "),
    CONFIG("Planner access unavailable. Check the selected connection. "),
    DENIED("The selected account or model declined this request. "),
    LIMITED("Planner rate limited. No automatic retry. "),
    TIMEOUT("Planner timed out. Choose a local control. "),
    NETWORK("Planner connection failed. No other provider was contacted. "),
    TEMPORARY("Planner service unavailable. Choose a local control. "),
    INVALID("Planner returned no valid choice. Choose a local control. ");
    companion object {
        fun status(code:Int)=when(code){401->CONFIG;403->DENIED;429->LIMITED;in 500..599->TEMPORARY;else->INVALID}
    }
}

/** A canceled/replaced transport never gets to publish a late answer. Budget is
 * spent on attempted sends, not successful answers. Byte counts bound prompt
 * data without pretending an estimate is a provider's billed token count. */
internal class NavigationRequestLedger(private val limit:Int=6,private val byteBudget:Int=8192) {
    init {require(limit in 1..6 && byteBudget in 256..8192)}
    data class Lease(val sequence:Int,val deadline:Long)
    private var used=0;private var bytes=0;private var pending:Lease?=null
    val remaining:Int get()=if(bytes>=byteBudget)0 else limit-used
    fun begin(text:String,now:Long):Lease? {
        if(pending!=null || now<0 || now>Long.MAX_VALUE-10000 || remaining<=0 || text.length !in 1..1500)return null
        val size=text.toByteArray(Charsets.UTF_8).size
        if(size>byteBudget-bytes)return null
        bytes+=size;return Lease(++used,now+10000L).also{pending=it}
    }
    fun cancel(){pending=null}
    fun finish(lease:Lease,now:Long):Boolean {
        if(pending!==lease)return false
        pending=null
        return now>=lease.deadline-10000L && now<lease.deadline
    }
}
