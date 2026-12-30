package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo as Info
import java.util.Locale

/** Native reviewed actions only. The calling controller owns the single-use action lease.
 * No raw coordinates, gestures, recursive pressing, text fallback, global keys or attempts
 * on alternate controls. Nodes do not escape the synchronous fresh observation.
 */
internal object DeviceActionExecutor {
    private const val MAX_REVIEW_AGE_MS = 12_000L
    private val semantic = setOf(DeviceActionType.TAP, DeviceActionType.TYPE_TEXT,
        DeviceActionType.SCROLL_FORWARD, DeviceActionType.SCROLL_BACKWARD,
        DeviceActionType.SCROLL_LEFT, DeviceActionType.SCROLL_RIGHT, DeviceActionType.PLAY_MEDIA,
        DeviceActionType.PAUSE_MEDIA)

    /** A native target can reject before dispatch, or offer exactly one reviewed Android call. */
    internal data class NativeOperation(val refusal: DeviceStatus? = null, val obscured:Boolean=false, val send: (() -> Boolean)? = null)
    internal fun checked(request: DeviceActionRequest, before: DeviceObservation, now: () -> Long,
                         stillValid: () -> Boolean, ownedSearch:Boolean=false,
                         resolve: (DeviceElement, (NativeOperation) -> Boolean) -> Boolean): DeviceActionResult {
        val start = now()
        fun result(status: DeviceStatus, reason: String, executed: Boolean = false) =
            DeviceActionResult(request.sessionId, request.actionId, status, executed = executed, verified = false,
                beforeObservationId = before.id, reason = reason, durationMs = (now() - start).coerceAtLeast(0))
        fun timedOut() = now() - start !in 0L until request.timeoutMs
        fun stale() = now() - before.createdAtMs !in 0L until MAX_REVIEW_AGE_MS
        if (request.schemaVersion != DEVICE_ENGINE_VERSION || request.timeoutMs !in 1L..30_000L ||
            listOf(request.sessionId, request.actionId).any { it.isBlank() || it.length > 128 || it.any(Char::isISOControl) })
            return result(DeviceStatus.BLOCKED, "Invalid action envelope.")
        if (!stillValid()) return result(DeviceStatus.CANCELLED, "Native review is no longer active.")
        if (request.targetPackage != before.packageName) return result(DeviceStatus.APP_CHANGED, "Different reviewed app.")
        if (!AgentScreenPolicy.allowedPackage(before.packageName) || before.protected || before.multiWindow)
            return result(DeviceStatus.BLOCKED, "Screen is outside reviewed scope.")
        if (request.observationId == null || request.observationId != before.id || stale())
            return result(DeviceStatus.STALE_OBSERVATION, "Review the current screen again.")
        val edit=DeviceOwnedSearch.edited(request.type) && ownedSearch
        val submit=request.type==DeviceActionType.SUBMIT_SEARCH && ownedSearch
        if (!edit && !submit && request.type !in semantic)
            return result(DeviceStatus.UNSUPPORTED, "No reviewed semantic operation for this action.")
        if ((edit || submit) && !DeviceOwnedSearch.validArguments(request))return result(DeviceStatus.BLOCKED,"Invalid owned search operation")
        if (!edit && !submit && ((request.type == DeviceActionType.TYPE_TEXT && (request.arguments.keys != setOf("text") ||
                request.arguments["text"]?.let(AgentScreenPolicy::permittedQuery) != true)) ||
            (request.type != DeviceActionType.TYPE_TEXT && request.arguments.isNotEmpty())))
            return result(DeviceStatus.BLOCKED, "Unexpected or private action arguments.")
        val element = before.elements.singleOrNull { it.id == request.targetElementId }
            ?: return result(DeviceStatus.TARGET_NOT_FOUND, "No unique reviewed target.")
        if (element.sensitive || !element.visible || !element.enabled || element.source != "accessibility" ||
            element.packageName != before.packageName || element.windowId != before.windowId ||
            !before.bounds.valid || !element.bounds.valid ||
            element.bounds.left < before.bounds.left || element.bounds.right > before.bounds.right ||
            element.bounds.top < before.bounds.top || element.bounds.bottom > before.bounds.bottom)
            return result(DeviceStatus.BLOCKED, "Target outside the reviewed window.")
        val tapLike = request.type in setOf(DeviceActionType.TAP, DeviceActionType.PLAY_MEDIA, DeviceActionType.PAUSE_MEDIA)
        if ((request.type.name !in element.actions && !(tapLike && "TAP" in element.actions)) ||
            (tapLike && (!element.clickable || element.role != "button" || element.editable || element.checked != null)) ||
            ((request.type == DeviceActionType.TYPE_TEXT || edit) && (!element.editable || element.role != "search_field")) ||
            (edit && (!DeviceOwnedSearch.eligibleId(before.packageName,element.resourceId) || before.elements.count{it.editable}!=1)) ||
            (submit && !DeviceOwnedSearch.canSubmit(before,element)) ||
            (!tapLike && !edit && !submit && request.type != DeviceActionType.TYPE_TEXT && !element.scrollable))
            return result(DeviceStatus.UNSUPPORTED, "Control does not advertise the required native action.")
        val label = element.label.lowercase(Locale.ROOT)
        if (tapLike && (label.isBlank() || !AgentScreenPolicy.permittedLabel(element.label) ||
                (request.type == DeviceActionType.PLAY_MEDIA && label !in setOf("play", "प्ले")) ||
                (request.type == DeviceActionType.PAUSE_MEDIA && label !in setOf("pause", "पॉज़"))))
            return result(DeviceStatus.BLOCKED, "Not a safe reviewed navigation control.")
        var reviewed = false
        var attempted = false
        var outcome = result(DeviceStatus.STALE_OBSERVATION, "The current target did not match the reviewed screen.")
        try {
            resolve(element) { op ->
                if (reviewed) return@resolve false
                reviewed = true
                outcome = when {
                    !stillValid() -> result(DeviceStatus.CANCELLED, "Review cancelled before dispatch.")
                    timedOut() -> result(DeviceStatus.TIMEOUT, "Action deadline expired before dispatch.")
                    stale() -> result(DeviceStatus.STALE_OBSERVATION, "Screen review expired before dispatch.")
                    op.obscured -> result(DeviceStatus.BLOCKED, "Another window overlaps the reviewed control. No input was sent. Use the app manually, or uncover the control and review it again.")
                    op.refusal != null || op.send == null -> result(op.refusal ?: DeviceStatus.BLOCKED, "Target no longer supports that reviewed action.")
                    else -> {
                        // Never retry a negative/exceptional native acknowledgement: it is not evidence of no effect.
                        attempted = true
                        // Some framework readers catch stale-node/permission exceptions inside the
                        // scan. Capture dispatch exceptions here so they cannot become a stale/no-action claim.
                        try {
                            if (op.send.invoke()) result(DeviceStatus.EXECUTED_UNVERIFIED, "Android acknowledged dispatch; outcome needs an independent observation.", true)
                            else result(DeviceStatus.FAILED, "Android did not acknowledge the attempt; check the screen before any new action.")
                        } catch (_: RuntimeException) {
                            result(DeviceStatus.FAILED, "Dispatch interrupted; outcome unknown.")
                        }
                    }
                }
                outcome.executed
            }
        } catch (_: SecurityException) {
            if (attempted && outcome.executed) return outcome
            return result(if (attempted) DeviceStatus.FAILED else DeviceStatus.PERMISSION_REQUIRED,
                if (attempted) "Dispatch interrupted; outcome unknown." else "Android disallowed observation.")
        } catch (_: RuntimeException) {
            if (attempted && outcome.executed) return outcome
            return result(DeviceStatus.FAILED, if (attempted) "Dispatch interrupted; outcome unknown." else "Current screen unreadable.")
        }
        if (!reviewed) return when {
            !stillValid() -> result(DeviceStatus.CANCELLED, "Review cancelled during observation.")
            timedOut() -> result(DeviceStatus.TIMEOUT, "Fresh observation timed out.")
            else -> outcome
        }
        return outcome
    }

