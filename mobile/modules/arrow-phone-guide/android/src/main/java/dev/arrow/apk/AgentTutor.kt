package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import dev.arrow.apk.AgentActionProof.Result as Evidence

/** Read-only observation of a person using a selected app. No dispatch path or screen history. */
internal class AgentTutor(
    private val before:Policy.Page,
    private val proposal:AgentPlanner.Proposal,
    private val goal:AgentStep?,
    private val next:AgentStep?
) {
    enum class Result { WAIT, VERIFIED, NEXT_VISIBLE, CHECK_DESTINATION, CLOSED }
    private var last:Policy.Page?=null
    private var closed=false
    private var polls=0

    fun cancel(){ closed=true;last=null }

    fun sample(page:Policy.Page?,now:Long):Result {
        fun finish(result:Result):Result { cancel();return result }
        val prev=last
        if(closed || ++polls>50 || page==null || !supported(before) || !supported(page) ||
            now-before.time !in 1L..25_000L || page.time>now || now-page.time>1000L ||
            page.time<=(prev?.time?:before.time) || page.pkg!=before.pkg ||
            page.window!=before.window || page.frame!=before.frame ||
            before.resolveLabel(proposal.step.verb,proposal.step.label)!=proposal.index)
            return finish(Result.CLOSED)
        last=page
        if(prev==null || page.time-prev.time !in 250L..1800L)return Result.WAIT
        // The same proof as Assist, over a rolling pair. A person may need more than
        // four seconds to act. No earlier approval or execution ticket is retained.
        val proof=AgentActionProof(before,proposal.index,proposal.step,prev.time-1,
            !proposal.advances && proposal.step.verb=="tap",goal)
        if(proof.sample(prev,prev.time)!=Evidence.WAIT)return finish(Result.CLOSED)
        return when(proof.sample(page,now)){
            Evidence.WAIT -> Result.WAIT
            Evidence.UNRESOLVED -> finish(Result.CLOSED)
            Evidence.VERIFIED -> finish(Result.VERIFIED)
            Evidence.NAVIGATION_CHANGE -> {
                // A disappearing button is weak evidence. Continue only if the next
                // requested control newly appeared. Otherwise ask the person.
                val arrived=next!=null && before.resolveLabel(next.verb,next.label)==null &&
                    page.resolveLabel(next.verb,next.label)!=null
                finish(if(arrived)Result.NEXT_VISIBLE else Result.CHECK_DESTINATION)
            }
        }
    }

    companion object {
        fun supported(page:Policy.Page)=Policy.allowedPackage(page.pkg) && !page.context.multiWindow &&
            page.nodes.none { it.kind==Policy.Role.DIALOG }

        // Never speak labels, app text or queries. The region is derived from geometry.
        fun hint(page:Policy.Page,proposal:AgentPlanner.Proposal):String {
            val box=page.nodes[page.targets[proposal.index].index].box
            val region=AgentGuidePosition.describe(box,page.frame)
            return when(proposal.step.verb){
                "tap" -> "Tap the highlighted control in the $region."
                "type" -> "Enter your search words in the highlighted field in the $region."
                "forward" -> "Scroll forward in the highlighted area in the $region."
                else -> "Scroll backward in the highlighted area in the $region."
            }
        }
    }
}
