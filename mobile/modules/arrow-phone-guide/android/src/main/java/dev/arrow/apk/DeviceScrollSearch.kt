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
        data object AwaitList:Step
        data object Found:Step
        data class Stop(val why:String):Step
    }
    // Ephemeral, per-seek pane preference; this never authorizes Android input.
    private var chosenPane:ListKey?=null
    private var paneLayout:Set<ListKey>?=null
    private var pending:DeviceActionRequest?=null
    private var continuation:ListKey?=null
    private var settledLayout:((DeviceObservation,DeviceElement)->Boolean)?=null
    private var claimedSteps=0
    private var usedAction:String?=null
    private var pendingScope:ListKey?=null
    private var pinnedList:ListKey?=null
    private var focusedScope:ListKey?=null
    private val seen=mutableSetOf<String>()
    private val samples=mutableSetOf<String>()
    private var loadSince=-1L
    private var clearSince=-1L
    private var loadSamples=0
    private var last=-1L
    private var firstAt=-1L
    private var foundFingerprint:String?=null
    private var firstBounds:DeviceBounds?=null
    private var terminal=false
    var confirmedScrolls=0;private set
    private fun stop(why:String):Step.Stop {terminal=true;pending=null;pendingScope=null;continuation=null;settledLayout=null;return Step.Stop(why)}
    fun cancel(){stop("Scroll search stopped.")}
    // Optional visible, local permission for at most three native vertical scrolls of this
    // one list in this one seek. No tap, text, swipe, horizontal carousel or follow-up goal.
    // The pending action object is created locally inside observe(), never by JS or an LLM.
    private fun scopeCandidate(r:DeviceActionRequest,frame:DeviceObservation,now:Long):ListKey? {
        if(!current(now) || pending!==r || confirmedScrolls !in 0..2 || scope(frame)!=original ||
            frame.id!=r.observationId || now-frame.createdAtMs !in 0L until 12_000 || !safe(frame) ||
            frame.loading || r.type!=direction || direction !in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD) ||
            r.sessionId!=session || r.targetPackage!=original.pkg || r.arguments.isNotEmpty() || r.expected!=null)return null
        val node=frame.elements.singleOrNull{it.id==r.targetElementId} ?: return null
        if(node.className !in setOf("android.widget.ListView","android.widget.ScrollView",
            "android.widget.GridView","androidx.recyclerview.widget.RecyclerView") || !eligibleList(frame,node,direction) ||
            frame.elements.count{it.scrollable && it.resourceId==node.resourceId && it.className==node.className}!=1)return null
        if(!DeviceActionVerifier.hasListLandmark(frame,node) ||
            confirmedScrolls>0 && settledLayout?.invoke(frame,node)!=true)return null
        return keyOf(node).takeIf{it==pendingScope}
    }
    fun boundedScrollEnabled()=continuation!=null && !terminal
    fun offersBoundedScroll(r:DeviceActionRequest,frame:DeviceObservation,now:Long)=
        confirmedScrolls==0 && continuation==null && claimedSteps==0 && scopeCandidate(r,frame,now)!=null
    /** Called only by the explicit native 'Allow up to 3 scrolls' button. */
    fun enableBoundedScrollFromUser(r:DeviceActionRequest,frame:DeviceObservation,now:Long):Boolean {
        if(!offersBoundedScroll(r,frame,now))return false
        continuation=pendingScope
        return true
    }
    fun hasBoundedScroll(r:DeviceActionRequest,frame:DeviceObservation,now:Long):Boolean =
        continuation!=null && claimedSteps==confirmedScrolls && claimedSteps<3 && usedAction!=r.actionId &&
            scopeCandidate(r,frame,now)==continuation
    /** Consume before final fresh native rebind/dispatch; failure/unknown receipt closes the seek.
     * Every later claim requires the preceding exact directional receipt on TWO fresh samples. */
    fun claimBoundedScroll(r:DeviceActionRequest,frame:DeviceObservation,now:Long):Boolean {
        if(!hasBoundedScroll(r,frame,now))return false
        settledLayout=null;claimedSteps++;usedAction=r.actionId
        return true
    }
    /** Only the completed independent native Poll may bind the next offer to the
     * observed outcome; a provider receipt, cached source or new candidate is insufficient. */
    fun onVerifiedPoll(r:DeviceActionRequest,result:DeviceActionResult,poll:DeviceActionVerifier.Poll) {
        if(pending===r && continuation!=null && usedAction==r.actionId && !terminal)
            settledLayout=poll.takeContinuity(r,result)
    }
    fun current(now:Long)=!terminal && now-start in 0L until 45_000L
    fun reply(r:DeviceActionResult, now:Long):Boolean {
        val req=pending ?: return false
        if(!current(now) || r.sessionId!=session || r.actionId!=req.actionId)return false
        pending=null
        // A successful dispatch or changed display is not a safe basis for another scroll.
        if(continuation!=null && (claimedSteps!=confirmedScrolls+1 || usedAction!=req.actionId || settledLayout==null) ||
            !confirmedScroll(req,r)){
            stop("Scroll was not independently verified. Check the app before retrying.");return false
        }
        confirmedScrolls++;pinnedList=pendingScope;pendingScope=null
        return true
    }
    fun observe(owner:String?,o:DeviceObservation?,now:Long):Step {
        if(!current(now) || owner!=session || o==null || !safe(o,permitLoading=confirmedScrolls>0) || scope(o)!=original ||
            o.createdAtMs<=last || now-o.createdAtMs !in 0L..750L || o.createdAtMs<start || !samples.add(o.id) ||
            samples.size>14)return stop("The window, permission or observation changed. No further scroll.")
        if(pending!=null)return stop("An earlier scroll is still unresolved.")
        last=o.createdAtMs
        if(continuation!=null && confirmedScrolls>0){
            val target=o.elements.singleOrNull{it.scrollable && keyOf(it)==continuation}
            if(target==null || settledLayout?.invoke(o,target)!=true)
                return stop("The screen no longer matches the verified scroll. Review the current list again.")
        }
        // A positively acknowledged page can still fetch the next set of rows. Observe
        // that transition without resending the preceding scroll, or treating old rows
        // behind a spinner as the goal. Stop/foreign windows/private screens still win.
        if(loading(o) || loadSince>=0){
            if(loadSince<0)loadSince=o.createdAtMs
            if(++loadSamples>7 || now-loadSince>=3_000)return stop("The list did not settle. No input was repeated.")
            if(loading(o)){clearSince=-1;firstAt=-1;foundFingerprint=null;firstBounds=null;return Step.AwaitList}
            if(clearSince<0){clearSince=o.createdAtMs;return Step.AwaitList}
            if(o.createdAtMs-clearSince<250L)return Step.AwaitList
            loadSince=-1;clearSince=-1
        }
        // A split pane can already contain the requested label in its stationary sidebar.
        // Never call that discovery in the focused results pane or silently switch lists.
        val multi = o.elements.count { it.scrollable }>1
        val chosen=chosenPane
        val ownerList=if(chosen!=null){
            val lists=o.elements.filter{it.scrollable}
            // Geometry helps invalidate moved panes; never use it alone to identify one.
            if(!multi || lists.size!=paneLayout?.size || lists.map(::keyOf).toSet()!=paneLayout)
                return stop("The selected pane layout changed. Choose the list again.")
            val selected=lists.singleOrNull{keyOf(it)==chosen && it.visible && it.enabled && !it.editable &&
                it.role=="list" && it.checked==null && contained(o.bounds,it.bounds)}
                ?: return stop("The reviewed list is no longer available.")
            if(o.elements.any{it.focused} && focusedList(o)?.id!=selected.id)
                return stop("Input focus moved away from the chosen list.")
            selected
        }else if(multi) focusedList(o) ?: return stop("Focus one list and review again.") else null
        if(ownerList!=null) {
            val key=keyOf(ownerList)
            if(focusedScope!=null && focusedScope!=key || pinnedList!=null && pinnedList!=key)
                return stop("The focused scrolling list changed.")
            focusedScope=key
        } else if(focusedScope!=null)return stop("The focused list layout changed.")
        val by=o.elements.associateBy { it.id }
        val publicMatches=o.elements.filter {DevicePublicNavigation.goal(it.label)==goal &&
            (ownerList==null || nearestList(it,by)?.id==ownerList.id)}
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
        val list=(if(chosen!=null)ownerList?.takeIf{eligibleList(o,it,direction)} else listFor(o,direction))
            ?: return stop("No unique scrolling list with two verifiable rows. Navigate manually.")
        val key=keyOf(list)
        if(pinnedList!=null && pinnedList!=key)return stop("The reviewed list changed.")
        val req=request(session,o,direction,list)
        pending=req;pendingScope=key
        return Step.Review(req)
    }
    /** A short-lived local *choice*, never authority to scroll. Selecting a pane
     * resolves its semantic identity again and creates a normal one-use native review.
     * We retain only redacted identities/geometry and a blinded layout fingerprint. */
    class PaneChoice private constructor(
        private val owner:String, private val scope:Scope, private val fingerprint:String,
        private val source:String, private val at:Long, private val direction:DeviceActionType,
        private val keys:List<ListKey>, val labels:List<String>
    ) {
        private var spent=false
        @Synchronized private fun resolve(index:Int,currentOwner:String?,fresh:DeviceObservation?,now:Long):DeviceElement?{
            if(spent)return null
            spent=true
            val wanted=keys.getOrNull(index) ?: return null
            val o=fresh ?: return null
            if(currentOwner!=owner || now-at !in 0L until 8_000L || o.createdAtMs<=at ||
                now-o.createdAtMs !in 0L..750L || o.id==source || !safe(o) ||
                scope(o)!=scope || o.fingerprint!=fingerprint)return null
            val candidates=eligiblePanes(o,direction)
            if(candidates.map(::keyOf)!=keys)return null
            return candidates.singleOrNull{keyOf(it)==wanted}
        }
        fun choose(index:Int,currentOwner:String?,fresh:DeviceObservation?,now:Long):DeviceActionRequest? =
            resolve(index,currentOwner,fresh,now)?.let{request(owner,checkNotNull(fresh),direction,it)}
        /** A choice can be consumed for either a single review or a bounded search, never both.
         * Retain only semantic/geometry keys of the lists, not any item text or coordinates to tap. */
        fun chooseForSearch(index:Int,currentOwner:String?,fresh:DeviceObservation?,now:Long,goal:Goal):DeviceScrollSearch? {
            val n=resolve(index,currentOwner,fresh,now) ?: return null
            if(fresh==null || direction!=goal.direction || fresh.elements.any{it.focused} && focusedList(fresh)?.id!=n.id)return null
            val layout=fresh.elements.filter{it.scrollable}.map(::keyOf)
            if(layout.size !in 2..4 || layout.distinct().size!=layout.size)return null
            return start(owner,fresh,goal,now)?.also{it.chosenPane=keyOf(n);it.paneLayout=layout.toSet()}
        }
        companion object {
            fun offer(owner:String?,o:DeviceObservation?,direction:DeviceActionType,now:Long):PaneChoice?{
                if(owner.isNullOrBlank() || o==null || !safe(o) || now-o.createdAtMs !in 0L..750L ||
                    direction !in singleDirections ||
                    o.elements.count{it.scrollable} !in 2..4)return null
                val panes=eligiblePanes(o,direction)
                if(panes.isEmpty())return null
                fun third(lo:Int,hi:Int,min:Int,max:Int):Int{
                    val extent=max.toLong()-min
                    return (((lo.toLong()-min+hi.toLong()-min)*3)/(2*extent)).toInt().coerceIn(0,2)
                }
                val labels=panes.map{n->
                    val x=third(n.bounds.left,n.bounds.right,o.bounds.left,o.bounds.right)
                    val y=third(n.bounds.top,n.bounds.bottom,o.bounds.top,o.bounds.bottom)
                    val position=listOf("upper","middle","lower")[y]+" "+listOf("left","center","right")[x]
                    n.resourceId.replace('_',' ')+" · "+position
                }
                if(labels.distinct().size!=labels.size)return null
                return PaneChoice(owner,scope(o),o.fingerprint,o.id,o.createdAtMs,direction,panes.map(::keyOf),labels)
            }
        }
    }
    companion object {
        private fun contained(a:DeviceBounds,b:DeviceBounds)=a.valid && b.valid && b.left>=a.left && b.right<=a.right &&
            b.top>=a.top && b.bottom<=a.bottom
        private fun keyOf(n:DeviceElement)=ListKey(n.role,n.resourceId,n.className,n.bounds)
        // A single native input-focus owner + a reciprocal, bounded, visible parent chain
        // identifies the innermost scroll container. Keyboard/search focus is deliberately
        // excluded. Never infer active pane from screen coordinates, target size or order.
        private fun nearestList(leaf:DeviceElement,by:Map<String,DeviceElement>):DeviceElement?{
            var n=leaf
            val seen=HashSet<String>()
            while(seen.size<32 && seen.add(n.id)){
                if(!n.visible || !n.enabled || n.sensitive || n.editable || !n.bounds.valid ||
                    n.source!="accessibility")return null
                if(n.scrollable)return n
                val parent=by[n.parentId] ?: return null
                if(parent.childIds.count{it==n.id}!=1 || !contained(parent.bounds,n.bounds))return null
                n=parent
            }
            return null
        }
        private fun focusedList(o:DeviceObservation):DeviceElement?{
            val focused=o.elements.singleOrNull{it.focused} ?: return null
            val closest=nearestList(focused,o.elements.associateBy{it.id}) ?: return null
            // The existing independent verifier identifies the list across observations
            // via class/role/resource ID, not the (ephemeral) index or focus position.
            if(o.elements.count{it.scrollable && it.role==closest.role && it.resourceId==closest.resourceId &&
                    it.className==closest.className}!=1)return null
            return closest
        }
        private fun listFor(o:DeviceObservation,direction:DeviceActionType):DeviceElement? {
            val lists=o.elements.filter{it.scrollable}
            val selected=lists.singleOrNull() ?: focusedList(o) ?: return null
            return selected.takeIf { eligibleList(o,it,direction) }
        }
        private fun eligiblePanes(o:DeviceObservation,direction:DeviceActionType):List<DeviceElement> =
            o.elements.filter { n->n.scrollable && eligibleList(o,n,direction) &&
                n.resourceId.length in 1..64 && AgentScreenPolicy.resourceId(n.resourceId)==n.resourceId &&
                o.elements.count{other->other.role==n.role && other.scrollable &&
                    other.className==n.className && other.resourceId==n.resourceId}==1 }
        private fun eligibleList(o:DeviceObservation,it:DeviceElement,direction:DeviceActionType):Boolean =
                it.visible && it.enabled && !it.editable && !it.clickable && it.checked==null && it.role=="list" &&
                it.resourceId.isNotBlank() && it.className.isNotBlank() &&
                contained(o.bounds,it.bounds) && direction.name in it.actions &&
                if(direction in horizontalDirections)DeviceActionVerifier.canTrackHorizontalItems(o,it)
                else it.className!="android.widget.HorizontalScrollView" && DeviceActionVerifier.canTrackVerticalRows(o,it)
        private fun request(session:String,o:DeviceObservation,direction:DeviceActionType,list:DeviceElement)=
            DeviceActionRequest(sessionId=session,actionId=UUID.randomUUID().toString(),observationId=o.id,
                targetPackage=o.packageName,type=direction,targetElementId=list.id,timeoutMs=4000)
        fun single(session:String?,o:DeviceObservation?,direction:DeviceActionType,now:Long):DeviceActionRequest? {
            if(session.isNullOrBlank() || o==null || !safe(o) || now-o.createdAtMs !in 0L..750L ||
                direction !in singleDirections)return null
            return listFor(o,direction)?.let{request(session,o,direction,it)}
        }
        private val horizontalDirections=setOf(DeviceActionType.SCROLL_LEFT,DeviceActionType.SCROLL_RIGHT)
        private val singleDirections=horizontalDirections+setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD)
        /** Horizontal input means a reviewed semantic carousel step, not a raw
         * finger swipe that could dismiss an item or trigger a contextual action. */
        fun spokenDirection(input:String):DeviceActionType? {
            singleDirection(input)?.let{return it}
            if(input.length !in 5..64 || input.any{it.isISOControl()||it.category==CharCategory.FORMAT})return null
            val line=input.trim().lowercase(Locale.ROOT).trimEnd('.','!','।').replace(Regex(" +")," ")
            val m=Regex("""(?:please )?(?:scroll (?:(?:the )?carousel )?(left|right)|(?:(?:carousel|कैरोसेल) )?(left|right|बाएँ|दाएँ|बाएं|दाएं) (?:scroll karo|स्क्रॉल करो))""").matchEntire(line) ?: return null
            return if(m.groupValues[1]+m.groupValues[2] in setOf("left","बाएँ","बाएं"))DeviceActionType.SCROLL_LEFT else DeviceActionType.SCROLL_RIGHT
        }
        /** A current voice result must come from the exact reviewed request,
         * strict native directional proof and a second independent sample. */
        fun confirmedScroll(request:DeviceActionRequest,result:DeviceActionResult):Boolean =
            request.type in singleDirections && result.sessionId==request.sessionId && result.actionId==request.actionId &&
                result.status==DeviceStatus.VERIFIED && result.executed && result.verified &&
                !request.observationId.isNullOrBlank() && result.beforeObservationId==request.observationId &&
                !result.afterObservationId.isNullOrBlank() && result.afterObservationId!=request.observationId &&
                "scoped_content_moved_in_requested_direction" in result.evidence && "confirmed_on_second_sample" in result.evidence
        fun singleDirection(input:String):DeviceActionType? {
            if(input.length !in 4..60 || input.any{it.isISOControl()||it.category==CharCategory.FORMAT})return null
            val s=input.trim().lowercase(Locale.ROOT).trimEnd('.','!','।').replace(Regex(" +")," ")
            val m=Regex("""(?:please )?(?:(?:scroll|स्क्रॉल) (down|up)|(?:thoda |थोड़ा )?(neeche|niche|upar|नीचे|ऊपर) (?:scroll|स्क्रॉल)(?: karo| करो)?)""").matchEntire(s) ?:return null
            return if((m.groupValues[1]+m.groupValues[2]) in setOf("down","neeche","niche","नीचे"))DeviceActionType.SCROLL_FORWARD else DeviceActionType.SCROLL_BACKWARD
        }
        private fun scope(o:DeviceObservation)=Scope(o.packageName,o.windowId,o.bounds,o.rotation,o.widthPx,o.heightPx)
        private fun loading(o:DeviceObservation)=o.loading || o.elements.any{
            it.visible && it.role=="progress" && (it.label.equals("Loading",true) || it.description.equals("Loading",true))}
        private fun safe(o:DeviceObservation,permitLoading:Boolean=false)=(permitLoading || !loading(o)) && DeviceActionPolicy.allowedPackage(o.packageName) && o.windowId>=0 &&
            o.id.isNotBlank() && o.fingerprint.isNotBlank() && o.bounds.valid && !o.protected && !o.multiWindow && !o.keyboardVisible &&
            o.elements.size in 1..220 && o.elements.map{it.id}.distinct().size==o.elements.size &&
            o.elements.all{it.id.startsWith(o.id+":") && it.packageName==o.packageName && it.windowId==o.windowId &&
                !it.sensitive && it.source=="accessibility" && it.role !in setOf("dialog","web_content","other_field")}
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