    // Only Back and an explicitly reviewed visible IME dismissal use a global action.
    // They can leave an app; the service stops on a scope change and never retries.
    internal fun checkedBack(request:DeviceActionRequest,before:DeviceObservation,fresh:DeviceObservation?,
                             now:Long,stillValid:()->Boolean,send:()->Boolean):DeviceActionResult {
        fun outcome(status:DeviceStatus,reason:String,executed:Boolean=false)=DeviceActionResult(
            request.sessionId,request.actionId,status,executed=executed,beforeObservationId=before.id,reason=reason)
        if(!stillValid())return outcome(DeviceStatus.CANCELLED,"Native review is no longer active")
        if(request.schemaVersion!=DEVICE_ENGINE_VERSION || request.sessionId.isBlank() || request.actionId.isBlank() ||
            before.id.isBlank() || before.fingerprint.isBlank() || !before.bounds.valid || before.windowId<0 ||
            request.type !in setOf(DeviceActionType.BACK,DeviceActionType.DISMISS_KEYBOARD) ||
            request.targetElementId!=null || request.arguments.isNotEmpty() || request.observationId!=before.id ||
            request.targetPackage!=before.packageName || request.timeoutMs !in 1L..30_000L ||
            !AgentScreenPolicy.allowedPackage(before.packageName) || before.protected || before.multiWindow)
            return outcome(DeviceStatus.BLOCKED,"Not a scoped Back request")
        if(fresh==null || fresh.id.isBlank() || fresh.id==before.id || fresh.packageName!=before.packageName || fresh.windowId!=before.windowId ||
            fresh.fingerprint!=before.fingerprint || fresh.bounds!=before.bounds || fresh.rotation!=before.rotation ||
            fresh.protected || fresh.multiWindow || now-before.createdAtMs !in 0L until MAX_REVIEW_AGE_MS ||
            now-fresh.createdAtMs !in 0L..750L || fresh.createdAtMs<before.createdAtMs)
            return outcome(DeviceStatus.STALE_OBSERVATION,"Screen changed; review again")
        if(request.type==DeviceActionType.DISMISS_KEYBOARD && (!before.keyboardVisible || !fresh.keyboardVisible))
            return outcome(DeviceStatus.TARGET_NOT_FOUND,"Keyboard is not visible")
        if(!stillValid())return outcome(DeviceStatus.CANCELLED,"Review cancelled before dispatch")
        return try {
            if(send())outcome(DeviceStatus.EXECUTED_UNVERIFIED,"Android acknowledged Back; verify the destination",true)
            else outcome(DeviceStatus.FAILED,"Android did not acknowledge Back; check before any further action")
        }catch(_:RuntimeException){outcome(DeviceStatus.FAILED,"Back outcome unknown; do not retry")}
    }

