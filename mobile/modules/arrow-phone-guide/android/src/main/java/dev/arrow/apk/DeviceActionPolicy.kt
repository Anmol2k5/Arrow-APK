package dev.arrow.apk

import java.util.UUID

/** Native review capability, never serialized or supplied by speech, screen or model.
 * Keep this instance on the service; stop on every lifecycle/permission loss. All action
 * dispatches still require a fresh Android target check on the service's main thread.
 */
internal class DeviceActionPolicy(private val clockMs: () -> Long) {
    data class Decision(val status:DeviceStatus,val reason:String,val ticket:String?=null,val risk:DeviceRisk=DeviceRisk.BLOCKED)
    class Lease internal constructor(internal val generation:Long, internal val until:Long)
    private data class Page(val pkg:String,val win:Int,val box:DeviceBounds,val fingerprint:String,val rotation:Int,
        val w:Int,val h:Int,val ime:Boolean,val nodes:List<DeviceElement>,val authored:LocalTabWords?,val shape:String?)
    private data class Pending(val ticket:String,val req:DeviceActionRequest,val page:Page,val index:Int,
        val observedAt:Long,val until:Long,var approvedAt:Long?=null)
    private var session:String?=null
    private var pkg=""
    private var generation=0L
    private var started=0L
    private var lastClock=0L
    private var pending:Pending?=null
    private var active:Lease?=null
    private val dispatched=HashSet<String>()
    private val id=Regex("[A-Za-z0-9_:.\\-]{1,160}")
    private val targeted=setOf(DeviceActionType.TAP,DeviceActionType.LONG_PRESS,DeviceActionType.DOUBLE_TAP,
        DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD,DeviceActionType.SCROLL_LEFT,DeviceActionType.SCROLL_RIGHT,
        DeviceActionType.TYPE_TEXT,DeviceActionType.REPLACE_TEXT,DeviceActionType.CLEAR_TEXT,DeviceActionType.SUBMIT_SEARCH,
        DeviceActionType.PLAY_MEDIA,DeviceActionType.PAUSE_MEDIA,DeviceActionType.WAIT_ELEMENT)
    private val navigation=setOf(DeviceActionType.BACK,DeviceActionType.HOME,DeviceActionType.RECENTS,
        DeviceActionType.DISMISS_KEYBOARD,DeviceActionType.WAIT_SCREEN,DeviceActionType.READ_SCREEN)
    private val textActions=setOf(DeviceActionType.TYPE_TEXT,DeviceActionType.REPLACE_TEXT)
    private val searchActions=textActions+setOf(DeviceActionType.CLEAR_TEXT,DeviceActionType.SUBMIT_SEARCH)
    private fun deny(reason:String,status:DeviceStatus=DeviceStatus.BLOCKED,manual:Boolean=false)=
        Decision(status,reason,risk=if(manual) DeviceRisk.REQUIRES_MANUAL_USER_ACTION else DeviceRisk.BLOCKED)

