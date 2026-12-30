package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo as Info
import android.view.accessibility.AccessibilityWindowInfo as Window
import dev.arrow.apk.AgentScreenPolicy as P

/** The existing opted-in PhoneAgentService owns the lease. This adapter owns no service,
 * activity, listener, screenshot or node cache. May run only synchronously under that lease. */
internal object DeviceScreenObservation {
    fun fromPage(page:P.Page):DeviceObservation? = DeviceScreenProjection.snapshot(page)
    fun elementIdForIndex(observation:DeviceObservation,nativeIndex:Int):String? =
        DeviceScreenProjection.elementIdForIndex(observation,nativeIndex)
    fun indexForId(observation:DeviceObservation,elementId:String):Int? =
        DeviceScreenProjection.indexForId(observation,elementId)

    private fun accepted(service:AccessibilityService,pkg:String,allowed:()->Boolean):Boolean =
        Build.VERSION.SDK_INT>=33 && pkg!=service.packageName && P.allowedPackage(pkg) && allowed()

    private fun extra(nodes:List<Info>):Map<Int,DeviceScreenProjection.Extra> = nodes.mapIndexed { i,n ->
        val actions=n.actionList.map { it.id }
        i to DeviceScreenProjection.Extra(n.isFocused,n.isLongClickable,Info.ACTION_LONG_CLICK in actions,
            Info.AccessibilityAction.ACTION_SCROLL_LEFT.id in actions,Info.AccessibilityAction.ACTION_SCROLL_RIGHT.id in actions,
            n.isFocused && singleLineSearchInput(n.inputType) && Info.AccessibilityAction.ACTION_IME_ENTER.id in actions,n.hintText?.takeIf{it.length in 1..40}?.toString(),
            n.stateDescription?.takeIf{it.length in 1..12}?.toString(),
            n.isEditable && Info.ACTION_SET_TEXT in actions && n.viewIdResourceName?.startsWith("${n.packageName}:id/")==true)
    }.toMap()

    internal fun singleLineSearchInput(type:Int):Boolean =
        (type and InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT &&
        (type and InputType.TYPE_MASK_VARIATION) in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL,InputType.TYPE_TEXT_VARIATION_FILTER) &&
        (type and (InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE))==0

    private fun permittedInput(n:Info):Boolean {
        if(!n.isEditable)return true
        val type=n.inputType
        return type==InputType.TYPE_NULL || (type and InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT &&
            (type and InputType.TYPE_MASK_VARIATION) in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL,InputType.TYPE_TEXT_VARIATION_FILTER)
    }

    private fun scan(service:AccessibilityService,pkg:String,valid:()->Boolean,localTab:Boolean=false,
                     block:(P.Page,List<Info>)->Unit){
        if(!accepted(service,pkg,valid))return
        try {
            AgentScreen.scan({if(valid())AgentScreen.focused(service,pkg) else null},pkg,
                {if(valid())AgentScreen.windowContext(service,pkg) else null},valid,strictResourceOwner=localTab,noFields=localTab){page,nodes->
                if(page.pkg==pkg && nodes.size==page.nodes.size && nodes.all(::permittedInput) && valid())block(page,nodes)
            }
        } catch(_:SecurityException){/* Permission revoked during the scan. */}
          catch(_:IllegalStateException){/* Disconnected service or stale window. */}
    }

    fun observe(service:AccessibilityService,selectedPackage:String,stillAuthorized:()->Boolean):DeviceObservation? =
        observe(service,selectedPackage,stillAuthorized,true)
    fun observe(service:AccessibilityService,selectedPackage:String,stillAuthorized:()->Boolean,detailed:Boolean):DeviceObservation? {
        var result:DeviceObservation?=null
        scan(service,selectedPackage,stillAuthorized){page,nodes->
            val snapshot=DeviceScreenProjection.snapshot(page,if(detailed)extra(nodes) else emptyMap(),detailed)
            if(stillAuthorized() && DeviceScreenProjection.currentRead(page.time,SystemClock.elapsedRealtime()))result=snapshot
        }
        return result
    }

    /** Local-only comparison to one word/phrase supplied directly by the user. Never use for
     * generic observation, for sending a frame to a model, or without the session lease. */
    fun observeAuthoredTab(service:AccessibilityService,pkg:String,authored:LocalTabWords,
                           stillAuthorized:()->Boolean,detailed:Boolean=true):DeviceObservation? {
        fun valid()=authored.pkg==pkg && authored.live(SystemClock.elapsedRealtime()) && stillAuthorized()
        var result:DeviceObservation?=null
        scan(service,pkg,::valid,localTab=true){page,nodes->
            val receipt=(if(detailed)"n-" else "p-")+java.util.UUID.randomUUID()
            val snapshot=DeviceScreenProjection.snapshotAuthoredTab(page,if(detailed)extra(nodes) else emptyMap(),detailed,receipt,authored)
            if(valid() && DeviceScreenProjection.currentRead(page.time,SystemClock.elapsedRealtime()))result=snapshot
        }
        return result
    }

