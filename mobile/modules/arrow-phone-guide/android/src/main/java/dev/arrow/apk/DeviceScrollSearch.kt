package dev.arrow.apk

import java.util.UUID
import java.util.Locale

/**
 * A local recovery tool for one user-selected app. Each scroll is a *proposal* for a new
 * separate native review. Finding an exact public control does not press it, complete
 * the pending navigation goal, or imply a list's offscreen contents were inspected.
 */
internal class DeviceScrollSearch private constructor(
    private val session:String,private val original:Scope,val goal:String,val direction:DeviceActionType,
    private val start:Long
) {
    data class Goal(val name:String,val direction:DeviceActionType)
    private data class Scope(val pkg:String,val win:Int,val rect:DeviceBounds,val rotation:Int,val w:Int,val h:Int)
    private data class ListKey(val role:String,val id:String,val klass:String,val rect:DeviceBounds)
    sealed interface Step {
        data class Review(val request:DeviceActionRequest):Step
        data object Stabilize:Step
        data object Found:Step
        data class Stop(val why:String):Step
    }
    private var pending:DeviceActionRequest?=null
    private var pendingScope:ListKey?=null
    private var pinnedList:ListKey?=null
    private val seen=mutableSetOf<String>()
    private val samples=mutableSetOf<String>()
    private var last=-1L
    private var firstAt=-1L
    private var foundFingerprint:String?=null
    private var firstBounds:DeviceBounds?=null
    private var terminal=false
    var confirmedScrolls=0;private set
    private fun stop(why:String):Step.Stop {terminal=true;pending=null;pendingScope=null;return Step.Stop(why)}
    fun cancel(){stop("Scroll search stopped.")}
    fun current(now:Long)=!terminal && now-start in 0L until 45_000L
    fun reply(r:DeviceActionResult, now:Long):Boolean {
        val req=pending ?: return false
        if(!current(now) || r.sessionId!=session || r.actionId!=req.actionId)return false
        pending=null
        // A successful dispatch or changed display is not a safe basis for another scroll.
        if(!r.verified || !r.executed || r.status!=DeviceStatus.VERIFIED || r.beforeObservationId!=req.observationId ||
            r.afterObservationId.isNullOrBlank() || r.afterObservationId==r.beforeObservationId ||
            "scoped_content_moved_in_requested_direction" !in r.evidence || "confirmed_on_second_sample" !in r.evidence){
            stop("Scroll was not independently verified. Check the app before retrying.");return false
        }
        confirmedScrolls++;pinnedList=pendingScope;pendingScope=null
        return true
    }
    fun observe(owner:String?,o:DeviceObservation?,now:Long):Step {
        if(!current(now) || owner!=session || o==null || !safe(o) || scope(o)!=original ||
            o.createdAtMs<=last || now-o.createdAtMs !in 0L..750L || o.createdAtMs<start || !samples.add(o.id) ||
            samples.size>14)return stop("The window, permission or observation changed. No further scroll.")
        if(pending!=null)return stop("An earlier scroll is still unresolved.")
        last=o.createdAtMs
        val publicMatches=o.elements.filter {DevicePublicNavigation.goal(it.label)==goal}
        if(publicMatches.isNotEmpty()){
            val n=publicMatches.singleOrNull()?.takeIf{ DevicePublicNavigation.eligible(it,goal) && contained(o.bounds,it.bounds) }
                ?: return stop("More than one or no actionable match. Choose the control yourself.")
            if(firstAt<0 || foundFingerprint!=o.fingerprint || firstBounds!=n.bounds){
                firstAt=o.createdAtMs;foundFingerprint=o.fingerprint;firstBounds=n.bounds;return Step.Stabilize
            }
            return if(o.createdAtMs-firstAt>=250){terminal=true;Step.Found}else Step.Stabilize
        }
        if(firstAt>=0)return stop("The matching control disappeared. Review the changed screen.")
        if(confirmedScrolls>=3 || !seen.add(o.fingerprint))return stop("Reached the scroll limit or a repeated layout.")
        val list=listFor(o,direction) ?: return stop("No unique scrolling list with two verifiable rows. Navigate manually.")
        val key=ListKey(list.role,list.resourceId,list.className,list.bounds)
        if(pinnedList!=null && pinnedList!=key)return stop("The reviewed list changed.")
        val req=request(session,o,direction,list)
        pending=req;pendingScope=key
        return Step.Review(req)
    }
    companion object {
        private fun contained(a:DeviceBounds,b:DeviceBounds)=a.valid && b.valid && b.left>=a.left && b.right<=a.right &&
            b.top>=a.top && b.bottom<=a.bottom
        private fun listFor(o:DeviceObservation,direction:DeviceActionType):DeviceElement? =
            o.elements.filter{it.scrollable}.singleOrNull()?.takeIf {
                it.visible && it.enabled && !it.editable && !it.clickable && it.checked==null && it.role=="list" &&
                it.resourceId.isNotBlank() && it.className.isNotBlank() && it.className!="android.widget.HorizontalScrollView" &&
                contained(o.bounds,it.bounds) && direction.name in it.actions && DeviceActionVerifier.canTrackVerticalRows(o,it)
            }
        private fun request(session:String,o:DeviceObservation,direction:DeviceActionType,list:DeviceElement)=
            DeviceActionRequest(sessionId=session,actionId=UUID.randomUUID().toString(),observationId=o.id,
                targetPackage=o.packageName,type=direction,targetElementId=list.id,timeoutMs=4000)
        fun single(session:String?,o:DeviceObservation?,direction:DeviceActionType,now:Long):DeviceActionRequest? {
            if(session.isNullOrBlank() || o==null || !safe(o) || now-o.createdAtMs !in 0L..750L ||
                direction !in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD))return null
            return listFor(o,direction)?.let{request(session,o,direction,it)}
        }
        fun singleDirection(input:String):DeviceActionType? {
            if(input.length !in 4..60 || input.any{it.isISOControl()||it.category==CharCategory.FORMAT})return null
            val s=input.trim().lowercase(Locale.ROOT).trimEnd('.','!','।').replace(Regex(" +")," ")
            val m=Regex("""(?:please )?(?:(?:scroll|स्क्रॉल) (down|up)|(?:thoda |थोड़ा )?(neeche|niche|upar|नीचे|ऊपर) (?:scroll|स्क्रॉल)(?: karo| करो)?)""").matchEntire(s) ?:return null
            return if((m.groupValues[1]+m.groupValues[2]) in setOf("down","neeche","niche","नीचे"))DeviceActionType.SCROLL_FORWARD else DeviceActionType.SCROLL_BACKWARD
        }
        private fun scope(o:DeviceObservation)=Scope(o.packageName,o.windowId,o.bounds,o.rotation,o.widthPx,o.heightPx)
        private fun safe(o:DeviceObservation)=DeviceActionPolicy.allowedPackage(o.packageName) && o.windowId>=0 &&
            o.id.isNotBlank() && o.fingerprint.isNotBlank() && o.bounds.valid && !o.protected && !o.multiWindow && !o.keyboardVisible &&
            o.elements.size in 1..220 && o.elements.map{it.id}.distinct().size==o.elements.size &&
            o.elements.all{it.id.startsWith(o.id+":") && it.packageName==o.packageName && it.windowId==o.windowId &&
                !it.sensitive && it.source=="accessibility" && it.role !in setOf("dialog","web_content","other_field") &&
                !(it.role=="progress" && (it.label=="Loading" || it.description=="Loading"))}
        fun start(owner:String?,o:DeviceObservation?,g:Goal,now:Long):DeviceScrollSearch? =
            if(owner.isNullOrBlank() || o==null || !safe(o) || now-o.createdAtMs !in 0L..750L ||
                g.name !in DevicePublicNavigation.words || g.direction !in setOf(DeviceActionType.SCROLL_FORWARD,
                    DeviceActionType.SCROLL_BACKWARD))null else DeviceScrollSearch(owner,scope(o),g.name,g.direction,o.createdAtMs)
        /** Outcome, not a raw model instruction: one public label and one explicit direction. */
        fun spoken(input:String):Goal? {
            if(input.length !in 3..120 || input.any{it.isISOControl()||it.category==CharCategory.FORMAT})return null
            val text=input.trim().lowercase(Locale.ROOT).trimEnd('.','?','!','।').replace(Regex(" +")," ")
            val en=Regex("""(?:please )?scroll (down|up) (?:until (?:you (?:find|see) )?|to (?:find )?)(?:the )?(.+?)(?: tab| button)?(?: appears| is visible)?""").matchEntire(text)
            val hi=Regex("""(neeche|upar|नीचे|ऊपर) (?:scroll|स्क्रॉल) (?:karo|करो) (?:jab tak|जब तक) (.+?) (?:dikhe|दिखे)""").matchEntire(text)
            val m=en ?: hi ?: return null
            val name=DevicePublicNavigation.goal(m.groupValues[2]) ?: return null
            return Goal(name,if(m.groupValues[1] in setOf("down","neeche","नीचे"))DeviceActionType.SCROLL_FORWARD else DeviceActionType.SCROLL_BACKWARD)
        }
    }
}