    internal fun currentBackWindow(type:DeviceActionType,before:DeviceObservation,window:Int?,
                                   context:AgentScreenPolicy.WindowContext?):Boolean =
        type in setOf(DeviceActionType.BACK,DeviceActionType.DISMISS_KEYBOARD) && context!=null &&
        !context.multiWindow && window==before.windowId && context.rotation==before.rotation &&
        context.screenWidth==before.widthPx && context.screenHeight==before.heightPx &&
        context.keyboardVisible==before.keyboardVisible &&
        (type!=DeviceActionType.DISMISS_KEYBOARD || context.keyboardVisible)

    fun execute(service: AccessibilityService, request: DeviceActionRequest, before: DeviceObservation,ownedSearch:Boolean=false, beforeTap:(()->Boolean)?=null,
                stillValid: () -> Boolean): DeviceActionResult {
        if (Build.VERSION.SDK_INT < 33)
            return DeviceActionResult(request.sessionId, request.actionId, DeviceStatus.UNSUPPORTED,
                beforeObservationId = before.id, reason = "Fresh semantic observations require Android 13 or later.")
        val type = request.type
        if(type==DeviceActionType.BACK || type==DeviceActionType.DISMISS_KEYBOARD){
            val fresh=DeviceScreenObservation.observe(service,request.targetPackage,stillValid,detailed=before.id.startsWith("n-"))
            return checkedBack(request,before,fresh,SystemClock.elapsedRealtime(),stillValid){
                // The IME can disappear while the tree is being re-resolved. Back in
                // that case may navigate away instead of hiding the keyboard. Recheck
                // display/window/IME metadata immediately before the single dispatch.
                val context=AgentScreen.windowContext(service,request.targetPackage)
                val root=AgentScreen.focused(service,request.targetPackage)
                if(!currentBackWindow(type,before,root?.windowId,context) || !stillValid())false
                else service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
        }
        // Snapshot arguments to avoid a mutable map replacing reviewed text during dispatch.
        val frozen = request.copy(arguments = request.arguments.toMap())
        return checked(frozen, before, SystemClock::elapsedRealtime, stillValid,ownedSearch) { element, complete ->
            val nativeType = if (type == DeviceActionType.PLAY_MEDIA || type == DeviceActionType.PAUSE_MEDIA) DeviceActionType.TAP else type
            DeviceScreenObservation.withFreshTarget(service, frozen.targetPackage, before, element.id, nativeType, stillValid,
                onObscured={complete(NativeOperation(refusal=DeviceStatus.BLOCKED,obscured=true));Unit}) { n ->
                if(beforeTap!=null && (type!=DeviceActionType.TAP || !beforeTap() || !stillValid()))
                    complete(NativeOperation(refusal=DeviceStatus.STALE_OBSERVATION))
                else complete(operation(n, frozen, before.windowId))
            }
        }
    }

    internal fun exactWords(value:CharSequence?,expected:String)=value!=null && expected.isNotEmpty() &&
        value.length==expected.length && expected.indices.all{value[it]==expected[it]}
    /** Only metadata is retained for the final Android editor refresh. Do not
     * cache or log an editable value. A changed private editor is rejected
     * without inspecting its content. This is not an atomic OS edit lock. */
    internal data class EditorAnchor(val owner:String?,val window:Int,val resource:String?,val klass:String?,
        val box:DeviceBounds,val inputType:Int,val focused:Boolean)
    internal fun sameEditor(old:EditorAnchor,new:EditorAnchor,targetPackage:String,window:Int):Boolean =
        old==new && old.owner==targetPackage && old.window==window && old.box.valid && !old.klass.isNullOrBlank()
    private fun editorAnchor(n:Info):EditorAnchor{
        val box=android.graphics.Rect().also(n::getBoundsInScreen)
        return EditorAnchor(n.packageName?.toString(),n.windowId,n.viewIdResourceName,n.className?.toString(),
            DeviceBounds(box.left,box.top,box.right,box.bottom),n.inputType,n.isFocused)
    }
    /** Comparing two local snapshots is not an Android atomic transaction. It does prevent
     * acting on a recycled native node after the full scan and before the final semantic input.
     * Never read editable node contents or keep labels outside this single dispatch. */
    internal data class ControlAnchor(val owner:String,val window:Int,val klass:String,val resource:String?,
        val box:DeviceBounds,val clickable:Boolean,val scrollable:Boolean,val selected:Boolean,val focused:Boolean,
        val captions:List<String>,val action:Int,val effect:String)
    internal fun safeNativeCaption(value:CharSequence?):String? {
        if(value==null || value.isEmpty())return ""
        if(value.length>80)return null
        val text=value.toString().trim()
        return text.takeIf{it.isEmpty() || AgentScreenPolicy.permittedLabel(it)}
    }
    internal fun sameControlAnchor(a:ControlAnchor?,b:ControlAnchor?,pkg:String,window:Int)=
        a!=null && a==b && a.owner==pkg && a.window==window && window>=0 && a.box.valid && a.klass.isNotBlank()
    private fun controlAnchor(n:Info,pkg:String,window:Int,action:Int,expected:ControlAnchor?=null):ControlAnchor?{
        if(n.windowId!=window || n.packageName?.toString()!=pkg || !n.isVisibleToUser || !n.isEnabled ||
            n.isEditable || n.isCheckable || n.isPassword || (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive))return null
        val klass=n.className?.toString().orEmpty()
        val resource=n.viewIdResourceName
        if(AgentScreenPolicy.sensitive(resource.orEmpty()) || AgentScreenPolicy.opaqueSurface(klass,resource.orEmpty()) ||
            n.inputType!=InputType.TYPE_NULL)return null
        val box=android.graphics.Rect().also(n::getBoundsInScreen)
        val rect=DeviceBounds(box.left,box.top,box.right,box.bottom)
        // Do not ask a replacement/recycled widget for labels before verifying its
        // low-level identity and role. A comparison never needs a new field's value.
        if(expected!=null && (klass!=expected.klass || resource!=expected.resource || rect!=expected.box ||
            n.isClickable!=expected.clickable || n.isScrollable!=expected.scrollable ||
            n.isSelected!=expected.selected || n.isFocused!=expected.focused))return null
        val op=n.actionList.singleOrNull{it.id==action} ?: return null
        val labels=listOf(n.hintText,n.contentDescription,n.text).map{safeNativeCaption(it) ?: return null}
        val effect=safeNativeCaption(op.label) ?: return null
        if(action==Info.ACTION_CLICK && !AgentScreenPolicy.compatibleClickEffect(op.label,labels.filter{it.isNotBlank()}))return null
        return ControlAnchor(pkg,window,klass,resource,rect,n.isClickable,n.isScrollable,n.isSelected,n.isFocused,labels,action,effect)
    }
    private fun operation(n: Info, r: DeviceActionRequest, window: Int): NativeOperation {
        if (n.windowId != window || n.packageName?.toString() != r.targetPackage || !n.isEnabled || !n.isVisibleToUser ||
            n.isPassword || (Build.VERSION.SDK_INT >= 34 && n.isAccessibilityDataSensitive))
            return NativeOperation(DeviceStatus.BLOCKED)
        // The tree scan may have taken hundreds of ms. In particular do not
        // use a stale empty snapshot to overwrite text a person just entered.
        // Refresh the exact node first; a replacement, focus/geometry change or
        // newly restricted field fails closed before even comparing text.
        if(r.type==DeviceActionType.TYPE_TEXT || DeviceOwnedSearch.requiresGrant(r.type)){
            val original=editorAnchor(n)
            if(!n.refresh() || !sameEditor(original,editorAnchor(n),r.targetPackage,window))
                return NativeOperation(DeviceStatus.STALE_OBSERVATION)
            if(!n.isEnabled || !n.isEditable || !n.isVisibleToUser || n.isPassword ||
                (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive))
                return NativeOperation(DeviceStatus.BLOCKED)
        }
        val id = when (r.type) {
            DeviceActionType.TAP, DeviceActionType.PLAY_MEDIA, DeviceActionType.PAUSE_MEDIA -> {
                if (!n.isClickable || n.isCheckable || n.isEditable) return NativeOperation(DeviceStatus.BLOCKED)
                Info.ACTION_CLICK
            }
            DeviceActionType.TYPE_TEXT,DeviceActionType.REPLACE_TEXT,DeviceActionType.CLEAR_TEXT -> {
                val fieldType = n.inputType
                val kind = fieldType and InputType.TYPE_MASK_CLASS
                val variant = fieldType and InputType.TYPE_MASK_VARIATION
                // Identifier/hint, never existing field contents, must identify a public search box.
                val id = n.viewIdResourceName.orEmpty().takeIf { it.length <= 340 }?.substringAfterLast('/').orEmpty()
                val hint = n.hintText?.takeIf { it.length in 1..80 }?.toString().orEmpty()
                if (!n.isEditable || !AgentScreenPolicy.searchField(listOf(id, hint)) ||
                    !(fieldType == InputType.TYPE_NULL || kind == InputType.TYPE_CLASS_TEXT &&
                        variant in setOf(InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_FILTER)))
                    return NativeOperation(DeviceStatus.BLOCKED)
                if (DeviceOwnedSearch.edited(r.type)){
                    val previous=r.arguments["previous"] ?: return NativeOperation(DeviceStatus.BLOCKED)
                    if(n.viewIdResourceName!="${r.targetPackage}:id/$id" || !DeviceOwnedSearch.eligibleId(r.targetPackage,id) ||
                        n.isShowingHintText || !exactWords(n.text,previous))return NativeOperation(DeviceStatus.STALE_OBSERVATION)
                }else if (!n.isShowingHintText && !n.text.isNullOrEmpty()) return NativeOperation(DeviceStatus.BLOCKED)
                Info.ACTION_SET_TEXT
            }
            DeviceActionType.SUBMIT_SEARCH -> {
                val previous=r.arguments["previous"] ?: return NativeOperation(DeviceStatus.BLOCKED)
                val fieldId=n.viewIdResourceName.orEmpty().substringAfterLast('/')
                // No global Enter, custom keyboard, arbitrary form action or multiline.
                // Re-read the exact owned value and Android's focused field action.
                if(!n.isEditable || !n.isFocused || !DeviceScreenObservation.singleLineSearchInput(n.inputType) ||
                    n.viewIdResourceName!="${r.targetPackage}:id/$fieldId" || !DeviceOwnedSearch.submitId(r.targetPackage,fieldId) ||
                    !DeviceOwnedSearch.validArguments(r) || n.isShowingHintText || !exactWords(n.text,previous))
                    return NativeOperation(DeviceStatus.STALE_OBSERVATION)
                Info.AccessibilityAction.ACTION_IME_ENTER.id
            }
            DeviceActionType.SCROLL_FORWARD -> Info.ACTION_SCROLL_FORWARD
            DeviceActionType.SCROLL_BACKWARD -> Info.ACTION_SCROLL_BACKWARD
            DeviceActionType.SCROLL_LEFT -> Info.AccessibilityAction.ACTION_SCROLL_LEFT.id
            DeviceActionType.SCROLL_RIGHT -> Info.AccessibilityAction.ACTION_SCROLL_RIGHT.id
            else -> return NativeOperation(DeviceStatus.UNSUPPORTED)
        }
        if (n.actionList.none { it.id == id }) return NativeOperation(DeviceStatus.UNSUPPORTED)
        if(r.type!=DeviceActionType.TYPE_TEXT && !DeviceOwnedSearch.requiresGrant(r.type)){
            val previously=controlAnchor(n,r.targetPackage,window,id)
            if(previously==null || !n.refresh() || !sameControlAnchor(previously,controlAnchor(n,r.targetPackage,window,id,previously),r.targetPackage,window))
                return NativeOperation(DeviceStatus.STALE_OBSERVATION)
        }
        return NativeOperation(send = {
            if(r.type==DeviceActionType.SUBMIT_SEARCH){
                if(!n.isFocused || !DeviceScreenObservation.singleLineSearchInput(n.inputType) ||
                    n.isShowingHintText || !exactWords(n.text,r.arguments["previous"].orEmpty()))false
                else n.performAction(id)
            } else if (DeviceOwnedSearch.edited(r.type)) {
                // A person may change the field between the tree read and the click. Never clear
                // arbitrary prefilled text and never issue a generic enter/submit.
                if(n.isShowingHintText || !exactWords(n.text,r.arguments["previous"].orEmpty()))false
                else n.performAction(id,Bundle().apply{putCharSequence(Info.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,r.arguments["text"].orEmpty())})
            } else if (r.type == DeviceActionType.TYPE_TEXT) n.performAction(id, Bundle().apply {
                putCharSequence(Info.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, r.arguments.getValue("text"))
            }) else n.performAction(id)
        })
    }
}