    /** Higher windows are checked by geometry only, never by title, package of an unrelated
     * root, or keyboard contents. Do not route through an overlay even when it is ours. */
    internal enum class Coverage{CLEAR,OBSCURED,UNKNOWN}
    internal fun coverage(target:DeviceBounds,occluders:List<DeviceBounds>):Coverage{
        if(!target.valid || occluders.size>39 || occluders.any{!it.valid})return Coverage.UNKNOWN
        return if(occluders.any(target::overlaps))Coverage.OBSCURED else Coverage.CLEAR
    }
    private fun uncovered(service:AccessibilityService,selectedWindow:Int,b:DeviceBounds,onObscured:(()->Unit)?=null):Boolean {
        val windows=service.windows.takeIf { it.size in 1..40 } ?: return false
        val w=windows.singleOrNull { it.id==selectedWindow && it.displayId==Display.DEFAULT_DISPLAY &&
            it.type==Window.TYPE_APPLICATION && it.isFocused && it.isActive } ?: return false
        val higher=windows.filter{it.displayId==w.displayId && it.id!=w.id && it.layer>=w.layer}.map{other->
            val box=Rect().also(other::getBoundsInScreen)
            DeviceBounds(box.left,box.top,box.right,box.bottom)
        }
        return when(coverage(b,higher)){
            Coverage.OBSCURED->{onObscured?.invoke();false}
            Coverage.UNKNOWN->false
            Coverage.CLEAR->true
        }
    }

    /** Geometry alone can veto a local guide highlight, never authorize an action. */
    fun hintIsUncovered(service:AccessibilityService,selectedWindow:Int,bounds:DeviceBounds):Boolean =
        runCatching{uncovered(service,selectedWindow,bounds)}.getOrDefault(false)

    private fun inspect(service:AccessibilityService,selectedPackage:String,before:DeviceObservation,
                        elementId:String,stillAuthorized:()->Boolean,comparisonOnly:Boolean=false,onObscured:(()->Unit)?=null,
                        visit:(DeviceElement,Info)->Boolean):Boolean {
        if(selectedPackage!=before.packageName || before.protected || before.multiWindow || !stillAuthorized())return false
        val index=indexForId(before,elementId) ?: return false
        val elem=before.elements.singleOrNull { it.id==elementId } ?: return false
        val start=SystemClock.elapsedRealtime()
        if(start<before.createdAtMs || start-before.createdAtMs>=DeviceScreenProjection.MAX_AGE_MS)return false
        var ok=false
        val authored=before.localTabWords
        fun live()=stillAuthorized() && (authored==null || authored.pkg==selectedPackage &&
            authored.window==before.windowId && authored.live(SystemClock.elapsedRealtime()))
        if(!live() || authored!=null && (comparisonOnly || before.localTabShape.isNullOrEmpty()))return false
        scan(service,selectedPackage,::live,localTab=authored!=null){page,nodes->
            val detailed=before.id.startsWith("n-")
            val projectionPage=if(comparisonOnly)DeviceScreenProjection.comparisonForTextReceipt(page,index,elem) ?: return@scan else page
            val context=if(detailed)extra(nodes) else emptyMap()
            val fresh=(if(authored==null)DeviceScreenProjection.snapshot(projectionPage,context,detailed,before.id)
                else DeviceScreenProjection.snapshotAuthoredTab(projectionPage,context,detailed,before.id,authored)) ?: return@scan
            if(!DeviceScreenProjection.matches(before,fresh,SystemClock.elapsedRealtime()))return@scan
            val n=nodes.getOrNull(index) ?: return@scan
            if(n.packageName?.toString()!=selectedPackage || n.windowId!=before.windowId ||
                !n.isVisibleToUser || !n.isEnabled || n.isPassword || Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive ||
                !uncovered(service,before.windowId,elem.bounds,onObscured))return@scan
            if(!live() || !DeviceScreenProjection.currentRead(page.time,SystemClock.elapsedRealtime()))return@scan
            ok=visit(elem,n)
        }
        return ok
    }

    /** Only a native caller rechecking action authorization may enter use(). A semantic handle
     * is valid only in this callback, not after a coroutine, another call, or another screen. */
    fun withFreshTarget(service:AccessibilityService,selectedPackage:String,before:DeviceObservation,
                        elementId:String,action:DeviceActionType,stillAuthorized:()->Boolean,
                        onObscured:(()->Unit)?=null,use:(Info)->Boolean):Boolean =
        inspect(service,selectedPackage,before,elementId,stillAuthorized,onObscured=onObscured){e,n->
            action.name in e.actions && stillAuthorized() && use(n)
        }

