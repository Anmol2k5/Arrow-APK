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
    enum class Result { WAIT, CORRECT_SEARCH, VERIFIED, NEXT_VISIBLE, CHECK_DESTINATION, CLOSED }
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
            page.window!=before.window || page.frame!=before.frame || !sameDisplay(before.context,page.context) ||
            before.resolveLabel(proposal.step.verb,proposal.step.label)!=proposal.index)
            return finish(Result.CLOSED)
        last=page
        if(prev==null || page.time-prev.time !in 250L..1800L)return Result.WAIT
        // A stable mismatch can be corrected without losing the current step.
        // Never echo the entered text or label a partial prefix as an error.
        val step=proposal.step
        if(step.verb=="type"){
            fun field(p:Policy.Page)=p.nodes.singleOrNull{it.edit}?.takeIf {
                it.enabled && !it.unsafe && it.kind==Policy.Role.SEARCH_FIELD
            }
            val a=field(prev)
            val b=field(page)
            val value=b?.value
            if(a!=null && b!=null && a.path==b.path && b.path==field(before)?.path &&
                !value.isNullOrBlank() && value==a.value && value!=field(before)?.value &&
                !step.text.startsWith(value))return Result.CORRECT_SEARCH
        }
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
            page.nodes.none { it.kind in setOf(Policy.Role.DIALOG,Policy.Role.OTHER_FIELD,Policy.Role.WEB_CONTENT) }

        // A 180-degree rotation can leave identical frame dimensions. Retire the
        // old guide/read proof before any correction or new marker on that display.
        fun sameDisplay(a:Policy.WindowContext,b:Policy.WindowContext)=
            a.rotation==b.rotation && a.screenWidth==b.screenWidth && a.screenHeight==b.screenHeight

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

/** Local, optional live Q&A. Only safe role/geometry and reviewed control labels are shown;
 * input values, raw text, IDs and screenshots are never kept in the tour or spoken. */
internal class AgentControlTour(first:Policy.Page, private val start:Long) {
    private val pkg=first.pkg
    private val window=first.window
    private val frame=first.frame
    private val geometry=first.context
    private var last=-1L
    private var closed=false
    private var samples=0
    private var quiet=0
    private var lastView:View?=null
    val nextPollMs:Long get()=if(quiet>=3) 1800L else 750L
    data class Control(val label:String,val verb:String,val role:Policy.Role,
        val box:Policy.Box,val region:String,val selected:Boolean,val checked:Boolean?,
        val axis:Policy.CollectionAxis)
    data class View(val controls:List<Control>,val keyboard:Boolean)
    fun stop(){closed=true;lastView=null}

    fun active(now:Long)=!closed && samples<90 && now-start in 0L until 45_000L

    /** A stale/protected/split or rotated window permanently ends this lease. */
    fun read(p:Policy.Page?,now:Long):View? {
        if(closed || ++samples>90 || now-start !in 0L until 45_000L || p==null ||
            p.pkg!=pkg || p.window!=window || p.frame!=frame || !AgentTutor.supported(p) ||
            !AgentTutor.sameDisplay(geometry,p.context) ||
            p.time<start-500 || p.time<last || now-p.time !in 0L..500L){
            stop();return null
        }
        last=p.time
        return View(p.targets.mapIndexedNotNull { targetIndex,t ->
            val n=p.nodes.getOrNull(t.index) ?: return@mapIndexedNotNull null
            val v=t.verbs.firstOrNull() ?: return@mapIndexedNotNull null
            if(n.unsafe || !n.enabled || n.clippedAtWindow || !Policy.permittedLabel(t.label) ||
                (n.edit && n.value!="") || p.context.keyboard?.overlaps(n.box)==true ||
                n.box.left<frame.left || n.box.top<frame.top || n.box.right>frame.right ||
                n.box.bottom>frame.bottom || n.box.right<=n.box.left || n.box.bottom<=n.box.top ||
                p.resolveLabel(v,if(v=="forward" || v=="backward") "" else t.label)!=targetIndex)
                return@mapIndexedNotNull null
            Control(t.label,v,n.kind,n.box,AgentGuidePosition.describe(n.box,frame),
                n.selected,n.checked,n.collection)
        },p.context.keyboardVisible).also { fresh ->
            quiet=if(fresh==lastView) minOf(3,quiet+1) else 0
            lastView=fresh
        }
    }

    /** No tap path. The explanation describes evidence, never an unknown destination. */
    fun explanation(c:Control,language:String="en"):String {
        if(language=="hi"){
            val where=when(c.region){
                "upper left" -> "ऊपर बाईं ओर"; "upper center" -> "ऊपर बीच में"; "upper right" -> "ऊपर दाईं ओर"
                "lower left" -> "नीचे बाईं ओर"; "lower center" -> "नीचे बीच में"; "lower right" -> "नीचे दाईं ओर"
                "middle left" -> "बीच में बाईं ओर"; "middle right" -> "बीच में दाईं ओर"; else -> "बीच में"
            }
            val role=when{
                c.verb=="type" -> "यह खोज फ़ील्ड है। आप इसमें खुद लिख सकते हैं।"
                c.verb=="forward" || c.verb=="backward" -> if(c.axis==Policy.CollectionAxis.HORIZONTAL)
                    "इस हिस्से को दाएँ या बाएँ स्क्रॉल कर सकते हैं।" else "इस हिस्से को स्क्रॉल कर सकते हैं।"
                c.role==Policy.Role.TOGGLE && c.checked!=null -> if(c.checked)"यह स्विच अभी चालू है।" else "यह स्विच अभी बंद है।"
                c.role==Policy.Role.DROPDOWN -> "यह विकल्पों की सूची खोलने वाला नियंत्रण है।"
                else -> "ऐप के अनुसार इसे टैप कर सकते हैं। आगे क्या खुलेगा, इसकी पुष्टि नहीं हुई है।"
            }
            return "$where। $role"+if(c.selected)" ऐप इसे चयनित दिखाता है।" else ""
        }
        val detail=when {
            c.verb=="type" -> "This is a search input. You can type your query here; Arrow won't enter it."
            c.verb=="forward" || c.verb=="backward" -> if(c.axis==Policy.CollectionAxis.HORIZONTAL)
                "This area can scroll horizontally to show other items."
                else "This area supports scrolling through its contents."
            c.role==Policy.Role.TOGGLE && c.checked!=null -> "This is a toggle. Its current state is "+(if(c.checked)"on." else "off.")
            c.role==Policy.Role.DROPDOWN -> "This control offers a list of choices."
            else -> "The app marks this control as tappable. Its destination isn't verified."
        }
        return "In the ${c.region}. "+detail+(if(c.selected)" The app marks it as selected." else "")
    }
}
