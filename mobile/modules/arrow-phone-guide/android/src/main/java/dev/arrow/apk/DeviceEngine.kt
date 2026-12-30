package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import java.util.UUID

/**
 * Local Android engine. A controller belongs to the existing PhoneAgentService;
 * its scope originates only in the native user-reviewed app selection.
 * A planner may propose a request but must not call nativeReviewAccepted.
 */
internal class DeviceEngine(private val service: AccessibilityService) {
    private val policy=DeviceActionPolicy(SystemClock::elapsedRealtime)
    private var sessionId:String?=null
    private var packageName:String?=null
    private var observation:DeviceObservation?=null
    private var detailedObservation=true
    private var scopeCheck:()->Boolean={false}
    private var epoch=0L
    internal data class Review(val request:DeviceActionRequest,val before:DeviceObservation,val ticket:String,val epoch:Long,val detailed:Boolean,val edit:DeviceOwnedSearch?=null,val editEpoch:Long=-1, val beforeTap:(()->Boolean)?=null)
    private fun main()=Looper.myLooper()==Looper.getMainLooper()
    fun active():Boolean=main() && sessionId?.let(policy::isActive)==true && scopeCheck()
    fun startFromNativeUser(pkg:String, stillScoped:()->Boolean):Boolean {
        if(!main() || !AgentScreenPolicy.allowedPackage(pkg))return false
        stop()
        val id=UUID.randomUUID().toString()
        if(!policy.startFromNativeUser(id,pkg))return false
        sessionId=id;packageName=pkg;scopeCheck=stillScoped
        return true
    }
    fun stop() {
        policy.stop();epoch++;sessionId=null;packageName=null;observation=null;scopeCheck={false}
    }
    fun invalidateObservation() { observation=null;epoch++ }
    fun abandon(request:DeviceActionRequest) {
        if(policy.abandon(request.sessionId,request.actionId) && observation?.id==request.observationId)observation=null
    }
    fun session():String?=if(active())sessionId else null
    fun capabilities():List<DeviceCapability> = listOf(
        DeviceCapability("semantic_observation",active(),"Local selected-app scope only"),
        DeviceCapability("reviewed_semantic_actions",active(),"Native approval for each action"),
        DeviceCapability("local_visual_guide",active() && Build.VERSION.SDK_INT>=34,"Separate one-shot consent; no pixels exported"),
        DeviceCapability("app_discovery",true,"Local launcher visibility"),
        DeviceCapability("external_delivery",false,"User performs final send/call/share"),
        DeviceCapability("unreviewed_coordinates",false,"Guide only; no arbitrary taps"))
    fun observe():DeviceObservation? {
        val pkg=packageName ?: return null
        if(!active())return null
        val next=DeviceScreenObservation.observe(service,pkg,{active() && packageName==pkg})
        detailedObservation=true;observation=next;return next
    }
    // Per-call projection only: neither the default engine observation nor any provider
    // gets a new vocabulary. Stage can only use the same in-process user-bound receipt.
    fun observeAuthoredTab(authored:LocalTabWords,stillReviewed:()->Boolean):DeviceObservation? {
        val owner=session() ?: return null
        fun valid()=authored.session==owner && packageName==authored.pkg && session()==owner &&
            authored.live(SystemClock.elapsedRealtime()) && stillReviewed()
        if(!valid())return null
        val next=DeviceScreenObservation.observeAuthoredTab(service,authored.pkg,authored,::valid,true)
        detailedObservation=true;observation=next;return next
    }
    fun stage(page:AgentScreenPolicy.Page,index:Int,step:AgentStep):Review? {
        val id=session() ?: return null
        val pkg=packageName ?: return null
        if(page.pkg!=pkg)return null
        val before=DeviceScreenObservation.fromPage(page) ?: return null
        val nativeIndex=page.targets.getOrNull(index)?.index ?: return null
        val elementId=DeviceScreenObservation.elementIdForIndex(before,nativeIndex) ?: return null
        val type=when(step.verb) {
            "tap" -> DeviceActionType.TAP
            "forward" -> DeviceActionType.SCROLL_FORWARD
            "backward" -> DeviceActionType.SCROLL_BACKWARD
            "type" -> DeviceActionType.TYPE_TEXT
            else -> return null
        }
        val arguments=if(type==DeviceActionType.TYPE_TEXT)mapOf("text" to step.text) else emptyMap()
        val request=DeviceActionRequest(sessionId=id,actionId=UUID.randomUUID().toString(),observationId=before.id,
            targetPackage=pkg,type=type,targetElementId=elementId,arguments=arguments,
            expected=if(type==DeviceActionType.TYPE_TEXT)DeviceExpected(textEquals=step.text) else null)
        detailedObservation=false;observation=before
        return stage(request)
    }
    /** Only stages a proposal. Does not approve, send Android input, or access a second app. */
    fun stage(request:DeviceActionRequest,edit:DeviceOwnedSearch?=null,editEpoch:Long=-1):Review? {
        if(!active() || request.sessionId!=sessionId || request.targetPackage!=packageName)return null
        val before=observation?.takeIf{it.id==request.observationId} ?: return null
        if(DeviceOwnedSearch.requiresGrant(request.type) && edit?.matches(request,editEpoch,before.windowId,SystemClock.elapsedRealtime())!=true)return null
        val decision=policy.stage(request,before,edit,editEpoch)
        val ticket=decision.ticket ?: return null
        if(decision.status!=DeviceStatus.CONFIRMATION_REQUIRED)return null
        return Review(request,before,ticket,epoch,detailedObservation,edit,editEpoch)
    }
    /** Invoked only from the native visible, exact-request Approve button. */
    fun nativeReviewAccepted(review:Review, stillReviewed:()->Boolean):DeviceActionResult =
        performReviewed(review,stillReviewed,null)
    /** Narrow capability, never a generic model-callable approval. The original same-list
     * direction/goal was consented to on screen and each previous step must be verified. */
    fun boundedScrollAccepted(review:Review,seek:DeviceScrollSearch,stillReviewed:()->Boolean):DeviceActionResult =
        performReviewed(review,stillReviewed,seek)
    private fun performReviewed(review:Review,stillReviewed:()->Boolean,seek:DeviceScrollSearch?):DeviceActionResult {
        val request=review.request
        fun remains()=active() && review.epoch==epoch && stillReviewed()
        fun rejected(status:DeviceStatus,why:String)=DeviceActionResult(request.sessionId,request.actionId,status,reason=why)
        if(!remains())return rejected(DeviceStatus.CANCELLED,"Review no longer active")
        val authored=review.before.localTabWords
        val fresh=(if(authored!=null)DeviceScreenObservation.observeAuthoredTab(service,request.targetPackage,authored,::remains,review.detailed)
            else DeviceScreenObservation.observe(service,request.targetPackage,{remains()},detailed=review.detailed))
            ?: return rejected(DeviceStatus.STALE_OBSERVATION,"Approved screen is unavailable")
        if(!remains())return rejected(DeviceStatus.CANCELLED,"Consent ended during native observation")
        val approved=if(seek==null)policy.approveFromNativeUser(review.ticket,request,fresh)
            else policy.approveBoundedScroll(review.ticket,request,fresh,review.before,seek)
        if(!approved)return rejected(DeviceStatus.STALE_OBSERVATION,"Approved screen or bounded scroll scope changed or expired")
        val lease=policy.consume(review.ticket,request,fresh) ?: return rejected(DeviceStatus.BLOCKED,"Approval rejected")
        return try {
            val editing=DeviceOwnedSearch.requiresGrant(request.type)
            if(editing && review.edit?.claim(request,review.editEpoch,fresh.windowId,SystemClock.elapsedRealtime())!=true)
                rejected(DeviceStatus.BLOCKED,"Owned search expired")
            else DeviceActionExecutor.execute(service,request,review.before,editing,review.beforeTap){remains() && policy.isCurrent(lease)}
        } finally { policy.finish(lease);observation=null }
    }
    fun verify(review:Review,after:DeviceObservation?,dispatched:Boolean,started:Long):DeviceActionResult =
        DeviceActionVerifier.verify(review.request,review.before,after,dispatched,started,SystemClock.elapsedRealtime(),
            { snapshot, element, words -> DeviceScreenObservation.matchesCurrentSearchText(service,review.request.targetPackage,snapshot,element,words){active() && review.epoch==epoch} },
            { snapshot, words -> DeviceScreenObservation.matchesSubmittedResult(service,review.request.targetPackage,snapshot,words){active() && review.epoch==epoch} }) {
            !active() || review.epoch!=epoch
        }
    fun poll(review:Review,started:Long):DeviceActionVerifier.Poll =
        DeviceActionVerifier.Poll(review.request,review.before,true,started,{!active() || review.epoch!=epoch},
            matchesResults={ snapshot,words -> DeviceScreenObservation.matchesSubmittedResult(service,review.request.targetPackage,snapshot,words){active() && review.epoch==epoch} },
            matchesText={ snapshot,element,words -> DeviceScreenObservation.matchesCurrentSearchText(service,review.request.targetPackage,snapshot,element,words){active() && review.epoch==epoch} })
    fun captureVisualContext(request:DeviceVisualRequest,before:DeviceObservation,query:String,stillReviewed:()->Boolean,done:(DeviceVisualResult)->Unit) {
        if(!active() || request.sessionId!=sessionId || request.packageName!=packageName || request.observationId!=before.id || !stillReviewed()){
            done(DeviceVisualResult(DeviceStatus.CANCELLED,request.observationId,"Visual review no longer active"));return
        }
        val fresh=DeviceScreenObservation.observe(service,request.packageName,{active() && stillReviewed()},detailed=before.id.startsWith("n-"))
        if(fresh==null || fresh.fingerprint!=before.fingerprint || fresh.windowId!=before.windowId ||
            fresh.bounds!=before.bounds || fresh.rotation!=before.rotation || fresh.multiWindow!=before.multiWindow ||
            SystemClock.elapsedRealtime()-before.createdAtMs !in 0..12_000L){
            done(DeviceVisualResult(DeviceStatus.STALE_OBSERVATION,request.observationId,"The reviewed screen changed"));return
        }
        val currentEpoch=epoch
        DeviceVisualContext.readApproved(service,request,before,query,{active() && epoch==currentEpoch && stillReviewed()},done)
    }
    /** A local native Activity must be in the foreground to display an intent review. */
    fun localTools(activity:Activity):DeviceAppTools =
        DeviceAppTools(activity,{setOfNotNull(packageName)},{sessionId==it && active()})
}