    /** Only the approved query in a trusted selected app is compared. The redacted
     * after-observation must still match this distinct fresh scan. No title or input
     * value is returned or sent; no second operation is dispatched. */
    fun matchesSubmittedResult(service:AccessibilityService,selectedPackage:String,after:DeviceObservation,
                               expected:String,stillAuthorized:()->Boolean):Boolean {
        if(selectedPackage !in AgentSearchResultCheck.supported)return false
        return resultEvidence(service,selectedPackage,after,expected,false,stillAuthorized)!=null
    }
    fun matchesSearchHandoff(service:AccessibilityService,plan:VoiceAppSearch.Plan,after:DeviceObservation,
                             stillAuthorized:()->Boolean):AgentSearchResultCheck.Witness? {
        val pkg=plan.target.app.packageName
        if(plan.handler?.packageName!=pkg || plan.input.draft)return null
        return resultEvidence(service,pkg,after,plan.input.words,true,stillAuthorized)
    }
    fun inlineResult(service:AccessibilityService,pkg:String,after:DeviceObservation,query:String,active:()->Boolean)=
        resultEvidence(service,pkg,after,query,true,active)

    private fun resultEvidence(service:AccessibilityService,selectedPackage:String,after:DeviceObservation,
        expected:String,handoff:Boolean,stillAuthorized:()->Boolean):AgentSearchResultCheck.Witness? {
        if(!P.permittedQuery(expected) || after.keyboardVisible || after.packageName!=selectedPackage ||
            (!handoff && selectedPackage !in AgentSearchResultCheck.supported))return null
        val field=after.elements.filter{it.editable}.singleOrNull()?.takeIf {
            it.role=="search_field" && (if(handoff)P.searchField(listOf(it.resourceId)) else DeviceOwnedSearch.eligibleId(selectedPackage,it.resourceId))
        } ?: return null
        val index=indexForId(after,field.id) ?: return null
        var matched:AgentSearchResultCheck.Witness?=null
        scan(service,selectedPackage,stillAuthorized){page,nodes->
            if(page.loading || page.context.keyboardVisible || !stillAuthorized() || page.nodes.count{it.edit}!=1)return@scan
            val fresh=DeviceScreenProjection.snapshot(page,extra(nodes),true,after.id) ?: return@scan
            if(!DeviceScreenProjection.matches(after,fresh,SystemClock.elapsedRealtime()))return@scan
            val native=nodes.getOrNull(index) ?: return@scan
            if(!native.isEditable || !native.isEnabled || !native.isVisibleToUser || native.isPassword ||
                native.packageName?.toString()!=selectedPackage || native.windowId!=after.windowId ||
                native.viewIdResourceName!="$selectedPackage:id/${field.resourceId}" ||
                native.isShowingHintText || (Build.VERSION.SDK_INT>=34 && native.isAccessibilityDataSensitive) ||
                !permittedInput(native) || !uncovered(service,after.windowId,field.bounds))return@scan
            if(!stillAuthorized() || !DeviceActionExecutor.exactWords(native.text,expected))return@scan
            val bound=page.nodes.toMutableList()
            bound[index]=bound[index].copy(value=expected)
            val checked=P.Page(page.pkg,page.window,page.frame,bound,page.time,page.context)
            val proof=AgentSearchResultCheck.witness(checked,expected)
                ?: (if(handoff)AgentSearchResultCheck.emptyState(checked,expected) else null) ?: return@scan
            val row=proof.geometry
            if(uncovered(service,after.windowId,DeviceBounds(row.left,row.top,row.right,row.bottom)) &&
                stillAuthorized() && DeviceScreenProjection.currentRead(page.time,SystemClock.elapsedRealtime()))matched=proof
        }
        return matched
    }

    /** Local postcondition, not a text reader. Never transfer, persist, log or return field
     * contents. Requires the same single search control and the exact after-observation. */
    fun matchesCurrentSearchText(service:AccessibilityService,selectedPackage:String,after:DeviceObservation,
                                 elementId:String,expected:String,stillAuthorized:()->Boolean):Boolean {
        if(expected.isNotEmpty() && !P.permittedQuery(expected))return false
        if(after.elements.count { it.editable && it.role=="search_field" }!=1)return false
        return inspect(service,selectedPackage,after,elementId,stillAuthorized,comparisonOnly=true){e,n->
            if(e.role!="search_field" || !e.editable || !n.isEditable ||
                !P.searchField(listOf(n.viewIdResourceName.orEmpty().substringAfterLast('/'),n.hintText?.toString().orEmpty()))
                || !stillAuthorized())return@inspect false
            val value=if(n.isShowingHintText)null else n.text
            (if(value==null)expected.isEmpty() else value.length==expected.length && expected.indices.all{value[it]==expected[it]}) &&
                stillAuthorized()
        }
    }
}
