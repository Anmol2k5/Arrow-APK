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

    fun resolve(answer:String):AgentPlanner.Proposal? {
        val id=Regex("""\s*\{\s*"choice"\s*:\s*([0-9]|1[0-2])\s*}\s*""")
            .matchEntire(answer)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return choices.getOrNull(id-1)
    }
    companion object {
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