    @Synchronized fun stop() {
        generation++; session=null; pkg=""; pending=null; active=null; dispatched.clear()
    }
    /** Only a real visible foreground opt-in calls this; there is deliberately no reset-by-model path. */
    @Synchronized fun startFromNativeUser(sessionId:String,packageName:String):Boolean {
        stop()
        if(!id.matches(sessionId)||!allowedPackage(packageName)) return false
        val now=clockMs()
        if(now<0 || now>Long.MAX_VALUE-SESSION_MS) return false
        session=sessionId;pkg=packageName;started=now;lastClock=now
        return true
    }
    private fun now():Long? {
        val t=clockMs()
        if(session==null) return null
        if(t<lastClock || t-started !in 0L until SESSION_MS){stop();return null}
        lastClock=t
        return t
    }
    @Synchronized fun isActive(sessionId:String)=now()!=null && session==sessionId
    private fun flags(n:DeviceElement)=listOf(n.label,n.description,n.hint,n.resourceId.substringAfterLast('/'))
    private fun protected(o:DeviceObservation)=o.protected || o.multiWindow || !o.bounds.valid || o.windowId<0 ||
        !allowedPackage(o.packageName) || o.elements.any { n->
        n.sensitive || flags(n).any(AgentScreenPolicy::sensitive) || n.packageName!=o.packageName || n.windowId!=o.windowId }
    /** Re-observing generates new element IDs. Normalize only references; compare every other field. */
    private fun page(o:DeviceObservation):Page? {
        if(o.elements.size>768 || o.id.isBlank() || o.fingerprint.isBlank() || o.elements.any{it.id.isBlank()}) return null
        val order=o.elements.mapIndexed{i,e->e.id to i.toString()}.toMap()
        if(order.size!=o.elements.size) return null
        val nodes=o.elements.mapIndexed { i,e->
            val parent=e.parentId?.let{order[it]?:return null}
            val children=e.childIds.map{order[it]?:return null}
            e.copy(id=i.toString(),parentId=parent,childIds=children,actions=e.actions.toSet())
        }
        return Page(o.packageName,o.windowId,o.bounds,o.fingerprint,o.rotation,o.widthPx,o.heightPx,o.keyboardVisible,nodes,o.localTabWords,o.localTabShape)
    }
    private fun validTarget(p:Page,i:Int,a:DeviceActionType):Boolean {
        val e=p.nodes.getOrNull(i)?:return false
        if(!e.visible || !e.enabled || !e.bounds.valid || !p.box.overlaps(e.bounds) || e.source!="accessibility")return false
        // Reject unreviewable controls, including a harmless child inside a restricted parent
        // and clickable containers whose descendants reveal an irreversible operation.
        val seen=HashSet<Int>()
        fun labelSafe(n:DeviceElement)=flags(n).filter{it.isNotBlank()}.all(AgentScreenPolicy::permittedLabel)
        var ancestor:Int?=i
        while(ancestor!=null) {
            val n=p.nodes.getOrNull(ancestor)?:return false
            if(!seen.add(ancestor)||!labelSafe(n))return false
            ancestor=n.parentId?.toIntOrNull()
        }
        val isScroll=a in setOf(DeviceActionType.SCROLL_FORWARD,DeviceActionType.SCROLL_BACKWARD,DeviceActionType.SCROLL_LEFT,DeviceActionType.SCROLL_RIGHT)
        if(!isScroll && a!=DeviceActionType.WAIT_ELEMENT){
            val queue=java.util.ArrayDeque<Int>()
            e.childIds.forEach {queue.add(it.toInt())}
            while(queue.isNotEmpty()){
                val j=queue.removeFirst()
                if(!seen.add(j))return false
                val n=p.nodes[j]
                if(!labelSafe(n))return false
                n.childIds.forEach{queue.add(it.toInt())}
            }
        }
        if(a==DeviceActionType.WAIT_ELEMENT)return true
        if(a.name !in e.actions)return false
        if(a in searchActions)return e.editable && AgentScreenPolicy.searchField(flags(e)) &&
            (a!=DeviceActionType.SUBMIT_SEARCH || (p.ime && e.focused && DeviceOwnedSearch.submitId(p.pkg,e.resourceId)))
        if(isScroll)return e.scrollable
        if(flags(e).none{it.isNotBlank()})return false
        return if(a==DeviceActionType.LONG_PRESS) e.longClickable else e.clickable
    }
    private fun reason(r:DeviceActionRequest,o:DeviceObservation,t:Long,initial:Boolean):Decision? {
        if(session!=r.sessionId)return deny("No active native session",DeviceStatus.CANCELLED)
        if(r.schemaVersion!=DEVICE_ENGINE_VERSION || !id.matches(r.actionId) || r.timeoutMs !in 1..30_000)return deny("Invalid request")
        if(o.loading && r.type !in setOf(DeviceActionType.READ_SCREEN,DeviceActionType.WAIT_ELEMENT,DeviceActionType.WAIT_SCREEN))
            return deny("App is loading; wait for a fresh review",DeviceStatus.STALE_OBSERVATION)
        if(r.targetPackage!=pkg || o.packageName!=pkg)return deny("Foreground application changed",DeviceStatus.APP_CHANGED)
        if((o.localTabWords==null)!=(o.localTabShape==null))return deny("Invalid local tab projection")
        o.localTabWords?.let{authored->
            val target=o.elements.singleOrNull{it.publicTabMember}
            if(!authored.live(t)||authored.session!=r.sessionId||authored.pkg!=o.packageName||authored.window!=o.windowId||
                o.localTabShape.isNullOrBlank()||target==null||target.label!=authored.label||
                r.type!=DeviceActionType.TAP||r.arguments.isNotEmpty()||
                r.expected!=DeviceExpected(selectedElement=authored.label)||target.selected||
                (initial && target.id!=r.targetElementId)||o.keyboardVisible)return deny("Only the requested reviewed tab can be selected")
        }
        if(protected(o))return deny("Restricted screen")
        if(t-o.createdAtMs !in 0L..OBS_MS || o.createdAtMs<started || (initial && o.id!=r.observationId))
            return deny("A current observation is required",DeviceStatus.STALE_OBSERVATION)
        // Back is only a reviewed keyboard-recovery tool when a fresh native
        // Search owns the visible IME. Model/voice mention of a keyboard alone
        // cannot turn this into a global Back on an unrelated editor.
        if(r.type==DeviceActionType.DISMISS_KEYBOARD && (r.expected!=DeviceExpected(keyboardVisible=false) ||
            !DeviceActionVerifier.recoverableKeyboard(o)))return deny("No reviewed focused Search keyboard")
        if(r.type !in targeted && r.type !in navigation)return deny("Use a separate native handoff or act manually",manual=true)
        if(r.type in targeted && r.targetElementId.isNullOrBlank() || r.type !in targeted && r.targetElementId!=null)return deny("Invalid target")
        if(DeviceOwnedSearch.requiresGrant(r.type)){
            if(!DeviceOwnedSearch.validArguments(r))return deny("Previously verified search and exact operation required")
            if(initial && r.type==DeviceActionType.SUBMIT_SEARCH &&
                o.elements.singleOrNull{it.id==r.targetElementId}?.let{DeviceOwnedSearch.canSubmit(o,it)}!=true)
                return deny("No focused native owned search with IME Enter")
        } else if(r.type in textActions){
            if(r.arguments.keys!=setOf("text") || !AgentScreenPolicy.permittedQuery(r.arguments["text"].orEmpty()))return deny("Non-sensitive reviewed search text required")
        } else if(r.arguments.isNotEmpty())return deny("Unexpected arguments")
        return null
    }
    @Synchronized fun stage(request:DeviceActionRequest,observation:DeviceObservation,edit:DeviceOwnedSearch?=null,editEpoch:Long=-1):Decision {
        val t=now()?:return deny("No active native session",DeviceStatus.CANCELLED)
        // Only one card is valid; even a failed new draft invalidates the previous card.
        pending=null
        if(active!=null || request.actionId in dispatched || dispatched.size>=MAX_ACTIONS)return deny("Action already consumed or budget reached")
        if(DeviceOwnedSearch.requiresGrant(request.type) && edit?.matches(request,editEpoch,observation.windowId,t)!=true)
            return deny("No current, verified user-owned search available")
        reason(request,observation,t,true)?.let{return it}
        val p=page(observation)?:return deny("Invalid observation")
        val i=observation.elements.indexOfFirst{it.id==request.targetElementId}
        if(request.type in targeted && !validTarget(p,i,request.type))return deny("No safe supported target",DeviceStatus.TARGET_NOT_FOUND)
        val ticket=UUID.randomUUID().toString()
        pending=Pending(ticket,request.copy(arguments=request.arguments.toMap()),p,i,observation.createdAtMs,
            minOf(started+SESSION_MS,observation.createdAtMs+REVIEW_MS))
        return Decision(DeviceStatus.CONFIRMATION_REQUIRED,"Review this exact action",ticket,DeviceRisk.REQUIRES_CONFIRMATION)
    }
    /** Cancel the displayed draft by identity. Drop reviewed, user-supplied arguments immediately;
     * never revoke an unrelated replacement review, or pretend an OS operation was undone. */
    @Synchronized fun abandon(owner:String,action:String):Boolean {
        val p=pending ?: return false
        if(p.req.sessionId!=owner || p.req.actionId!=action)return false
        pending=null;return true
    }
    private fun matches(p:Pending,ticket:String,request:DeviceActionRequest,fresh:DeviceObservation,t:Long):Boolean {
        if(p.ticket!=ticket || t>=p.until || p.req!=request || fresh.id==p.req.observationId ||
            fresh.createdAtMs<p.observedAt || reason(request,fresh,t,false)!=null)return false
        val freshPage=page(fresh)?:return false
        return freshPage==p.page && (request.type !in targeted || validTarget(freshPage,p.index,request.type))
    }
    /** Called solely by the actual user-pressed native confirmation control. */
    @Synchronized fun approveFromNativeUser(ticket:String,request:DeviceActionRequest,observation:DeviceObservation):Boolean {
        val t=now()?:return false
        val p=pending?:return false
        if(p.approvedAt!=null || !matches(p,ticket,request,observation,t)){pending=null;return false}
        p.approvedAt=t
        return true
    }
    /** Separate from a user click. Can only approve a request a local, explicitly enrolled
     * seek owns, and only once. Real fresh page equality + native policy still apply. */
    @Synchronized fun approveBoundedScroll(ticket:String,request:DeviceActionRequest,fresh:DeviceObservation,
        before:DeviceObservation,seek:DeviceScrollSearch):Boolean {
        val t=now()?:return false
        val p=pending?:return false
        if(p.approvedAt!=null || !matches(p,ticket,request,fresh,t) || before.id!=request.observationId ||
            page(before)!=p.page || !seek.claimBoundedScroll(request,before,t)){
            pending=null;return false
        }
        p.approvedAt=t;return true
    }
    /** Consumes before dispatch; no implicit retry even after failed, uncertain or cancelled dispatch. */
    @Synchronized fun consume(ticket:String,request:DeviceActionRequest,observation:DeviceObservation):Lease? {
        val t=now()?:return null
        val p=pending?:return null
        pending=null
        val approval=p.approvedAt?:return null
        if(t-approval !in 0L until DISPATCH_MS || active!=null || !matches(p,ticket,request,observation,t) ||
            !dispatched.add(request.actionId))return null
        return Lease(generation,minOf(started+SESSION_MS,t+request.timeoutMs)).also{active=it}
    }
    @Synchronized fun isCurrent(lease:Lease):Boolean {
        val t=now()?:return false
        return active===lease && generation==lease.generation && t<lease.until
    }
    @Synchronized fun finish(lease:Lease) {if(active===lease)active=null}
    companion object {
        // Some high-impact packages have opaque names the shared semantic package filter
        // cannot recognize. This is defense in depth, not an exhaustive bank directory.
        private val excluded=setOf("com.google.android.apps.nbu.paisa.user","com.google.android.gms",
            "com.android.vending","com.android.phone","com.squareup.cash","com.venmo","com.revolut.revolut")
        fun allowedPackage(name:String)=name !in excluded && AgentScreenPolicy.allowedPackage(name)
        private const val SESSION_MS=180_000L
        private const val REVIEW_MS=12_000L
        private const val OBS_MS=5_000L
        private const val DISPATCH_MS=3_000L
        private const val MAX_ACTIONS=24
    }
}
