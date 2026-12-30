package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import dev.arrow.apk.AgentRuntime.SearchState as EditorState
import org.json.JSONArray
import dev.arrow.apk.AgentScreenPolicy as Policy

/** One visible local session. Screen contents never cross the JS boundary. */
class PhoneAgentService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    // end() cancels the entire action handler. A terminal receipt must still
    // notify Buddy (usually with null); this queue never schedules device input
    // and always rechecks Stop, live owner and final review generation first.
    private val terminalReplies = Handler(Looper.getMainLooper())
    private val menuMemory=DeviceBrain.MenuMemory()
    private val runtimeHints=AgentRuntime.Hints()
    private val destinations=DeviceBrain.Destinations()
    private val destinationMemory=BuddyTaskContext.DestinationMemory()
    // Identity only: never registered with or passed to a network provider.
    private var demonstration:TabDemonstration?=null
    private fun discardDemonstration(){demonstration?.cancel();demonstration=null}
    private val offlineSelection=PhonePlanning.NavigationSelection("On this phone")
    private var journeyReview:NavigationJourney.Review?=null
    private var journey:NavigationJourney?=null
    private var journeyMemoryWriter:Any?=null
    private var navigation: AgentBrain? = null
    private var navigationExchange: NavigationExchange? = null
    private var navigationGoal: String? = null // Only the consented, public destination label.
    private var navigationSelection:PhonePlanning.NavigationSelection?=null
    private var navigationWindow=-1
    private var navigationEpoch=-1L
    @Volatile private var reviewLatency:DeviceActionVerifier.ReviewLatency?=null
    @Volatile private var reviewCounts:ArrowIslandSessions.ReviewCounts?=null
    private var settleLocalTaskMemory:(()->Unit)?=null
    private val navigationProofs get()=reviewCounts?.verified ?: 0
    private var tallyView:TextView?=null
    private var shownRetry:AgentBrain.Retry?=null
    private fun retryNote(retry:AgentBrain.Retry?)=when(retry?.cause){
        AgentBrain.Outcome.STALE_OBSERVATION -> "Last recovery: screen changed"
        AgentBrain.Outcome.TARGET_NOT_FOUND -> "Last recovery: control missing"
        AgentBrain.Outcome.NO_CHANGE -> "Last recovery: no verified change"
        else -> ""
    }.let { if(it.isEmpty()) "" else " · $it (${retry?.count}/2)" }
    private fun publishReviews(c:ArrowIslandSessions.ReviewCounts?) {
        reviewCounts=c
        islandLease?.reviews(c)
        if(c!=null)tallyView?.text=c.summary()+retryNote(shownRetry) else tallyView=null
    }
    private var voiceFinish:((Boolean)->Unit)?=null
    private fun settleVoice(verified:Boolean){
        val callback=voiceFinish
        voiceFinish=null
        callback?.invoke(verified)
    }
    private fun stopNavigation(preserve:NavigationJourney?=null) {
        // Closing an in-flight run is not proof of failure, rollback, or completion.
        // If there is already a terminal receipt the writer rejects this fallback.
        settleLocalTaskMemory?.invoke();settleLocalTaskMemory=null
        journeyReview=null
        if(journey!==preserve){journey?.stop();journey=null;journeyMemoryWriter=null}
        val old = navigation
        navigation = null
        navigationGoal = null; shownRetry=null; publishReviews(null)
        navigationSelection=null; navigationWindow=-1; navigationEpoch=-1L
        navigationExchange?.close()
        navigationExchange = null
        old?.cancel()
        if(preserve==null)settleVoice(false)
    }
    private val deviceEngine by lazy { DeviceEngine(this) }
    private var engineProof:DeviceEngine.Review?=null
    private var engineProofStarted=0L
    private var scrollSearch:DeviceScrollSearch?=null
    private var scrollEpoch=-1L
    private fun stopScrollSearch(){scrollSearch?.cancel();scrollSearch=null;scrollEpoch=-1}
    private var pendingDeviceOffer:DeviceActionRequest?=null
    private var deviceOfferCallback:((DeviceActionResult)->Unit)?=null
    private var deviceOfferDispatched=false
    private var nextProofRead:Runnable?=null
    private var verificationHint:((AccessibilityEvent)->Unit)?=null
    private var reviewWindow:DeviceActionVerifier.ReviewWindow?=null
    private var scrollProofHint:((AccessibilityEvent)->Unit)?=null
    private fun watchScrollProof(enabled:Boolean):Boolean=runCatching {
        val info=serviceInfo ?: return false
        // Never broaden the service's package filter. Opt into scroll events only
        // during one reviewed native action; restoring the mask leaves other flags intact.
        if(enabled && (pkg.isBlank() || info.packageNames?.toList()!=listOf(pkg)))return false
        val old=info.eventTypes
        info.eventTypes=if(enabled)old or AccessibilityEvent.TYPE_VIEW_SCROLLED
            else old and AccessibilityEvent.TYPE_VIEW_SCROLLED.inv()
        if(old!=info.eventTypes)serviceInfo=info
        true
    }.getOrDefault(false)
    private val scrollEvents=DeviceActionVerifier.ScrollEventScope(::watchScrollProof)
    private fun clearProofRead(){
        reviewWindow=null;scrollProofHint=null;scrollEvents.close()
        verificationHint=null
        nextProofRead?.let(main::removeCallbacks)
        nextProofRead=null
    }
    private fun finishDeviceOffer(result:DeviceActionResult){
        clearProofRead()
        val request=pendingDeviceOffer
        reviewLatency?.terminal(deviceOfferDispatched && request!=null && result.sessionId==request.sessionId &&
            result.actionId==request.actionId && result.beforeObservationId==request.observationId &&
            !result.afterObservationId.isNullOrBlank() && result.afterObservationId!=result.beforeObservationId &&
            result.status==DeviceStatus.VERIFIED && result.executed && result.verified &&
            "confirmed_on_second_sample" in result.evidence,now())
        val callback=deviceOfferCallback
        pendingDeviceOffer=null;deviceOfferCallback=null;deviceOfferDispatched=false
        callback?.let{runCatching {it(result)}}
    }
    private fun cancelDeviceOffer(reason:String){
        val request=pendingDeviceOffer ?: return
        deviceEngine.abandon(request)
        finishDeviceOffer(DeviceActionResult(request.sessionId,request.actionId,DeviceStatus.CANCELLED,
            executed=deviceOfferDispatched,beforeObservationId=request.observationId,reason=reason))
    }
    private val wm by lazy { getSystemService(WindowManager::class.java)!! }
    private var panel:LinearLayout?=null
    private var plan:AgentPlan?=null
    private var pkg=""
    private var deadline=0L
    private var arrived=false
    private var generation=0
    private var count=0
    private var detours=0
    private var routeClient:NavigationPlanner?=null
    private val routeHistory=mutableListOf<String>()
    private data class SearchReceipt(val window:Int,val frame:Policy.Box,val time:Long,val epoch:Long)
    private var resultReceipt:SearchReceipt?=null
    private data class SearchHandler(val component:android.content.ComponentName,val uid:Int,val installed:Long,val updated:Long)
    // Resolve only, without launching anything. The existing resolver requires the installed system
    // Maps handler or verified Spotify App Link. A replacement APK invalidates the old edit.
    private fun searchHandler():SearchHandler?=runCatching {
        val app=when(pkg){"com.google.android.apps.maps"->WakeCommand.Target.MAPS;"com.spotify.music"->WakeCommand.Target.SPOTIFY;else->return null}
        val cmd=WakeCommand.search(app,"Arrow") ?: return null
        val component=VoiceLaunchController.buddyIntent(this,cmd)?.component?.takeIf{it.packageName==pkg} ?: return null
        @Suppress("DEPRECATION") val info=packageManager.getPackageInfo(pkg,0)
        SearchHandler(component,info.applicationInfo?.uid ?: return null,info.firstInstallTime,info.lastUpdateTime)
    }.getOrNull()
    private var ownedSearch:DeviceOwnedSearch?=null
    private var ownedHandler:SearchHandler?=null
    private fun forgetOwned(){ownedSearch?.clear();ownedSearch=null;ownedHandler=null}
    private fun rememberEntry(run:AgentPlan,observed:Policy.Page,typedByUs:Boolean=false){
        if(typedByUs && !guideOnly && run.done && run.steps.lastOrNull()?.verb=="type"){
            forgetOwned()
            val handler=searchHandler()
            val receipt=if(handler!=null)DeviceOwnedSearch.verified(deviceEngine.session(),observed,run.steps.last().text,windowRevision,now()) else null
            ownedHandler=handler?.takeIf{receipt!=null}
            ownedSearch=receipt
            if(receipt!=null)main.postDelayed({if(ownedSearch===receipt)forgetOwned()},30_000L)
        }
        if(run.done && run.steps.lastOrNull()?.verb=="type" && pkg in AgentSearchResultCheck.supported &&
            !observed.context.multiWindow)
            resultReceipt=SearchReceipt(observed.window,observed.frame,observed.time,windowRevision)
    }
    private var guideOnly=false
    private var automation:AgentAutomation?=null
    private var waitedAt=-1
    private var keyboardRecoveryAt=-1
    private val marker=PairingOutline(main)
    private fun assistOnly(){
        automation?.stop()
        automation=null
        heading?.text=if(guideOnly)"Arrow • Guide" else "Arrow • Assist"
    }
    private var heading:TextView?=null
    private fun mark(before:Policy.Page,index:Int,id:Int,verb:String){
        markNode(before,before.nodes[before.targets[index].index],id,verb)
    }
    private fun markNode(before:Policy.Page,node:Policy.Node,id:Int,verb:String){
        val display=panel?.display ?: return
        val box=node.box
        val horizontal=node.collection==Policy.CollectionAxis.HORIZONTAL
        val cue=if(horizontal && verb=="forward")"left" else if(horizontal && verb=="backward")"right" else verb
        marker.show(this,display,BluetoothObservationPolicy.Pixels(box.left,box.top,box.right,box.bottom),true,cue,before.window) {
            id==generation && plan!=null && !paused && now()<deadline && allowed() && samePage(before)
        }
    }
    private var paused=false
    private var inFlight=false
    private var windowRevision=0L
    private var navigationCount=0
    private var taskPhase="observing"
    private var pauseButton:Button?=null
    private var islandLease:ArrowIslandSessions.Lease?=null
    private fun registerTask(){
        reviewLatency?.close();reviewLatency=DeviceActionVerifier.ReviewLatency(now())
        islandLease=ArrowIslandSessions.register(ArrowIslandSessions.Source.TASK,
            ArrowIslandSessions.Phase.STARTING,object:ArrowIslandSessions.Controls {
                override fun stop(){end("Stopped")}
                override fun pause(){guard {if(!paused && arrived && panel!=null)togglePause()}}
                override fun resume(){guard {if(paused && panel!=null)togglePause()}}
            },true)
    }
    private fun now()=SystemClock.elapsedRealtime()
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun allowed()=ArrowShortcutOverlayService.allowed(this) && !ArrowShortcutOverlayService.running() &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==false &&
        getSystemService(PowerManager::class.java)?.isInteractive==true

    override fun onServiceConnected(){ live=this }
    private val visualRevision=dev.arrow.phone.ScreenReadRevision()
    // Only armed during an explicit local title comparison. The fence holds no
    // labels, candidate, media identifier or package inventory.
    private class TitleWindowFence
    private var titleFence:TitleWindowFence?=null
    /** Only armed for one visible Buddy memory review. Never reads event text, node
     * descriptions, or captures a screen. Own overlay layout events are harmless
     * only while the same reviewed app/window is still the active application. */
    private data class MemoryWindowReview(val pkg:String,val window:Int,val epoch:Long,val stop:Long,
        val gate:BuddyTaskContext.WindowReviewFence)
    private var memoryReview:MemoryWindowReview?=null
    private var searchLease:SearchWindowLease?=null
    private var searchEpoch=-1L
    private var searchStop=-1L
    // AppSearch may wait at a visible review while normal result polling is paused. Keep a
    // short-lived focus-only observer then too; never change the XML event filter to all apps.
    private val searchFocus=Handler(Looper.getMainLooper())
    private fun releaseSearch(lease:SearchWindowLease?){
        if(lease==null)return
        lease.revoke()
        if(searchLease===lease){searchLease=null;searchFocus.removeCallbacksAndMessages(null)}
    }
    private fun checkSearchFocus(lease:SearchWindowLease,transition:Boolean=false,eventWindow:Int=-1,
                                 source:String?=null):Boolean=runCatching {
        if(!allowed() || !lease.valid(now()) || searchLease!==lease || live!==this ||
            plan!=null || searchEpoch!=readEpoch || searchStop!=ArrowIslandSessions.stopEpoch())return false
        // Inspect window IDs/types only, never unrelated app roots, event text or IME contents.
        val apps=windows.filter{it.type==android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
            it.displayId==android.view.Display.DEFAULT_DISPLAY}
        lease.event(now(),apps.singleOrNull{it.isFocused && it.isActive}?.id,transition,
            apps.any{it.id==eventWindow},eventWindow,source)
    }.getOrDefault(false)
    private fun armSearch(pkg:String,window:Int):SearchWindowLease {
        releaseSearch(searchLease)
        val grant=SearchWindowLease(pkg,window,now());searchLease=grant
        searchEpoch=readEpoch;searchStop=ArrowIslandSessions.stopEpoch()
        fun tick(){
            if(!checkSearchFocus(grant)){releaseSearch(grant);return}
            searchFocus.postDelayed({tick()},200)
        }
        tick()
        return grant
    }
    private var launchWindowRevision=0L
    override fun onAccessibilityEvent(event:AccessibilityEvent?) {
        if(event?.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.packageName?.toString()!=packageName)launchWindowRevision++
        val editing=searchLease
        if(editing!=null && event!=null && (event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED) &&
            !checkSearchFocus(editing,event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                event.windowId,event.packageName?.toString()))releaseSearch(editing)
        if(titleFence!=null&&(event?.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event?.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED))titleFence=null
        val review=memoryReview
        if(review!=null&&event!=null&&(event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED||
                event.eventType==AccessibilityEvent.TYPE_WINDOWS_CHANGED)){
            review.gate.event(now(),buddyForegroundWindow(review.pkg)==review.window,
                event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,event.packageName?.toString()==packageName)
            if(!review.gate.alive(now()))memoryReview=null
        }
        // No tree, text, content descriptions, or event history. Inside an approved
        // one-shot window read, a changed-then-restored screen is still stale.
        if(event==null || plan==null || paused)return
        if(inFlight && event.eventType==AccessibilityEvent.TYPE_VIEW_SCROLLED){scrollProofHint?.invoke(event);return}
        if(inFlight && event.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)verificationHint?.invoke(event)
        val transition=event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if(transition && reviewWindow?.stateEvent(event.packageName?.toString(),event.windowId,event.eventTime,SystemClock.uptimeMillis())==false){
            end("The reviewed window changed. Check the app before any further action");return
        }
        if(transition){windowRevision++;forgetOwned()}
        if(!inFlight && (transition || (event.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                event.packageName?.toString()==pkg)))deviceEngine.invalidateObservation()
        if(!visualRevision.active(generation))return
        if(!transition && event.eventType!=AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)return
        if(!transition && event.packageName?.toString()!=pkg)return
        visualRevision.changed(generation,event.windowId,transition)
    }
    private var readEpoch=0L
    override fun onInterrupt(){ readEpoch++;titleFence=null;memoryReview=null;WakeService.forgetReviewedTitle();end("Interrupted") }
    override fun onUnbind(intent:Intent?):Boolean {
        detach()
        return super.onUnbind(intent)
    }
    override fun onDestroy(){ detach();super.onDestroy() }
    private fun detach(){
        titleFence=null;memoryReview=null;WakeService.forgetReviewedTitle()
        readEpoch++
        end("Service disconnected")
        if(live===this)live=null
    }
    private fun filter(name:String){
        val info=checkNotNull(serviceInfo)
        info.packageNames=arrayOf(name)
        info.eventTypes=info.eventTypes and AccessibilityEvent.TYPE_VIEW_SCROLLED.inv()
        serviceInfo=info
    }
    private fun end(reason:String){
        releaseSearch(searchLease)
        reviewLatency?.close();reviewLatency=null
        clearProofRead()
        forgetOwned();stopScrollSearch()
        discardDemonstration()
        destinations.clear();menuMemory.clear();runtimeHints.clear()
        stopNavigation()
        deviceEngine.stop();engineProof=null
        cancelDeviceOffer("Session stopped. Earlier actions are not undone.")
        if(plan==null)return
        val receipt = if(inFlight) " Result unverified; check the app before trying again." else ""
        report="$reason · $count verified actions, $navigationCount observed navigation changes.$receipt"
        stopTutor();marker.resetMotion();marker.clear();heading=null;assistOnly()
        plan?.let(LearnedRoutes::abandon)
        routeClient?.cancel();routeClient=null;routeHistory.clear()
        resultReceipt=null
        plan=null
        islandLease?.close();islandLease=null
        generation++
        paused=false
        inFlight=false
        pauseButton=null
        main.removeCallbacksAndMessages(null)
        panel?.let { runCatching { wm.removeViewImmediate(it) } }
        panel=null
        pkg=""
        runCatching { filter(packageName) }
    }
    private fun guard(block:()->Unit){
        try {
            if(plan==null)return
            if(now()>=deadline || !allowed())end("Session expired or access lost")
            else block()
        } catch (_:RuntimeException){end("Unable to continue safely")}
    }
    private fun watch() {
        guard {
            // While paused, do not request the accessibility tree, even for a focus check.
            if(paused){main.postDelayed(::watch,400);return@guard}
            val latestRetry=navigation?.lastRetry
            if(latestRetry!=null && latestRetry!=shownRetry){
                shownRetry=latestRetry;publishReviews(reviewCounts)
                if(navigation!=null && !inFlight && pendingDeviceOffer==null)updateTaskPhase("recovering")
            }
            if(navigation?.active()==false) {
                if(inFlight){end("Planner access changed during verification; check the app");return@guard}
                stopNavigation()
                cancelDeviceOffer("Planner access changed")
                discover("Planner access changed; review a new goal. ")
            }
            val activeRoot=AgentScreen.focused(this,pkg)
            if(reviewWindow?.foreground(activeRoot?.windowId)==false){
                end("The reviewed window lost focus. Check the app before any further action");return@guard
            }
            if(activeRoot==null){
                if(arrived || deadline-now()<170000){ end("Selected app unavailable");return@guard }
            } else if(!arrived){
                arrived=true
                createPanel()
                discover()
            }
            if(plan!=null)main.postDelayed(::watch,400)
        }
    }

    private lateinit var body:LinearLayout
    private fun createPanel(){
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(10),dp(6),dp(10),dp(8))
            background=GradientDrawable().apply{setColor(0xff131827.toInt());cornerRadius=dp(18).toFloat()}
            filterTouchesWhenObscured=true
        }
        val params=WindowManager.LayoutParams(minOf(dp(334),resources.displayMetrics.widthPixels),-2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT)
        params.gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y=dp(6)
        heading=TextView(this).apply {
            text=if(automation!=null)"Arrow • Auto" else if(guideOnly)"Arrow • Guide" else "Arrow • Assist"
            setTextColor(Color.WHITE)
        }
        root.addView(heading)
        val header=LinearLayout(this)
        fun slot()=LinearLayout.LayoutParams(0,-2,1f)
        header.addView(button("Move"){
            params.gravity=(if(params.gravity and Gravity.TOP == Gravity.TOP)Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            wm.updateViewLayout(root,params)
        },slot())
        pauseButton=button("Pause"){togglePause()}
        header.addView(pauseButton,slot())
        header.addView(button("Stop"){ArrowIslandSessions.stopAll()},slot())
        root.addView(header)
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(ScrollView(this).apply{addView(body)},-1,minOf(dp(174),resources.displayMetrics.heightPixels/3))
        wm.addView(root,params)
        panel=root
    }
    private fun togglePause(){
        val run=plan ?: return
        if(paused){
            if(AgentScreen.focused(this,pkg)==null){end("Selected app unavailable");return}
            paused=false
            pauseButton?.text="Pause"
            discover("Resumed from a fresh observation. ")
        }else{
            if(inFlight){end("Stopped during verification; check the app before retrying");return}
            run.cancelReview()
            forgetOwned();stopScrollSearch()
            discardDemonstration()
            destinations.clear();menuMemory.clear();runtimeHints.clear()
            stopNavigation()
            cancelDeviceOffer("Paused before further action")
            deviceEngine.invalidateObservation()
            resultReceipt=null
            assistOnly()
            stopTutor();marker.resetMotion()
            paused=true
            pauseButton?.text="Resume"
            page("Paused. No controls are read and no actions can run. Resume to rescan. Auto stays off.")
        }
    }
    private fun button(label:String,click:()->Unit)=Button(this).apply {
        text=label;isAllCaps=false;minHeight=dp(48);filterTouchesWhenObscured=true
        setTextColor(if(label=="Stop")0xffffafa8.toInt() else 0xff94e5ff.toInt())
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { guard(click) }
    }
    private fun updateTaskPhase(value:String){
        taskPhase=value
        islandLease?.update(when(value){
            "observing" -> ArrowIslandSessions.Phase.READING_SCREEN
            "planning" -> ArrowIslandSessions.Phase.PLANNING
            "executing" -> ArrowIslandSessions.Phase.EXECUTING
            "verifying" -> ArrowIslandSessions.Phase.VERIFYING
            "recovering" -> ArrowIslandSessions.Phase.RECOVERING
            "paused" -> ArrowIslandSessions.Phase.PAUSED
            "complete" -> ArrowIslandSessions.Phase.COMPLETE
            else -> ArrowIslandSessions.Phase.WAITING_CONFIRMATION
        })
    }
    private fun page(note:String,phase:ArrowIslandSessions.Phase=ArrowIslandSessions.Phase.WAITING_CONFIRMATION,
                     activeReceipt:Boolean=false, carryVoiceFrom:Int?=null):Int {
        // Only the successful local lookup -> exact ordered plan review may
        // advance its current live listener. Change, denial, timeout or any
        // unrelated card still revoke it; this is not an action approval.
        if(navigation==null && (carryVoiceFrom==null || carryVoiceFrom!=generation))settleVoice(false)
        val run=checkNotNull(plan)
        journeyReview=null
        updateTaskPhase(when {
            paused -> "paused"
            run.done && !activeReceipt -> "complete"
            phase==ArrowIslandSessions.Phase.READING_SCREEN -> "observing"
            phase==ArrowIslandSessions.Phase.PLANNING -> "planning"
            phase==ArrowIslandSessions.Phase.VERIFYING -> "verifying"
            phase==ArrowIslandSessions.Phase.EXECUTING -> "executing"
            else -> "confirming"
        })
        val title=when {
            paused -> "Paused"
            run.done && !activeReceipt -> "Complete"
            activeReceipt -> "Review"
            run.current==null -> "Discover"
            else -> "Step "+(run.index+1)+"/"+run.steps.size
        }
        tutorVoice?.close();tutorVoice=null
        routeClient?.cancel()
        marker.clear()
        body.removeAllViews()
        (body.parent as ScrollView).scrollTo(0,0)
        body.addView(TextView(this).apply {
            text="$title · $pkg\n$note";textSize=14f;setTextColor(Color.WHITE)
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        tallyView=null
        reviewCounts?.let { counts ->
            tallyView=TextView(this).apply {
                text=counts.summary()+retryNote(shownRetry);textSize=12f;setTextColor(Color.WHITE)
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
                body.addView(this)
            }
        }
        return ++generation
    }
    private fun option(label:String,block:()->Unit){
        val id=generation
        body.addView(button(label){if(id==generation)block()},-1,-2)
    }
    private fun describe(step:AgentStep)=when(step.verb){
        "tap" -> "Tap “"+step.label+"”"
        "type" -> "Enter “"+step.text+"” in Search"
        else -> "Scroll "+step.verb
    }
    private var tutoring=false
    private var spokenHints=false
    private var tutorVoice:AgentTutorVoice?=null
    private fun stopTutor(){
        tutoring=false
        spokenHints=false
        tutorVoice?.close()
        tutorVoice=null
    }

    /** Visible Guide-only session; all updates stay on the device. A page change invalidates
     * old buttons; re-scan on every selection even between scheduled observations. */
    private fun exploreControls(){
        val run=plan ?: return
        if(!guideOnly || paused)return
        stopTutor();run.cancelReview()
        fun scope()=plan===run && guideOnly && !paused && now()<deadline && allowed()
        // Guide-only reads never inspect the contents of editable fields.
        fun read()=AgentScreen.scan({AgentScreen.focused(this,pkg)},pkg,
            {AgentScreen.windowContext(this,pkg)},guideActive={scope()})
        val first=read()
        if(first==null || !AgentTutor.supported(first)){discover("Guide unavailable on this screen. ");return}
        val tour=AgentControlTour(first,now())
        var view=tour.read(first,now()) ?: return
        var selection:AgentControlTour.Control?=null
        var id=-1
        fun current()=plan===run && guideOnly && !paused && id==generation
        fun leave(){tour.stop();discover("Control tour ended. ")}
        fun draw(note:String){
            val choice=selection
            id=page(note + (choice?.let { tour.explanation(it) } ?:
                "Explore controls locally for up to 45 seconds. Choose a control to locate and explain it.")+
                (if(view.keyboard)" Keyboard visible." else ""),ArrowIslandSessions.Phase.READING_SCREEN)
            fun inspect(c:AgentControlTour.Control, language:String?=null){
                if(!current())return
                if(!tour.active(now())){leave();return}
                val fresh=read()
                val seen=tour.read(fresh,now())
                if(fresh==null || seen==null){leave();return}
                if(seen!=view || seen.controls.count { it==c }!=1){
                    view=seen;selection=null;draw("Screen changed; choose again. ");return
                }
                val target=fresh.targets.indexOfFirst { it.label==c.label && c.verb in it.verbs &&
                    fresh.nodes[it.index].box==c.box }
                if(target<0){leave();return}
                selection=c
                draw("")
                val overlay=panel?.display
                val marked=id
                if(overlay!=null){
                    val outline=BluetoothObservationPolicy.Pixels(c.box.left,c.box.top,c.box.right,c.box.bottom)
                    val cue=if(c.axis==Policy.CollectionAxis.HORIZONTAL && c.verb=="forward")"left"
                        else if(c.axis==Policy.CollectionAxis.HORIZONTAL && c.verb=="backward")"right" else c.verb
                    marker.show(this,overlay,outline,true,cue,fresh.window){
                        current() && id==marked && tour.active(now()) && scope() && read()?.let{check->
                            check.window==fresh.window && check.frame==fresh.frame && check.context==fresh.context &&
                                check.nodes==fresh.nodes
                        }==true
                    }
                }
                if(language!=null){
                    val captured=id
                    tutorVoice=AgentTutorVoice(main).also { v ->
                        v.speak(this,tour.explanation(c,language),language,{current() && id==captured}){
                            if(current() && id==captured)draw("Offline voice unavailable. ")
                        }
                    }
                }
            }
            if(choice==null){
                if(view.controls.isEmpty())body.addView(TextView(this).apply {
                    text="No unambiguous supported controls visible.";setTextColor(Color.WHITE)
                })
                view.controls.forEach { c -> option("Explain: "+c.label){inspect(c)} }
            }else{
                option("Point it out again"){inspect(choice)}
                option("Listen in English"){inspect(choice,"en")}
                option("हिंदी में सुनें"){inspect(choice,"hi")}
                option("Other controls"){selection=null;draw("")}
            }
            option("End control tour"){leave()}
        }
        draw("")
        fun poll(){
            if(!current())return
            guard {
                if(!tour.active(now())){leave();return@guard}
                val seen=tour.read(read(),now())
                if(seen==null){leave();return@guard}
                if(seen!=view){
                    view=seen;selection=null;draw("Screen changed. ")
                }
                main.postDelayed({poll()},tour.nextPollMs)
            }
        }
        main.postDelayed({poll()},tour.nextPollMs)
    }

    private fun liveHint(before:Policy.Page,proposal:AgentPlanner.Proposal){
        val run=plan ?: return
        if(!guideOnly || !tutoring || paused || !AgentTutor.supported(before) ||
            !samePage(before) || !run.select(before,proposal,detours)){
            stopTutor()
            discover("Tutor stopped. Review the current screen. ")
            return
        }
        val step=proposal.step
        val watcher=AgentTutor(before,proposal,run.current,run.steps.getOrNull(run.index+1))
        val hint=AgentTutor.hint(before,proposal)
        val id=page("Live tutor · "+describe(step)+". "+hint+" Watching for your action for 25 seconds.",ArrowIslandSessions.Phase.READING_SCREEN)
        val current={plan===run && id==generation && guideOnly && tutoring && !paused}
        mark(before,proposal.index,id,step.verb)
        option("Switch to Assist"){
            stopTutor()
            guideOnly=false
            assistOnly()
            discover("Assist enabled. Review each step before Arrow acts. ")
        }
        val feedback=TextView(this).apply {
            setTextColor(Color.WHITE)
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(feedback)
        option("Why this step?"){
            feedback.text=when {
                !proposal.advances -> "This brings the requested control into view. The original step stays pending."
                step.verb=="type" -> "The search field needs the exact words from your plan. I check the match locally."
                step.verb=="tap" -> "This opens or selects the requested control. I check the resulting screen before continuing."
                else -> "Scrolling reveals more of the list. I check whether its contents moved."
            }
        }
        option("What comes next?"){
            feedback.text=run.steps.getOrNull(run.index+(if(proposal.advances)1 else 0))?.let {
                when(it.verb){
                    "type" -> "Next, enter your planned search words."
                    "tap" -> "Next, look for the planned button. I’ll highlight it when available."
                    else -> "Next, scroll through the list."
                }
            } ?: "This is the final step. Check the result in the app."
        }
        option("End live hints"){stopTutor();discover()}
        if(spokenHints){
            tutorVoice=AgentTutorVoice(main).also{voice->
                voice.speak(this,hint,"en",current){
                    spokenHints=false
                    body.addView(TextView(this).apply{text="Offline voice unavailable. Continuing visually.";setTextColor(Color.WHITE)})
                }
            }
        }
        fun tick(){
            if(!current())return
            guard {
                val fresh=AgentScreen.scan(this,pkg)
                when(val result=watcher.sample(fresh,now())){
                    AgentTutor.Result.CORRECT_SEARCH -> {
                        val message="Search text differs. Edit it to match the planned words. I’ll check again."
                        if(feedback.text.toString()!=message)feedback.text=message
                        main.postDelayed({tick()},500)
                    }
                    AgentTutor.Result.WAIT -> main.postDelayed({tick()},500)
                    AgentTutor.Result.CLOSED,AgentTutor.Result.CHECK_DESTINATION -> {
                        stopTutor()
                        discover("Could not confirm your action. Check the destination first. ")
                    }
                    else -> {
                        if(!run.consume(run.review(now()),now())){
                            stopTutor();discover("Review needed. ");return@guard
                        }
                        if(result==AgentTutor.Result.NEXT_VISIBLE){
                            navigationCount++;run.markNavigationOnlyGoal()
                        } else count++
                        run.observe(true,proposal.advances)
                        detours=if(proposal.advances)0 else detours+1
                        discover("Your step was observed. ")
                    }
                }
            }
        }
        main.postDelayed({tick()},500)
    }

    private fun discover(note:String="",replanFrom:Policy.Page?=null,locator:AgentBuddyScreen.Question?=null){
        val run=plan ?: return
        run.cancelReview()
        scrollSearch?.let { seek -> if(seek.current(now()) && !paused && windowRevision==scrollEpoch){runScrollSearch(seek);return}
            stopScrollSearch()
        }
        if(demonstration!=null){showDemonstration();return}
        if (navigation != null) {
            val state=navigation?.progress()
            val budget=state?.let { " · ${it.remainingActions} proposals left" }.orEmpty()
            page((journey?.let { it.progress+". " } ?: "")+"${navigationGoal ?: "Selected goal"} · $navigationProofs verified steps$budget. Checking the next step. Each tap or scroll needs approval.",
                ArrowIslandSessions.Phase.PLANNING)
            if(navigationProofs==0 && navigationSelection!==offlineSelection)option("Replace goal before its first review"){
                val old=navigationGoal
                if(old!=null && navigation?.mayReplace()==true) {
                    page("Replace $old in $pkg? Choose a different goal. It will need fresh consent.")
                    DeviceBrain.goals.filter { it!=old }.forEach { next -> option("Replace with $next") {
                        if(!replaceChoosingNavigation(next) && pendingDeviceOffer==null && !inFlight)
                            discover("Goal cannot be replaced now. ")
                    } }
                    option("Keep current goal"){discover()}
                } else if(pendingDeviceOffer==null && !inFlight) discover("Replacement is available only during the first planning request. ")
            }
            option("Cancel navigation"){stopNavigation();discover()}
            return
        }
        updateTaskPhase("observing")
        if(run.done){
            stopTutor()
            val saved=LearnedRoutes.record(this,pkg,run)
            page(note+"$count verified actions and $navigationCount observed navigation changes. Check the app for the final result. Tap Stop to close." + if(saved)" Learned the verified sequence without storing your words." else "")
            if(ownedSearch!=null && !guideOnly){
                option("Review clearing my last search"){
                    if(!reviewOwnedEdit(""))discover("That search field could not be verified. No edit made. ")
                }
                option("Review submitting my last search"){
                    if(!reviewOwnedEdit(submit=true))
                        discover("No supported native Enter on the previously verified search. Submit manually. No action sent. ")
                }
            }
            resultReceipt?.let { receipt ->
                if(now()-receipt.time in 0L..12_000L && windowRevision==receipt.epoch){
                    option("Check if a visible result contains my search words (local, 4 seconds)"){
                        resultReceipt=null
                        if(now()-receipt.time !in 0L..12_000L || windowRevision!=receipt.epoch){
                            page("The result-check window expired. No screen was read.");return@option
                        }
                        checkVisibleResult(run,receipt)
                    }
                }
            }
            val shape = run.verifiedShortcutShape()
            val app = pkg
            if(shape != null && app in shortcutApps) option("Save verified search pattern only"){
                guard {
                    if(plan!==run || paused || pkg!=app || AgentScreen.focused(this,app)==null)return@guard
                    val version = appVersion(this,app) ?: return@guard
                    if(shortcutPrefs(this).edit().putString(app,"$version:${System.currentTimeMillis()}:$shape").commit()){
                        page("Search pattern saved on this phone. Search words were not stored. Return to Arrow to review it.")
                    }else page("Could not save the search pattern.")
                }
            }
            return
        }
        if(run.budgetExhausted){page("Session action limit reached. Stop and review a shorter task.");return}
        val p=AgentScreen.scan(this,pkg)
        if(p==null){
            stopTutor()
            assistOnly()
            page("Screen unavailable or protected. Navigate manually or stop.")
            option("Rescan after I navigate"){discover()}
        } else {
            if(p.context.multiWindow || p.nodes.any{it.kind==Policy.Role.DIALOG}){
                assistOnly();stopTutor();page("Another window or dialog is present. Handle it yourself before rescanning.")
                option("Rescan"){discover()};return
            }
            if(AgentActionProof.loading(p)){
                assistOnly();stopTutor()
                page("The selected app is showing a loading indicator. No action will be sent.")
                option("Wait for loading to clear (5 seconds)"){waitForLoading(run,p)}
                option("Rescan"){discover()};return
            }
            val step=run.current
            if(step==null){
                page(note+p.compactSummary()+if(p.targets.isEmpty())". No safe actionable controls are exposed here." else ". Choose a control for review. Search entry needs a plan.")
                if(locatorReady())option("Guide me · no actions"){showScopeChoices(p)}
                if(locator!=null && Build.VERSION.SDK_INT>=34){
                    AgentBuddyScreen.fallback(p,locator)?.let { name ->
                        option("Locate $name locally"){showLocator(locator)}
                    }
                }
                if (canNavigate()) {
                    if(p.context.keyboardVisible && p.nodes.count { it.edit }==1 &&
                        p.nodes.any {it.enabled && !it.unsafe && it.kind==Policy.Role.SEARCH_FIELD})
                        option("Review hiding the search keyboard"){reviewKeyboardRecovery(run,null,p)}
                    fun chooseDestination(local:Boolean) {
                        page(if(local)"Choose a destination. Navigation stays on this phone."
                            else "Choose a destination in this app.")
                        DeviceBrain.goals.forEach { destination ->
                            option(destination) { previewNavigation(destination,local=local) }
                        }
                        if(local)option("Choose a tab sequence"){ chooseJourney(emptyList()) }
                        option("Cancel"){discover()}
                    }
                    if(LearnedRoutes.tabPermit(this,pkg)!=null)option("Teach a tab workflow") { previewDemonstration() }
                    option("Find a control on this phone") { chooseDestination(true) }
                    if(PhonePlanning.selection()!=null)option("AI navigation") { chooseDestination(false) }
                }
                p.targets.forEachIndexed { index,t ->
                    for(verb in t.verbs)if(verb!="type"){
                        val command=AgentStep(verb,if(verb=="tap")t.label else "","")
                        option(describe(command)){review(p,index,command)}
                    }
                }
            } else {
                val decision=run.evaluate(p,detours)
                val suggestion=decision.suggestion
                if(tutoring){
                    if(guideOnly && suggestion!=null && !run.alreadyMet(p)){
                        liveHint(p,suggestion);return
                    }
                    stopTutor()
                }
                val auto=automation
                if(auto!=null && auto.canReuse(p)){
                    val revision=windowRevision
                    val token=page("Already entered. Checking the same search field again without typing.")
                    option("Switch to Assist"){assistOnly();discover()}
                    main.postDelayed({guard {
                        if(token!=generation || plan!==run || paused || automation!==auto)return@guard
                        val fresh=AgentScreen.scan(this,pkg)
                        if(revision==windowRevision && fresh!=null && auto.canReuse(fresh) && run.verifyExisting(p,fresh)){
                            rememberEntry(run,fresh)
                            detours=0
                            routeHistory.clear()
                            discover("Existing entry verified without typing. ")
                        }else{
                            assistOnly()
                            discover("Search changed. Auto stopped. ")
                        }
                    }},600)
                    return
                }
                if(auto!=null && suggestion!=null && auto.candidate(p,detours)==suggestion){
                    if(run.select(p,suggestion,detours)){
                        review(p,suggestion.index,suggestion.step,suggestion.advances,auto)
                        return
                    }
                }
                if(auto!=null && decision.block==AgentPlan.Block.NEEDS_NAVIGATION &&
                    !run.alreadyMet(p) && !p.context.multiWindow && waitedAt!=run.index){
                    waitedAt=run.index
                    waitForControl(p,step)
                    return
                }
                // A manual intervention, ambiguous result or scope change ends the grant.
                assistOnly()
                if(run.alreadyMet(p)){
                    page(note+"The unique Search field already contains the requested words. Verify the current field instead of typing again.")
                    option("Verify existing search entry"){
                        val after=AgentScreen.scan(this,pkg)
                        if(after!=null && run.verifyExisting(p,after)){rememberEntry(run,after);detours=0;discover("Existing search entry verified; no input was sent. ")}
                        else discover("Could not confirm the same field. ")
                    }
                }else if(suggestion!=null){
                    val reason=if(suggestion.advances)"" else "To reach "+describe(step)+", first try this on the current screen. "
                    page(note+reason+describe(suggestion.step))
                    if(guideOnly && AgentTutor.supported(p)){
                        option("Start live tutor"){tutoring=true;spokenHints=false;liveHint(p,suggestion)}
                        option("Tutor with offline spoken hints"){tutoring=true;spokenHints=true;liveHint(p,suggestion)}
                    }
                    option(if(suggestion.advances)"Review step" else "Review suggested navigation"){
                        if(run.select(p,suggestion,detours))review(p,suggestion.index,suggestion.step,suggestion.advances)
                        else discover("Proposal no longer available. ")
                    }
                }else{
                    val icon=if(decision.block==AgentPlan.Block.NEEDS_NAVIGATION)AgentPlanner.searchIcon(p,step) else null
                    if(icon==null)page(note+decision.notice+" Goal: "+describe(step))
                    else {
                        val hint=page("Possible Search icon from the app’s control ID. Check it yourself, then rescan. Arrow will not tap it.")
                        markNode(p,icon,hint,"tap")
                    }
                    updateTaskPhase("recovering")
                }
                // If an IME obscures a planned control, offer one separately reviewed
                // dismissal. This is not a general Back action, and never completes the goal.
                if (!guideOnly && decision.block==AgentPlan.Block.NEEDS_NAVIGATION &&
                    suggestion==null && keyboardRecoveryAt!=run.index && step.verb=="tap" &&
                    p.context.keyboardVisible && p.nodes.count{it.edit}==1 &&
                    p.nodes.any{it.kind==Policy.Role.SEARCH_FIELD && it.enabled && !it.unsafe}) {
                    option("Review hiding the search keyboard") { reviewKeyboardRecovery(run,step,p) }
                }
                if(!guideOnly && suggestion==null && decision.block==AgentPlan.Block.NEEDS_NAVIGATION && step.verb=="tap" &&
                    !p.context.keyboardVisible && p.nodes.any{it.scrollable}){
                    DevicePublicNavigation.goal(step.label)?.let { public ->
                        option("Look for $public further down the list"){
                            previewScrollSearch(DeviceScrollSearch.Goal(public,DeviceActionType.SCROLL_FORWARD))
                        }
                    }
                }
                val client=routeClient
                if(client!=null && client.remaining>0 && !guideOnly &&
                    (decision.block==AgentPlan.Block.NEEDS_NAVIGATION || suggestion?.advances==false)){
                    AgentRoute.build(p,step,detours,routeHistory)?.let { route ->
                        if(replanFrom!=null && decision.block==AgentPlan.Block.NEEDS_NAVIGATION &&
                            route.canContinue(replanFrom,p,routeHistory,detours)){
                            requestRoute(client,route,p,run,true)
                            return
                        }
                        option("Preview AI navigation"){requestRoute(client,route,p,run)}
                    }
                }
                if(suggestion?.advances!=true && !run.alreadyMet(p))
                    option("Wait up to 8s for the control"){waitForControl(p,step)}
                if(step.verb=="tap" && suggestion?.advances!=true && Build.VERSION.SDK_INT>=34){
                    option("Find text visually"){confirmVision(p,step.label)}
                }
            }
        }
        if(guideOnly && p!=null && AgentTutor.supported(p)){
            option("Explore visible controls locally"){exploreControls()}
        }
        option("Rescan"){discover()}
    }

    private fun requestRoute(client:NavigationPlanner,route:AgentRoute,before:Policy.Page,run:AgentPlan,followUp:Boolean=false){
        val revision=windowRevision
        fun valid()=plan===run && !paused && !guideOnly && client===routeClient &&
            revision==windowRevision && samePage(before)
        fun send(){
            if(!valid()){discover("Screen changed. ");return}
            val pending=page("Planning step ${detours+1} of up to 3. No tap has been sent.")
            option("Cancel request"){discover()}
            main.postDelayed({if(generation==pending)guard{discover("Planner timeout. ")}},12000)
            client.ask(route){choice->
                if(generation!=pending)return@ask
                guard {
                    if(!valid()){discover("Screen changed. ");return@guard}
                    if(choice==null){discover(client.lastIssue?.panelText ?: "No current suggestion. ");return@guard}
                    page("Suggested detour: "+describe(choice.step)+". Check the app before proceeding.")
                    option("Review AI suggestion"){
                        if(!valid())discover("Target changed. ")
                        else review(before,choice.index,choice.step,false,aiDetour=true)
                    }
                    option("Dismiss suggestion"){discover()}
                }
            }
        }
        if(followUp && !client.previewEveryRequest){send();return}
        val preview=page("Send this navigation request to "+client.provider+" via "+client.endpoint+"?\n"+route.prompt)
        option("Send once"){send()}
        option("Cancel"){discover()}
        main.postDelayed({if(generation==preview)guard{discover("Request expired. ")}},12000)
    }

    private fun waitForLoading(run:AgentPlan,before:Policy.Page){
        if(paused || plan!==run || !allowed())return
        val source=AgentScreen.scan({AgentScreen.focused(this,pkg)},pkg,
            {AgentScreen.windowContext(this,pkg)},guideActive={plan===run && !paused && allowed() && now()<deadline})
        if(source==null || source.window!=before.window || source.frame!=before.frame || source.context!=before.context ||
            source.nodes.any{it.kind==Policy.Role.DIALOG} || !AgentActionProof.loading(source)){
            discover("Loading status changed. ");return
        }
        val wait=AgentLoadingWait(source,now())
        val id=page("Waiting locally for a stable screen. Nothing is tapped or sent.",ArrowIslandSessions.Phase.READING_SCREEN)
        fun current()=id==generation && !paused && plan===run && now()<deadline && allowed()
        option("Cancel wait"){discover("Read-only wait cancelled. ")}
        fun poll(){
            if(!current())return
            guard {
                // Reading only structure: no editable values, screenshot, provider or retained nodes.
                val fresh=AgentScreen.scan({AgentScreen.focused(this,pkg)},pkg,
                    {AgentScreen.windowContext(this,pkg)},guideActive={current()})
                when(wait.sample(fresh,now())){
                    AgentLoadingWait.Result.WAIT -> main.postDelayed({poll()},500)
                    AgentLoadingWait.Result.CLEARED -> discover("Loading indicator cleared. Review the next action. ")
                    AgentLoadingWait.Result.STOP -> {
                        page("The screen changed or loading did not clear in time. No action was sent.")
                        option("Rescan"){discover()}
                    }
                }
            }
        }
        main.postDelayed({poll()},250)
    }

    private fun waitForControl(before:Policy.Page,step:AgentStep){
        val run=plan ?: return
        if(paused || run.current!=step)return
        val start=now()
        val initial=AgentScreen.scan(this,pkg)
        if(initial==null || before.pkg!=initial.pkg || before.window!=initial.window || before.frame!=initial.frame){
            assistOnly();discover("Selected window changed. ");return
        }
        val watch=AgentReadWait(initial,step,start)
        val message=if(automation!=null)"Auto is waiting up to 8 seconds for the reviewed control. If found, a new countdown starts. Stop or pause anytime."
            else "Watching locally for the control for up to 8 seconds. No action, screenshot, or upload. Stop or Pause at any time."
        val id=page(message,
            ArrowIslandSessions.Phase.READING_SCREEN)
        option("Cancel wait"){assistOnly();discover("Read-only wait canceled. ")}
        fun poll(){
            if(id!=generation || paused || plan!==run || run.current!=step)return
            guard {
                val nowAt=now()
                val state=if(nowAt-start>=8000L)AgentReadWait.Result.CLOSED
                    else watch.next(AgentScreen.scan(this,pkg),now())
                when(state){
                    AgentReadWait.Result.FOUND->discover("Control verified in two fresh scans. No action was sent. ")
                    AgentReadWait.Result.WAITING->main.postDelayed({poll()},750L)
                    AgentReadWait.Result.CLOSED->{
                        assistOnly()
                        page("Wait ended; no control verified. Nothing was sent.")
                        option("Rescan"){discover()}
                    }
                }
            }
        }
        main.postDelayed({poll()},100L)
    }

    private fun locatorReady() = assistDiscoveryActive() && !inFlight && navigation==null && scrollSearch==null &&
        pendingDeviceOffer==null && !visualRevision.active(generation)

    // Buddy locator questions use the Guide scanner even inside an Assist session.
    // In particular, freshness checks for a mark must not inspect a search field's
    // underlying value. Recheck the full scope at the boundaries of every fresh read.
    private fun locatorPage():Policy.Page? {
        val owner=plan ?: return null
        val selected=pkg
        fun lease()=plan===owner && pkg==selected && !paused && now()<deadline &&
            !inFlight && navigation==null && pendingDeviceOffer==null
        if(!lease() || !assistDiscoveryActive())return null
        val p=AgentScreen.scan({AgentScreen.focused(this,selected)},selected,
            {AgentScreen.windowContext(this,selected)?.takeUnless { it.multiWindow || it.keyboardVisible }},
            guideActive=::lease)
        return p?.takeIf{lease() && assistDiscoveryActive()}
    }
    private fun sameLocatorPage(before:Policy.Page):Boolean {
        val fresh=locatorPage() ?: return false
        return before.pkg==fresh.pkg && before.window==fresh.window && before.context==fresh.context &&
            before.frame==fresh.frame && before.nodes==fresh.nodes && fresh.time-before.time in 0L..11999L
    }

    private fun showScopeChoices(before:Policy.Page){
        val epoch=windowRevision
        fun current()=locatorReady() && windowRevision==epoch
        val nowPage=if(current())locatorPage() else null
        if(nowPage==null || nowPage.window!=before.window || nowPage.frame!=before.frame || nowPage.context!=before.context){
            page("Window or display changed. No controls read for guidance.");option("Review current screen"){discover()};return
        }
        val choices=DeviceVoiceLaunch.guideChoices(nowPage)
        page(if(choices.isEmpty())"No unique supported public control here. Navigate manually; ask again on a public app page."
            else "Which control should I point to? You do the tapping. No screenshot or network request.")
        for(name in choices)option("Point to $name"){
            if(!current()) {discover("Window changed. Review the controls again. ");return@option}
            val p=locatorPage() ?: run {discover("The current screen could not be read safely. ");return@option}
            val question=DeviceVoiceLaunch.guideQuestion(p,name)
            if(p.window!=nowPage.window || p.context!=nowPage.context || p.frame!=nowPage.frame || question==null){
                discover("That control is no longer uniquely visible. ");return@option
            }
            showLocator(question,semanticOnly=true)
        }
        option("Return to reviewed controls"){discover()}
    }
    private fun showLocator(question:AgentBuddyScreen.Question,semanticOnly:Boolean=false){
        if(!locatorReady())return
        val p=locatorPage() ?: run {
            page("Screen unavailable or protected. No mark shown.")
            option("Rescan"){showLocator(question)}
            return
        }
        val answer=AgentBuddyScreen.answer(p,question)
        if(!semanticOnly && Build.VERSION.SDK_INT>=34 && answer?.missing==true){
            AgentBuddyScreen.fallback(p,question)?.let { confirmVision(p,it,question.shape,::sameLocatorPage);return }
        }
        val id=page(answer?.text ?: "Screen unavailable or protected.")
        val box=answer?.box
        val display=panel?.display
        if(box!=null && display!=null){
            marker.show(this,display,BluetoothObservationPolicy.Pixels(box.left,box.top,box.right,box.bottom),
                true,windowId=p.window,shape=question.shape){
                id==generation && locatorReady() && sameLocatorPage(p)
            }
        }
        option("Rescan"){discover()}
    }

    private fun confirmVision(before:Policy.Page,query:String,shape:InkShape?=null,
                              pageStillCurrent:(Policy.Page)->Boolean=::samePage){
        val observation=DeviceScreenObservation.fromPage(before)
        val scope=deviceEngine.session()
        if(observation==null || scope==null){page("Local visual context unavailable on this screen.");option("Rescan"){discover()};return}
        val id=page("Read one image of this app window to locate “"+query+"”? Check for private content first. Local text, icon and button-color checks. No save, upload or tap.")
        option("Read this window once"){
            if(Build.VERSION.SDK_INT<34 || !pageStillCurrent(before)){discover("Screen changed. ");return@option}
            val requestGeneration=page("Checking the reviewed window on this phone…",ArrowIslandSessions.Phase.READING_SCREEN)
            visualRevision.begin(requestGeneration,before.window)
            val request=DeviceVisualRequest(scope,observation.id,pkg)
            fun stillCurrent()=generation==requestGeneration && visualRevision.fresh(requestGeneration) &&
                !paused && allowed() && now()<deadline && pageStillCurrent(before)
            fun finish(result:DeviceVisualResult){
                if(generation!=requestGeneration)return
                guard {
                    val fresh=stillCurrent()
                    val candidate=result.candidates.singleOrNull()?.takeIf {
                        result.status==DeviceStatus.VERIFIED && result.observationId==observation.id &&
                            it.source=="local_visual_guide" && !it.enabled && it.actions.isEmpty() &&
                            it.packageName==pkg && it.windowId==before.window
                    }
                    val markerId=page(if(!fresh)"Screen changed. Result discarded."
                        else if(candidate!=null)result.reason+" If you confirm it visually, perform the step yourself and rescan."
                        else result.reason)
                    if(fresh && candidate!=null){
                        val display=panel?.display
                        val box=candidate.bounds
                        val frame=before.frame
                        if(display!=null && box.valid && box.left>=frame.left && box.top>=frame.top &&
                            box.right<=frame.right && box.bottom<=frame.bottom){
                            visualRevision.begin(markerId,before.window)
                            marker.show(this,display,BluetoothObservationPolicy.Pixels(box.left,box.top,box.right,box.bottom),true,windowId=before.window,shape=shape){
                                markerId==generation && visualRevision.fresh(markerId) && !paused && allowed() && now()<deadline && pageStillCurrent(before)
                            }
                        }
                    }
                    option("Rescan"){discover()}
                }
            }
            option("Cancel visual lookup"){discover()}
            main.postDelayed({finish(DeviceVisualResult(DeviceStatus.TIMEOUT,observation.id,"Visual lookup timed out."))},10000)
            deviceEngine.captureVisualContext(request,observation,query,::stillCurrent,::finish)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard {discover("Visual approval expired. ")}},12000)
    }

    private fun samePage(before:Policy.Page):Boolean {
        val fresh=AgentScreen.scan(this,pkg) ?: return false
        return before.window==fresh.window && before.frame==fresh.frame && before.context==fresh.context && before.nodes==fresh.nodes &&
            fresh.time-before.time in 0L..29999L
    }
    // Guide never dispatches Android input. The manual observation is checked using
    // exactly the same result predicate as a user-approved Assist action.
    private fun guide(before:Policy.Page,index:Int,step:AgentStep,advance:Boolean){
        val run=plan ?: return
        val target=before.targets.getOrNull(index) ?: return
        val node=before.nodes.getOrNull(target.index) ?: return
        if(!samePage(before)){discover("Screen changed. ");return}
        val region=AgentGuidePosition.describe(node.box,before.frame)
        val instruction=if(step.verb=="tap" && !step.label.equals(target.label,ignoreCase=true))
            describe(step)+" (the control is labelled “"+target.label+"”)" else describe(step)
        val id=page("On the app's "+region+", "+instruction+". Do it yourself, then check the result. Arrow will not act.")
        mark(before,index,id,step.verb)
        // Render a position-only map inside Arrow's existing panel. It contains no
        // screen pixels or labels, never receives a touch and does not cover the target.
        body.addView(object:View(this){
            private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas:android.graphics.Canvas){
                super.onDraw(canvas)
                val frame=before.frame
                val w=frame.right.toFloat()-frame.left; val h=frame.bottom.toFloat()-frame.top
                if(w<=0 || h<=0 || width<=0 || height<=0)return
                val inset=dp(4).toFloat()
                val scale=minOf((width-2*inset)/w,(height-2*inset)/h)
                if(scale<=0)return
                val l=(width-scale*w)/2f; val t=(height-scale*h)/2f
                paint.style=android.graphics.Paint.Style.STROKE
                paint.strokeWidth=dp(1).toFloat();paint.color=Color.LTGRAY
                canvas.drawRect(l,t,l+w*scale,t+h*scale,paint)
                val b=node.box
                val x1=l+(b.left-frame.left)*scale; val y1=t+(b.top-frame.top)*scale
                val x2=l+(b.right-frame.left)*scale; val y2=t+(b.bottom-frame.top)*scale
                paint.strokeWidth=dp(3).toFloat();paint.color=0xff94e5ff.toInt()
                canvas.drawRect(x1,y1,x2,y2,paint)
            }
        }.apply{contentDescription="Position of the control: "+region;isClickable=false},-1,dp(62))
        option("Verify my action"){
            if(paused || !guideOnly || now()-before.time !in 0L..29999L){
                discover("Guide expired. ");return@option
            }
            val ticket=run.review(now())
            if(!run.consume(ticket,now())){discover("Guide expired. ");return@option}
            inFlight=true
            val proof=AgentActionProof(before,index,step,now(),!advance && step.verb=="tap",run.current,
                if(advance)run.steps.getOrNull(run.index+1) else null)
            val verification=page("Checking your action…",ArrowIslandSessions.Phase.READING_SCREEN)
            verify(proof,run,verification,advance)
        }
        option("Cancel guidance"){discover()}
        main.postDelayed({if(id==generation)guard {discover("Guide expired. ")}},12000)
    }
    private fun review(before:Policy.Page,index:Int,step:AgentStep,advance:Boolean=true,auto:AgentAutomation?=null,aiDetour:Boolean=false){
        val run=plan ?: return
        if(paused)return
        if(guideOnly){guide(before,index,step,advance);return}
        val at=now()
        val originalWindowRevision=windowRevision
        val ticket=run.review(at)
        val target=before.targets.getOrNull(index) ?: return
        val engineReview=if(auto==null)deviceEngine.stage(before,index,step) else null
        val instruction=if(step.verb=="tap" && !step.label.equals(target.label,ignoreCase=true))
            describe(step)+" (the control is labelled “"+target.label+"”)" else describe(step)
        val id=page(if(auto==null)instruction+"? Check the app behind this panel. Approval expires in 12 seconds."
            else "Auto in 2 seconds · "+instruction+". Pause or switch to Assist to cancel.")
        mark(before,index,id,step.verb)
        fun execute(replan:Boolean=false){
            if(generation!=id || paused || run!==plan || inFlight)return
            if(auto!=null && (auto!==automation || originalWindowRevision!=windowRevision ||
                now()-at !in 2000L..4000L || !samePage(before) ||
                auto.candidate(before,detours)!=AgentPlanner.Proposal(index,step,advance))){
                assistOnly()
                discover("Auto cancelled. Review the current screen. ")
                return
            }
            if(originalWindowRevision!=windowRevision){discover("Window changed during review. ");return}
            if(!run.consume(ticket,now())){discover("Expired. ");return}
            val verification=page("Checking the result…",ArrowIslandSessions.Phase.EXECUTING)
            val proof=AgentActionProof(before,index,step,now(),!advance && !aiDetour && step.verb=="tap",run.current,
                if(advance)run.steps.getOrNull(run.index+1) else null)
            fun reviewed():Boolean {
                val current=now()
                return !guideOnly && !paused && current<deadline && current-at in 0L until 12000L &&
                    generation==verification && originalWindowRevision==windowRevision && allowed() &&
                    plan===run && panel?.isShown==true &&
                    before.resolveLabel(step.verb,step.label)==index
            }
            // Existing narrowly scoped Auto search/scroll path is preserved unchanged.
            // Every new Assist device-engine action requires the actual native approval.
            val accepted=if(auto!=null)AgentScreen.perform({AgentScreen.focused(this,pkg)},before,index,step,{AgentScreen.windowContext(this,pkg)}){
                val valid=reviewed()
                if(valid){inFlight=true;if(aiDetour){routeHistory.add(step.label);run.markNavigationOnlyGoal()}}
                valid
            }else if(engineReview!=null){
                val started=now()
                // The engine repeats both scope and fresh target checks before its one native dispatch.
                val result=deviceEngine.nativeReviewAccepted(engineReview,::reviewed)
                if(result.executed || result.status==DeviceStatus.FAILED){
                    // A false/exceptional Android acknowledgment may still have changed the app.
                    inFlight=true;engineProof=engineReview;engineProofStarted=started
                    if(step.verb in setOf("type","forward","backward"))reviewWindow=
                        DeviceActionVerifier.ReviewWindow.forAction(engineReview.request,engineReview.before,SystemClock.uptimeMillis())
                    if(aiDetour){routeHistory.add(step.label);run.markNavigationOnlyGoal()}
                }
                result.status==DeviceStatus.EXECUTED_UNVERIFIED || result.status==DeviceStatus.VERIFIED
            }else false
            if(!accepted && !inFlight){
                assistOnly()
                run.observe(false,false)
                page("No action was sent because the reviewed screen or target changed.")
                option("Rescan"){discover()}
            }else if(!accepted){
                end("Android did not acknowledge this action")
            }else verify(proof,run,verification,advance,if(replan && aiDetour)before else null)
        }
        if(auto!=null){
            option("Switch to Assist"){assistOnly();discover("Auto off. ")}
            main.postDelayed({if(generation==id)guard {execute()}},2000L)
            return
        }
        if(engineReview==null){
            option("Rescan · control unavailable to Device Engine"){discover()}
            return
        }
        option("Approve once"){execute()}
        if(aiDetour && detours<2 && (routeClient?.remaining?:0)>0){
            option("Approve + send next screen’s allowed navigation labels once to the same relay if still stuck"){execute(true)}
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard {discover("Approval expired. ")}},12000)
    }
    private fun verify(proof:AgentActionProof,run:AgentPlan,verification:Int,advance:Boolean,replanFrom:Policy.Page?=null){
        if(plan===run && !paused && generation==verification && inFlight)updateTaskPhase("verifying")
        main.postDelayed({guard {
            if(plan!==run || paused || generation!=verification || !inFlight)return@guard
            val after=AgentScreen.scan(this,pkg)
            if(reviewWindow?.foreground(after?.window ?: AgentScreen.focused(this,pkg)?.windowId)==false){
                end("The original reviewed window is no longer active. No repeat was attempted");return@guard
            }
            val engineEvidence=engineProof?.let { review ->
                deviceEngine.verify(review,after?.let(DeviceScreenObservation::fromPage),true,engineProofStarted)
            }
            if(engineEvidence?.status in setOf(DeviceStatus.CANCELLED,DeviceStatus.BLOCKED,
                    DeviceStatus.STALE_OBSERVATION,DeviceStatus.APP_CHANGED,DeviceStatus.TIMEOUT)){
                end("Device evidence unavailable; check the app before trying again");return@guard
            }
            when(val result=proof.sample(after,now())){
                AgentActionProof.Result.WAIT -> verify(proof,run,verification,advance,replanFrom)
                AgentActionProof.Result.UNRESOLVED -> end("Could not verify the result")
                AgentActionProof.Result.VERIFIED, AgentActionProof.Result.NAVIGATION_CHANGE -> {
                    val observedOnly=result==AgentActionProof.Result.NAVIGATION_CHANGE
                    val typed=engineProof?.request?.type==DeviceActionType.TYPE_TEXT
                    val typedByUs=typed && engineEvidence?.verified==true
                    inFlight=false
                    engineProof=null;reviewWindow=null
                    if(observedOnly) {
                        navigationCount++
                        assistOnly()
                        // A different layout alone is not a completed goal. Don't
                        // advertise success, learn it or move to another app action.
                        if(advance && run.current!=null && run.index+1==run.steps.size){
                            run.observe(false)
                            LearnedRoutes.abandon(run)
                            end("The screen changed, but the requested destination was not verified. Check the app")
                            return@guard
                        }
                        if(advance)run.markNavigationOnlyGoal()
                    } else count++
                    run.observe(true,advance)
                    if(advance && !observedOnly && after!=null)rememberEntry(run,after,typedByUs)
                    if(proof.exposedSearchEntry && after!=null)run.observedSearchEntry(after)
                    if(advance)routeHistory.clear()
                    detours=if(advance)0 else detours+1
                    // A detailed low-level receipt does not override AgentActionProof's stricter goal predicate.
                    val nativeNote=if(engineEvidence?.verified==true) "Device evidence verified. " else ""
                    discover(if(observedOnly && advance && run.current!=null)
                        "Next requested control appeared; review it before continuing. "
                        else if(observedOnly)"Screen changed; check the destination. "
                        else if(!advance && run.steps.isEmpty() && typed)
                            if(typedByUs)"The reviewed text is in Search. Arrow did not submit it. "
                            else "Text changed, but the draft was not independently confirmed by Device Engine. Check the app. "
                        else nativeNote+"Screen result verified. ",if(observedOnly)null else replanFrom)
                }
            }
        }},500)
    }

    private fun checkVisibleResult(run:AgentPlan,receipt:SearchReceipt){
        val check=AgentSearchResultCheck(pkg,receipt.window,receipt.frame,run.steps.last().text,now())
        val token=page("Checking locally for a result containing your words. No taps, uploads or stored titles.")
        fun tick(){
            guard {
                if(plan!==run || paused || token!=generation || panel?.isShown!=true)return@guard
                if(windowRevision!=receipt.epoch){page("The app window changed; search results were not verified.");return@guard}
                val observed=AgentScreen.scan({AgentScreen.focused(this,pkg)?.takeIf{it.windowId==receipt.window}},
                    pkg,{AgentScreen.windowContext(this,pkg)?.takeUnless{it.multiWindow}})
                when(check.sample(observed,now())){
                    AgentSearchResultCheck.Result.WAIT -> main.postDelayed({tick()},420)
                    AgentSearchResultCheck.Result.UNVERIFIED -> page("Search entry was verified. No matching result list could be verified.")
                    AgentSearchResultCheck.Result.MATCH -> page("Verified locally: a visible result contains your search words. No result was opened.")
                }
            }
        }
        main.postDelayed({tick()},240)
    }

    /** Only reachable after a separate, visible, local read approval from Buddy. */
    internal class ChannelReview(
        private val owner: PhoneAgentService,
        private val match: AgentChannel,
        private val epoch: Long,
        private val generation: Int,
        private val stopStamp:Long,
        private val sameInstall:()->Boolean
    ) {
        private val pkg = AgentBuddyProof.packageName
        val name get() = match.name
        val window get() = match.before.window
        private var latestOffered=false
        fun latestReview():ChannelReview? {
            if(latestOffered || !match.reachedChannel() || !current())return null
            latestOffered=true
            return reviewChannel(window,true,match.name)?.takeIf { current() && it.stage!=AgentChannel.Stage.CHANNEL }
        }
        val stage get() = match.stage
        fun nextReview(): ChannelReview? = if(!current())null else match.takeNext()?.let { ChannelReview(owner,it,epoch,generation,stopStamp,sameInstall) }
        private var acceptedAt: Long? = null

        private fun current() = live === owner && owner.readEpoch == epoch &&
            owner.generation == generation && owner.plan == null && ArrowIslandSessions.stopEpoch()==stopStamp && sameInstall() && canCheckYouTube() &&
            buddyForegroundWindow(pkg) == match.before.window

        fun approve(visible: java.util.function.BooleanSupplier): Boolean = runCatching {
            if (!visible.asBoolean || !current() || !match.claim(owner.now())) return false
            val step = AgentStep("tap", match.actionLabel, "")
            val success = AgentScreen.perform({ AgentScreen.focused(owner,pkg) },match.before,
                match.index,step,{ AgentScreen.windowContext(owner,pkg) },strictResourceOwner=true) {
                visible.asBoolean && current() && owner.now()-match.before.time in 650L..11_999L
            }
            if (success) acceptedAt = owner.now()
            success
        }.getOrDefault(false)

        fun verified(): Boolean = runCatching {
            val start = acceptedAt ?: return false
            if (owner.now()-start !in 0L..4_000L || !current()) return false
            val page = AgentScreen.scan(owner,pkg,strictResourceOwner=true) ?: return false
            current() && match.verified(page,owner.now())
        }.getOrDefault(false)
    }

    /** In-process only. No targets, click handles or raw hierarchy exported through Expo.
     * Re-resolve the original verified search handler before each screen read/dispatch. */
    internal class PublicReview(private val owner:PhoneAgentService,private val step:PublicResultStep,
        private val epoch:Long,private val version:Int,private val stopStamp:Long,private val trusted:()->Boolean){
        val name get()=step.query
        private var dispatched=false
        private var placeLease:AgentMapsRoute.PlaceLease?=null
        private fun continuity()=live===owner && owner.readEpoch==epoch && owner.generation==version &&
            ArrowIslandSessions.stopEpoch()==stopStamp && owner.plan==null
        private fun current()=continuity() && buddyForegroundWindow(step.kind.pkg)==step.before.window && trusted()
        fun approve(visible:java.util.function.BooleanSupplier):Boolean=runCatching {
            if(!visible.asBoolean || !current() || !step.claim(owner.now()))return false
            val pkg=step.kind.pkg
            val label=step.before.targets[step.index].label
            dispatched=AgentScreen.perform({AgentScreen.focused(owner,pkg)},step.before,step.index,AgentStep("tap",label,""),
                {AgentScreen.windowContext(owner,pkg)},strictResourceOwner=true){
                    visible.asBoolean && current() && owner.now()-step.before.time in 650L..11_999L
                }
            dispatched
        }.getOrDefault(false)
        fun verified(visible:java.util.function.BooleanSupplier):Boolean=runCatching {
            if(!dispatched || !visible.asBoolean || !current() || owner.now()-step.before.time>16_000L)return false
            val page=AgentScreen.scan(owner,step.kind.pkg,strictResourceOwner=true) ?: return false
            val verified=current() && visible.asBoolean && step.verified(page,owner.now())
            if(verified && step.kind==PublicResultStep.Kind.PLACE)placeLease=AgentMapsRoute.PlaceLease(step.query,owner.now())
            verified
        }.getOrDefault(false)
        /** Export only the user's already verified public name and scope, not
         * this original result-list Page, Android nodes, or arbitrary screen text. */
        fun takeDirectionsSource():DirectionsSource?=runCatching {
            val lease=placeLease ?: return null
            placeLease=null
            if(step.kind!=PublicResultStep.Kind.PLACE||!lease.active(owner.now())||!current())return null
            DirectionsSource(owner,lease,step.query,step.before.window,epoch,version,stopStamp,trusted)
        }.getOrNull()
    }

    /** Short-lived continuation with no retained result-list or observed labels.
     * It can only source a separately reviewed explicit public route preview. */
    internal class DirectionsSource(private val owner:PhoneAgentService,private val lease:AgentMapsRoute.PlaceLease,
        val name:String,private val window:Int,private val epoch:Long,private val version:Int,
        private val stopStamp:Long,private val trusted:()->Boolean){
        private fun continuity()=live===owner&&owner.readEpoch==epoch&&owner.generation==version&&
            ArrowIslandSessions.stopEpoch()==stopStamp&&owner.plan==null
        private fun current()=continuity()&&buddyForegroundWindow(AgentMapsRoute.pkg)==window&&trusted()
        fun directionsAvailable():Boolean=runCatching{
            lease.active(owner.now())&&current()
        }.getOrDefault(false)
        fun directionsReadFence():java.util.function.BooleanSupplier? =
            if(directionsAvailable())reviewBuddyMemoryWindow(AgentMapsRoute.pkg,window) else null
        fun offerDirections(origin:String,explicitDestination:String?,visible:java.util.function.BooleanSupplier):DirectionsReview?=runCatching{
            if(!visible.asBoolean||!directionsAvailable())return null
            val route=lease.claim(origin,explicitDestination,owner.now()) ?: return null
            // A verified detail from 30 seconds ago is not itself authority to read again.
            // Current trusted system Maps and exact visible public place must still match.
            fun placeLive()=continuity()&&lease.unexpired(owner.now())
            val observed=AgentMapsAndroid.observe(owner,window,route.destination,null,::placeLive){
                visible.asBoolean&&owner.allowed()
            } ?: return null
            val intent=VoiceLaunchController.buddyDirectionsIntent(owner,route.origin,route.destination) ?: return null
            val component=intent.component?.takeIf{it.packageName==AgentMapsRoute.pkg} ?: return null
            val fence=reviewBuddyMemoryWindow(AgentMapsRoute.pkg,window) ?: return null
            if(!visible.asBoolean||!placeLive()||!current())return null
            DirectionsReview(owner,route,observed.key,component,owner.now(),epoch,version,stopStamp,::placeLive,trusted,fence)
        }.getOrNull()
    }

    /** The second human-approved visible review. Only the explicit public route
     * URL can be handed to the already trusted Maps package. A new Activity/window
     * is allowed after launch, but no new task, screen-reader grant, or navigation. */
    internal class DirectionsReview(private val owner:PhoneAgentService,private val route:AgentMapsRoute.Route,
        private val before:AgentMapsRoute.Key,private val component:android.content.ComponentName,private val shown:Long,
        private val epoch:Long,private val version:Int,private val stopStamp:Long,private val sourceLive:()->Boolean,
        private val trusted:()->Boolean,private val fence:java.util.function.BooleanSupplier){
        val origin get()=route.origin
        val destination get()=route.destination
        private var claimed=false
        private var proof:AgentMapsRoute.Proof?=null
        private fun scope()=live===owner && owner.plan==null && owner.readEpoch==epoch && owner.generation==version &&
            ArrowIslandSessions.stopEpoch()==stopStamp
        private fun alive()=scope() && owner.allowed() && trusted()
        fun approve(visible:java.util.function.BooleanSupplier):Boolean=runCatching {
            if(claimed)return false
            claimed=true
            if(!visible.asBoolean||!alive()||!sourceLive()||owner.now()-shown !in 0L until 12_000L||!fence.asBoolean)return false
            fun sourceCurrent()=scope()&&sourceLive()&&owner.now()-shown in 0L until 12_000L
            val fresh=AgentMapsAndroid.observe(owner,before.window,route.destination,null,::sourceCurrent){
                visible.asBoolean&&owner.allowed()
            } ?: return false
            val launch=VoiceLaunchController.buddyDirectionsIntent(owner,route.origin,route.destination) ?: return false
            if(fresh.key!=before||launch.component!=component||!visible.asBoolean||!sourceCurrent()||!alive()||
                buddyForegroundWindow(AgentMapsRoute.pkg)!=before.window)return false
            val at=owner.now()
            owner.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            proof=AgentMapsRoute.Proof(at,before.context)
            true // Android accepted handoff, NOT route-screen verification.
        }.getOrDefault(false)
        fun verified(visible:java.util.function.BooleanSupplier):Boolean=runCatching {
            val check=proof ?: return false
            if(!visible.asBoolean||!alive()||!check.active(owner.now()))return false
            val window=buddyForegroundWindow(AgentMapsRoute.pkg)
            val fresh=if(window<0)null else AgentMapsAndroid.observe(owner,window,route.destination,route.origin,::scope){
                visible.asBoolean&&owner.allowed()
            }
            visible.asBoolean&&alive()&&check.sample(fresh,owner.now())
        }.getOrDefault(false)
    }

    // Native planner access is narrower than the scope of a manual/Guide device session.
    private fun assistDiscoveryActive() = live===this && plan?.steps?.isEmpty()==true && arrived &&
        !guideOnly && !paused && automation==null && now()<deadline && allowed() &&
        panel?.isShown==true && deviceEngine.active()

    private fun canNavigate() = assistDiscoveryActive() && !inFlight && navigation==null && demonstration==null && scrollSearch==null &&
        pendingDeviceOffer==null

    // Independent of Buddy's idle-only witness. This consults metadata only and requires
    // the currently visible reviewed Assist discovery panel; never widen Buddy reads.
    private fun discoveryWindow():Int {
        if (Looper.myLooper()!=Looper.getMainLooper() || !assistDiscoveryActive() || !Policy.allowedPackage(pkg)) return -1
        return runCatching {
            clearCache()
            val window=AgentScreen.focused(this,pkg)?.windowId?.takeIf {it>=0} ?: return -1
            val context=AgentScreen.windowContext(this,pkg) ?: return -1
            if (context.multiWindow || context.keyboardVisible || AgentScreen.focused(this,pkg)?.windowId!=window) -1 else window
        }.getOrDefault(-1)
    }
    /** No raw UI or identity goes to the provider. Before and after model nomination,
     * capture a fresh projected public cohort only inside an explicitly visible selected app. */
    private fun voiceChoiceScope():VoiceChoiceCohort.Scope? {
        if(!canNavigate())return null
        val window=discoveryWindow()
        val session=deviceEngine.session() ?: return null
        if(window<0)return null
        return VoiceChoiceCohort.Scope(session,pkg,window,windowRevision,generation,ArrowIslandSessions.stopEpoch())
    }
    private fun voiceChoiceSample():Pair<VoiceChoiceCohort.Scope,DeviceObservation>? {
        val scope=voiceChoiceScope() ?: return null
        val (session,page)=readDiscoveryObservation() ?: return null
        if(session!=scope.session||page.windowId!=scope.window||voiceChoiceScope()!=scope)return null
        return scope to page
    }
    private fun previewSearchDraft(step:AgentStep,draft:VoiceSearchDraft?=null):Boolean {
        val scope=voiceChoiceScope() ?: return false
        val shown=now()
        val id=page("Look for one empty native Search field in ${scope.pkg}? Draft: “${step.text}”. Arrow will not submit. The app itself may send suggestions as you type.")
        option("Inspect field on this phone"){
            fun current()=now()-shown in 0L until 12_000L && generation==id && voiceChoiceScope()==scope.copy(generation=id)
            if(!current()){discover("Draft review expired. No text entered. ");return@option}
            val screen=AgentScreen.scan(this,pkg)
            val proposed=screen?.takeIf{it.window==scope.window && it.pkg==scope.pkg}?.let{ObservedSearchDraft.proposal(step,it)}
            if(proposed==null || !current() || (draft!=null && !draft.ready(scope.copy(generation=id),screen,now()))){
                discover("No single verified empty native Search field. Nothing entered. ");return@option
            }
            // Existing stage -> fresh native approval -> single dispatch -> independent
            // exact text proof. No new run, auto-mode, submit option or provider path.
            review(screen,proposed.index,step,advance=false)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard{discover("Draft review expired. ")}},12_000)
        return true
    }
    private fun previewObservedTab(words:String,allowAuthored:Boolean=false):Boolean {
        val scope=voiceChoiceScope() ?: return false
        val shown=now()
        val id=page("Look for the named tab “$words” in this selected app? Local only. If it is uniquely observed, review the exact control before any tap.")
        // Only terminate this review's listener, not a newer voice turn or goal.
        fun noStart(note:String){
            if(id!=generation || navigation!=null)return
            settleVoice(false)
            discover(note)
        }
        option("Inspect tab locally"){
            val current=voiceChoiceScope()
            if(now()-shown !in 0L until 12_000L || id!=generation || current!=scope.copy(generation=id)){
                noStart("Tab request expired. Nothing started. ");return@option
            }
            val sample=voiceChoiceSample()
            val binding=sample?.takeIf{it.first==current}?.let{VoiceChoiceCohort.Binding.create(scope.session,scope.pkg,it.second)}
            val label=binding?.labels?.singleOrNull{it.equals(words,ignoreCase=true)&&binding.structuralName(it)}
            if(binding!=null&&label!=null)startNavigation(label,offlineSelection,nomination=binding)
            else {
                // This separate user-visible inspection is not an inference grant. A locally
                // supplied caption is freshly matched only to the chosen app's native tab strip.
                val owned=if(!allowAuthored)null else LocalTabWords.reviewed(words,scope.session,scope.pkg,scope.window,scope.epoch,scope.stop,now())
                val local=owned?.let{key->deviceEngine.observeAuthoredTab(key){generation==id && windowRevision==scope.epoch && ArrowIslandSessions.stopEpoch()==scope.stop}}
                val candidate=if(local!=null && owned!=null)VoiceChoiceCohort.Binding.createAuthored(owned,local) else null
                if(candidate==null||owned==null||voiceChoiceScope()!=current){
                    noStart("No unique eligible native tab matched your words. Nothing was tapped. ");return@option
                }
                startNavigation(owned.label,offlineSelection,nomination=candidate)
            }
            if(navigation==null)noStart("Tab request ended without starting. ")
        }
        option("Cancel"){noStart("Tab inspection cancelled. ")}
        main.postDelayed({if(id==generation)noStart("Tab review expired. ")},12_000)
        return true
    }
    private fun previewLocalObservedOrder(words:List<String>,liveTurn:Boolean=false):Boolean {
        val scope=voiceChoiceScope() ?: return false
        val shown=now()
        val id=page("Look for the requested tabs on this phone: "+words.joinToString(" → ")+
            ". Nothing is sent to a model. The complete order must match this app.")
        option("Inspect requested tabs locally"){
            if(now()-shown !in 0L until 12_000L || voiceChoiceScope()!=scope.copy(generation=id)){
                discover("Tab lookup expired. Nothing read. ");return@option
            }
            val sample=voiceChoiceSample()
            val binding=sample?.takeIf{it.first==scope.copy(generation=id) && now()-shown in 0L until 12_000L}
                ?.let{VoiceChoiceCohort.Binding.create(scope.session,scope.pkg,it.second)}
            val goals=binding?.resolveTabOrder(words)
            if(binding==null||goals==null){discover("Not every requested tab is uniquely available. No action started. ");return@option}
            val reviewedAt=now()
            val reviewId=page("In ${scope.pkg}: "+goals.joinToString(" → ")+". Approve each actual Android action separately; Stop cancels the rest.",
                carryVoiceFrom=if(liveTurn)id else null)
            option("Use this exact order") accept@{
                if(now()-reviewedAt !in 0L until 12_000L || voiceChoiceScope()!=scope.copy(generation=reviewId)){
                    discover("Tab order review expired. Nothing started. ");return@accept
                }
                val fresh=voiceChoiceSample()
                val current=itineraryScope()
                val route=if(now()-reviewedAt in 0L until 12_000L && current!=null && fresh!=null &&
                    fresh.first==scope.copy(generation=reviewId) && binding.matches(scope.session,fresh.second) &&
                    binding.resolveTabOrder(words)==goals)NavigationJourney.start(goals,current,now(),structural=binding) else null
                val first=if(route!=null && current!=null)route.issue(current,now())else null
                if(route==null||first==null){discover("The app, tab group or review changed. Nothing started. ");return@accept}
                journey=route
                startNavigation(first.label,offlineSelection,route,first,nomination=binding)
            }
            option("Cancel"){discover()}
            main.postDelayed({if(reviewId==generation)guard{discover("Tab order review expired. ")}},12_000)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard{discover("Tab lookup expired. ")}},12_000)
        return true
    }
    private fun previewVoiceChoice(cohort:VoiceChoiceCohort,label:String):Boolean {
        val (scope,observed)=voiceChoiceSample() ?: return false
        if(!cohort.beginPreview(label,scope,observed,now()))return false
        val id=page("The selected model suggested $label from the reviewed public controls. "+
            "No other command is authorized and no new model request is needed. Approve each actual Android interaction.")
        if(!cohort.bindPreview(id)){cohort.cancel();discover("Suggestion expired. ");return false}
        option("Allow reviewed $label"){
            val sample=voiceChoiceSample()
            val bound=sample?.let{cohort.consume(label,it.first,it.second,now())}
            if(bound==null){cohort.cancel();discover("Suggestion or screen changed. Nothing started. ");return@option}
            startNavigation(label,offlineSelection,nomination=bound)
        }
        option("Cancel"){cohort.cancel();discover()}
        main.postDelayed({if(id==generation)guard{cohort.cancel();discover("Suggestion expired. ")}},12_000)
        return true
    }
    /** A selected provider may propose a short itinerary, not execute or mark it as complete.
     * Check the exact ordered plan and the same observed control cohort on BOTH sides of the
     * user's review; thereafter each leg has its own current native target/approval/proof.
     * We never carry a raw element ID, tap lease or selected provider across itinerary steps. */
    private fun previewVoiceMilestones(cohort:VoiceChoiceCohort,proposal:List<String>):Boolean {
        val goals=proposal.toList()
        if(goals.size !in 2..4 || goals.distinct().size!=goals.size || "Search" in goals)return false
        val (scope,observed)=voiceChoiceSample() ?: return false
        if(!cohort.beginPlanPreview(goals,scope,observed,now()))return false
        val id=page("Suggested order: "+goals.joinToString(" → ")+
            ". Only listed public destinations in this app. Review each action; Stop cancels the rest.")
        if(!cohort.bindPreview(id)){cohort.cancel();discover("Plan expired. ");return false}
        option("Review this plan on device"){
            val fresh=voiceChoiceSample()
            val binding=fresh?.let{cohort.consumePlan(goals,it.first,it.second,now())}
            val scoped=itineraryScope()
            val route=if(scoped!=null && binding!=null && canNavigate()) NavigationJourney.start(goals,scoped,now(),structural=binding) else null
            if(binding==null||route==null||scoped==null||scoped.session!=scope.session||
                scoped.pkg!=scope.pkg||scoped.window!=scope.window){
                cohort.cancel();discover("Plan or screen changed. No action started. ");return@option
            }
            val first=route.issue(scoped,now())
            if(first==null){route.stop();discover("Plan expired. ");return@option}
            journey=route
            startNavigation(first.label,offlineSelection,route,first,nomination=binding)
        }
        option("Cancel"){cohort.cancel();discover()}
        main.postDelayed({if(id==generation)guard{cohort.cancel();discover("Plan review expired. ")}},12_000)
        return true
    }
    private fun replaceChoosingNavigation(next:String):Boolean {
        val old=navigationGoal ?: return false
        val brain=navigation ?: return false
        val session=deviceEngine.session() ?: return false
        val selection=PhonePlanning.selection() ?: return false
        if(next !in DeviceBrain.goals || next==old || !assistDiscoveryActive() || inFlight || engineProof!=null ||
            pendingDeviceOffer!=null || deviceOfferDispatched || navigationProofs!=0 || selection!==navigationSelection ||
            !brain.mayReplace() || navigationEpoch!=windowRevision) return false
        val w=discoveryWindow()
        if(w<0 || w!=navigationWindow)return false
        val review=DeviceBrain.ReplacementReview(old,next,pkg,session,selection,w,windowRevision,now())
        if(!brain.cancelWhileChoosing())return false // a model response can race the main-thread click
        stopNavigation()
        destinations.clear();menuMemory.clear();runtimeHints.clear()
        deviceEngine.invalidateObservation()
        previewNavigation(next,review)
        return true
    }

    /** This request names both alternatives itself. Check one authorized local view only after
     * this explicit review; scope/choice must still agree at the subsequent native action card. */
    private fun previewConditional(rule:DeviceBrain.VisibleAlternative):Boolean {
        if(!canNavigate())return false
        val session=deviceEngine.session() ?: return false
        val w=discoveryWindow();val epoch=windowRevision;val opened=now()
        if(w<0)return false
        val id=page("Check this screen locally: "+rule.reviewLabel+
            "? Ambiguity or a changed layout stops the goal. You still approve the actual tap.")
        option("Check visible tabs"){
            if(generation!=id || now()-opened !in 0L until 12_000L || !canNavigate() || deviceEngine.session()!=session ||
                discoveryWindow()!=w || windowRevision!=epoch){discover("Conditional goal expired. ");return@option}
            val observed=readDiscoveryObservation()
            val bound=observed?.takeIf{it.first==session}?.let { rule.bind(session,pkg,it.second) }
            if(bound==null || bound.window!=w){discover("Neither branch can be chosen safely on this screen. ");return@option}
            startNavigation(bound.destination,offlineSelection,conditional=bound)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(generation==id)guard{discover("Conditional goal expired. ")}},12_000)
        return true
    }

    private fun previewNavigation(destination: String, replacement:DeviceBrain.ReplacementReview?=null, local:Boolean=false) {
        if (!canNavigate() || destination !in DeviceBrain.goals) return
        val selection = if(local) offlineSelection else PhonePlanning.selection() ?: return
        val initialSession=deviceEngine.session() ?: return
        val initialWindow=discoveryWindow()
        if(initialWindow<0)return
        val epoch=windowRevision
        val shown = now()
        val notice=replacement?.let { "Stopped ${it.old} before its first device action. Replacement: ${it.next} in ${it.pkg}. " }.orEmpty()
        val id = page(if(local)"Find $destination on this phone? Arrow can suggest one visible menu and the requested control. Nothing is shared. Review each tap."
            else notice+"Find $destination with ${selection.recipient} (${selection.reviewModels})? Up to 3 requests share this goal, public navigation labels and step outcomes with ${selection.recipient}. Approve each tap or scroll. Up to one list scroll.")
        option("Allow this goal"){
            if(now()-shown !in 0L until 12_000L || deviceEngine.session()!=initialSession ||
                windowRevision!=epoch || discoveryWindow()!=initialWindow) discover("Consent expired or screen changed. ")
            else if(replacement!=null && !replacement.claim(pkg,deviceEngine.session(),PhonePlanning.selection(),discoveryWindow(),windowRevision,now()))
                discover("Replacement expired or the selected screen or account changed. No new goal started. ")
            else startNavigation(destination,selection)
        }
        option("Cancel"){discover()}
        main.postDelayed({if (id == generation) guard { discover("Consent expired. ") }},12000)
    }

    /** Only consulted on the Android main thread. Never resolves, stores or replays coordinates. */
    private fun itineraryScope():NavigationJourney.Scope? {
        if(!assistDiscoveryActive())return null
        val window=discoveryWindow()
        return if(window<0)null else NavigationJourney.Scope(deviceEngine.session() ?: return null,pkg,window,windowRevision)
    }
    private fun sourceCurrent(source:NavigationJourney.Source?)=
        source==null || LearnedRoutes.namedTabs(this,pkg,source.name)==source

    private fun chooseJourney(draft:List<String>){
        if(!canNavigate() || draft.size>4)return
        page("Tab order: "+draft.joinToString(" → ").ifEmpty { "none yet" }+
            ". Choose two to four. Nothing is performed while editing.")
        if(draft.size>=2)option("Review this sequence"){previewJourney(draft)}
        if(draft.size<4)DeviceBrain.goals.filter{it!="Search" && it!=draft.lastOrNull()}.forEach { tab ->
            option("Add "+tab){chooseJourney(draft+tab)}
        }
        if(draft.isNotEmpty())option("Remove last tab"){chooseJourney(draft.dropLast(1))}
        option("Discard"){discover()}
    }

    private fun previewJourney(goals:List<String>,source:NavigationJourney.Source?=null):Boolean {
        if(!canNavigate() || !NavigationJourney.permitted(goals) || !sourceCurrent(source))return false
        val scoped=itineraryScope() ?: return false
        val shown=now()
        val id=page((source?.name ?: "On-device workflow")+": "+goals.joinToString(" → ")+
            ". Only in this app for up to 90 seconds. Edit before starting; e.g. “change the second to Music.” Review each tap. Stop ends remaining steps.")
        val review=NavigationJourney.Review(goals.toList(),source,scoped,id,shown)
        journeyReview=review
        option("Allow reviewed workflow"){
            if(!canNavigate() || journeyReview!==review || !review.claim(itineraryScope(),generation,now()) || !sourceCurrent(source)){
                discover("Workflow or consent changed. Nothing started. ");return@option
            }
            val route=NavigationJourney.start(goals,scoped,now(),source) ?: return@option
            journey=route
            continueJourney(route)
        }
        option("Change a step"){
            if(journeyReview!==review || !review.claim(itineraryScope(),generation,now()) || !sourceCurrent(source)){
                discover("Workflow review expired. ");return@option
            }
            val until=shown+12_000L
            fun editCurrent()=now() in shown until until && itineraryScope()==scoped && sourceCurrent(source)
            page("Replace one destination. The saved shortcut will not change.")
            goals.forEachIndexed { idx,original -> option("Change "+(idx+1)+": "+original){
                if(!editCurrent()){discover("Editing expired. ");return@option}
                page("Choose a new destination for step "+(idx+1)+".")
                DeviceBrain.goals.filter{it!="Search" && it!=original}.forEach { candidate ->
                    val next=goals.toMutableList().apply{this[idx]=candidate}.toList()
                    if(NavigationJourney.permitted(next))option(candidate){
                        if(editCurrent())previewJourney(next) else discover("Editing expired. ")
                    }
                }
                option("Cancel"){discover()}
            }}
            option("Cancel"){discover()}
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard { discover("Workflow review expired. ") }},12_000)
        return true
    }
    private fun continueJourney(route:NavigationJourney){
        if(journey!==route)return
        val leg=if(canNavigate() && sourceCurrent(route.source))route.issue(itineraryScope(),now()) else null
        if(leg==null){stopNavigation();discover(route.progress+". Stopped before the next step. ");return}
        startNavigation(leg.label,offlineSelection,route,leg)
    }

    private fun startNavigation(destination: String, selection: PhonePlanning.NavigationSelection,
        route:NavigationJourney?=null,leg:NavigationJourney.Leg?=null,via:Pair<DeviceBrain.RouteChoice,String>?=null,
        conditional:DeviceBrain.VisibleAlternative.Bound?=null,
        nomination:VoiceChoiceCohort.Binding?=null) {
        if (!canNavigate()) { discover("Navigation unavailable. "); return }
        val session = deviceEngine.session() ?: return
        val until = minOf(deadline,now()+90_000L,route?.deadline ?: Long.MAX_VALUE)
        val conditionalEpoch=windowRevision
        val authored=nomination?.authored
        if(authored!=null && (selection!==offlineSelection || route!=null || via!=null || conditional!=null ||
            destination!=authored.label || !authored.sameScope(session,pkg,discoveryWindow(),windowRevision,ArrowIslandSessions.stopEpoch(),now())))return
        if(route!=null && leg?.index==0)journeyMemoryWriter=destinationMemory.writer()
        val memoryWriter=if(route==null)destinationMemory.writer() else journeyMemoryWriter
        lateinit var brain: AgentBrain
        fun current() = navigation === brain && brain.active() && now()<until &&
            deviceEngine.session()==session && assistDiscoveryActive() && (conditional==null && nomination==null || conditionalEpoch==windowRevision) &&
            (authored==null||authored.sameScope(session,pkg,navigationWindow,windowRevision,ArrowIslandSessions.stopEpoch(),now()))
        val exchange = NavigationExchange(::now, { Looper.myLooper()==Looper.getMainLooper() }, main::post)
        fun routeLive()=route==null || (journey===route && route.valid(itineraryScope(),now()) && sourceCurrent(route.source))
        val adapter = DeviceBrain(session,pkg,destination,nomination ?: route?.structuralScope,
            read = { exchange.await(3_000,::current) { _,answer -> answer(if(!routeLive())null else if(authored==null)readDiscoveryObservation()
                else deviceEngine.observeAuthoredTab(authored,::current)?.let { session to it }) } },
            review = { request -> exchange.await(21_000,::current) { waiting,answer ->
                if (!routeLive() || !offerDeviceAction(request, { answer(it) }, { waiting() && current() && routeLive() })) answer(null)
            } })
        if(nomination!=null && (selection!==offlineSelection||(route!=null &&
            (journey!==route||leg==null||leg.index!=0||leg.label!=destination||!routeLive()))||
            via!=null||conditional!=null||!adapter.requireVoiceNomination(nomination))){
            exchange.close();discover("The reviewed public suggestion changed. ");return
        }
        if(conditional!=null && (selection!==offlineSelection || route!=null || via!=null || !adapter.requireVisible(conditional))){
            exchange.close();discover("Conditional goal no longer matches. ");return
        }
        if(via!=null && (selection!==offlineSelection || route!=null || !adapter.prefer(via.first,via.second))){
            exchange.close();discover("Menu choice expired. ");return
        }
        if(selection===offlineSelection && via==null && route==null && nomination==null && conditional==null &&
            destinationMemory.accepts(memoryWriter)){
            adapter.recallOnce { choice ->
                if(destinationMemory.accepts(memoryWriter))menuMemory.take(choice,now()) else null
            }
        }
        brain = if(selection===offlineSelection) AgentBrain.onDevice(adapter) else PhonePlanning.brain(adapter,selection) ?: run {
            exchange.close();discover("Model or account changed. Review a new goal. ");return
        }
        navigationSelection=selection
        navigationWindow=discoveryWindow()
        navigationEpoch=windowRevision
        navigationGoal = destination
        shownRetry=null;publishReviews(ArrowIslandSessions.ReviewCounts())
        navigationExchange = exchange
        navigation = brain
        discover()
        val memory=WakeService.beginNavigationMemory()
        fun recordMemory(status:BuddyTaskContext.TaskLedger.Outcome){
            val state=brain.progress() ?: return
            val completed=route?.completed ?: if(status==BuddyTaskContext.TaskLedger.Outcome.VERIFIED)1 else 0
            memory?.finish(status,state.actionsVerified,state.nativeDispatches,completed,route?.total ?: 1,now(),ArrowIslandSessions.stopEpoch())
        }
        if(memory!=null)settleLocalTaskMemory={recordMemory(BuddyTaskContext.TaskLedger.Outcome.ENDED)}
        fun finish(message: String, suggestLocator:Boolean=false, verified:Boolean=false) {
            if (navigation !== brain) return
            val menus=adapter.alternatives?.takeIf { suggestLocator && current() && selection===offlineSelection &&
                via==null && route==null && brain.untouched() && discoveryWindow()==it.window }
            val menuEpoch=windowRevision
            val issue=brain.lastProviderIssue
            val newLocalOffer=issue!=null && selection!==offlineSelection && brain.untouched() && current()
            val calls=brain.progress()?.providerCalls ?: 0
            val timing=reviewLatency?.snapshot(now())
            val measured=timing?.lastProofMs?.let{" · Last reviewed input → proof: $it ms"} ?: ""
            val stats=reviewCounts?.summary().orEmpty()+" · $calls model requests"+measured+retryNote(brain.lastRetry)+
                (if(authored==null)brain.lastTool?.evidence?.summary?.let {" · Last evidence: $it"}.orEmpty() else "")
            val completed=voiceFinish
            voiceFinish=null
            stopNavigation()
            completed?.invoke(!inFlight && verified)
            if (inFlight) { end("Navigation ended during verification");return }
            cancelDeviceOffer("Navigation ended")
            if (plan!=null && !paused) guard {
                if(menus!=null){
                    val shown=now()
                    val hint=if(destinationMemory.enabled())" After verification, reuse this choice once within a minute. Taps still need approval." else ""
                    val id=page("Which menu should Arrow check for $destination?"+hint)
                    menus.alternatives.forEach { label -> option("Try via $label"){
                        if(now()-shown in 0L until 12_000L && canNavigate() && deviceEngine.session()==session &&
                            discoveryWindow()==menus.window && windowRevision==menuEpoch)
                            startNavigation(destination,offlineSelection,via=menus to label)
                        else discover("Menu choice expired. No tap sent. ")
                    }}
                    option("Cancel"){discover()}
                    main.postDelayed({if(generation==id)guard {discover("Menu choice expired. ")}},12_000)
                    return@guard
                }
                if(issue!=null){
                    val id=page(issue.explanation+" "+stats+". No automatic retry or provider switch."+
                        if(newLocalOffer)" You can review a new on-device search for the same public control." else " Check the current app before starting again.")
                    if(newLocalOffer)option("Review a new on-device goal"){
                        if(deviceEngine.session()==session && canNavigate())previewNavigation(destination,local=true) else discover("Session changed. ")
                    }
                    option("Done"){discover()}
                    main.postDelayed({if(generation==id)guard {discover("Provider status expired. ")}},12_000)
                    return@guard
                }
                val locator=if(suggestLocator)AgentBuddyScreen.Question(destination.lowercase()) else null
                discover("$message $stats. "+(route?.let{it.progress+". "} ?: ""),locator=locator)
            }
        }
        main.postDelayed({
            if(navigation===brain){recordMemory(BuddyTaskContext.TaskLedger.Outcome.TIMED_OUT);finish("Navigation timed out.")}
        }, until-now())
        kotlin.concurrent.thread(name="Arrow device planner",isDaemon=true) {
            val result = brain.turn(adapter.goal)
            main.post {
                if(navigation!==brain)return@post
                if(result==AgentBrain.Result.COMPLETE && route!=null && leg!=null){
                    if(!current() || !routeLive() || !route.verified(leg,destination,adapter.verifiedWindow(),itineraryScope(),now())){
                        recordMemory(BuddyTaskContext.TaskLedger.Outcome.SCOPE_CHANGED);finish("Scope changed; remaining workflow stopped.");return@post
                    }
                    if(destinationMemory.accepts(memoryWriter))destinations.verified(session,selection,destination,now(),adapter.verifiedWindow(),pkg,
                        if(selection===offlineSelection)nomination ?: route?.structuralScope else null)
                    if(route.status==NavigationJourney.Status.COMPLETE){
                        LearnedRoutes.noteReplay(this,pkg,route.source,true)
                        recordMemory(BuddyTaskContext.TaskLedger.Outcome.VERIFIED);finish("Workflow verified.",verified=true);return@post
                    }
                    recordMemory(BuddyTaskContext.TaskLedger.Outcome.PARTIAL)
                    // The old exchange, waiters and approval handles end before issuing a new leg.
                    stopNavigation(route)
                    cancelDeviceOffer("Destination verified")
                    continueJourney(route)
                    return@post
                }
                val memoryOutcome=when {
                    !current() || !routeLive() -> BuddyTaskContext.TaskLedger.Outcome.SCOPE_CHANGED
                    brain.lastProviderIssue!=null -> BuddyTaskContext.TaskLedger.Outcome.PROVIDER
                    result==AgentBrain.Result.COMPLETE && (selection===offlineSelection || PhonePlanning.selection()===selection) -> BuddyTaskContext.TaskLedger.Outcome.VERIFIED
                    result==AgentBrain.Result.CLARIFY -> BuddyTaskContext.TaskLedger.Outcome.CLARIFY
                    result==AgentBrain.Result.LIMIT -> BuddyTaskContext.TaskLedger.Outcome.LIMIT
                    result==AgentBrain.Result.UNVERIFIED -> BuddyTaskContext.TaskLedger.Outcome.UNVERIFIED
                    else -> BuddyTaskContext.TaskLedger.Outcome.FAILED
                }
                if(route?.source!=null && current() && routeLive() && result==AgentBrain.Result.LIMIT &&
                    brain.progress()?.nativeDispatches==0 && !inFlight &&
                    brain.lastTool?.status==AgentBrain.Outcome.TARGET_NOT_FOUND)
                    LearnedRoutes.noteReplay(this,pkg,route.source,false)
                recordMemory(memoryOutcome)
                val stalledBeforeInput=result==AgentBrain.Result.LIMIT && route==null && conditional==null &&
                    nomination==null && brain.progress()?.nativeDispatches==0 && !inFlight &&
                    brain.lastTool?.status in setOf(AgentBrain.Outcome.STALE_OBSERVATION,AgentBrain.Outcome.TARGET_NOT_FOUND) &&
                    discoveryWindow()==navigationWindow
                finish(when (result) {
                    AgentBrain.Result.COMPLETE -> if (current() && (selection===offlineSelection || PhonePlanning.selection()===selection)) {
                        if(destinationMemory.accepts(memoryWriter))destinations.verified(session,selection,destination,now(),adapter.verifiedWindow(),pkg,
                            if(selection===offlineSelection)nomination ?: route?.structuralScope else null)
                        if(via!=null && destinationMemory.accepts(memoryWriter) && !inFlight &&
                            adapter.verifiedWindow()==navigationWindow)menuMemory.remember(adapter,now())
                        if(authored!=null)"The requested local tab is selected." else "$destination verified."
                    }
                        else "Goal ended or access changed. Check the current screen."
                    AgentBrain.Result.CANCELLED -> "Navigation cancelled."
                    AgentBrain.Result.CLARIFY -> "No clear route. Choose a control."
                    AgentBrain.Result.LIMIT -> "Navigation limit reached."
                    else -> if(authored!=null)"Could not verify the requested local tab. Check the app." else "Could not verify $destination. Check the app."
                },(result==AgentBrain.Result.CLARIFY || stalledBeforeInput) && current() && authored==null,
                    memoryOutcome==BuddyTaskContext.TaskLedger.Outcome.VERIFIED && adapter.verifiedWindow()==navigationWindow)
            }
        }
    }

    private fun teachingFrame():TabDemonstration.Frame? {
        val (_,observation)=readDiscoveryObservation() ?: return null
        return TabDemonstration.read(observation,pkg)
    }
    private fun previewDemonstration(){
        if(!canNavigate())return
        val owner=deviceEngine.session() ?: return
        val grant=LearnedRoutes.tabPermit(this,pkg) ?: return
        val epoch=windowRevision
        val shown=now()
        val id=page("Teach tabs in this app for up to 90 seconds. Switch one tab yourself, then tap Record. Only selected public tab names are compared on this phone. No recording, typing, audio or automatic tap. Review before saving.")
        option("Start tab demonstration"){
            if(!canNavigate() || now()-shown !in 0L until 12_000L || owner!=deviceEngine.session() ||
                epoch!=windowRevision || grant!=LearnedRoutes.tabPermit(this,pkg)){discover("Consent changed. ");return@option}
            val first=teachingFrame()
            demonstration=TabDemonstration.start(owner,grant,epoch,now(),first)
            if(demonstration==null){discover("Need a stable tab bar with one selected public tab. ");return@option}
            val active=demonstration
            main.postDelayed({if(demonstration===active){discardDemonstration();guard {discover("Demonstration expired. Nothing saved. ")}}},90_000)
            showDemonstration()
        }
        option("Cancel"){discover()}
        main.postDelayed({if(generation==id)guard {discover("Consent expired. ")}},12_000)
    }
    private fun showDemonstration(note:String=""){
        val demo=demonstration ?: return
        fun valid():Boolean=demonstration===demo && assistDiscoveryActive() && !inFlight &&
            demo.active(deviceEngine.session().orEmpty(),LearnedRoutes.tabPermit(this,pkg),windowRevision,now())
        fun discard(message:String){discardDemonstration();discover(message)}
        if(!valid()){discard("Teaching scope changed. Nothing saved. ");return}
        val labels=demo.recorded
        page(note+"Teaching · "+(labels.joinToString(" → ").ifEmpty{"No steps yet"})+
            ". Switch one visible public tab yourself; then record the change.")
        if(labels.size<6) option("Record this tab change"){
            if(!valid()){discard("Teaching ended. ");return@option}
            val first=teachingFrame()
            val id=page("Checking the selected public tab twice. Arrow will not tap.",ArrowIslandSessions.Phase.VERIFYING)
            option("Discard demonstration"){discard("Nothing saved. ")}
            main.postDelayed({guard {
                if(generation!=id || demonstration!==demo)return@guard
                if(!valid()){discard("Teaching consent or screen changed. ");return@guard}
                val second=teachingFrame()
                when(demo.record(first,second,deviceEngine.session().orEmpty(),LearnedRoutes.tabPermit(this,pkg),windowRevision,now())){
                    TabDemonstration.Result.RECORDED -> showDemonstration("Change verified. ")
                    TabDemonstration.Result.NO_CHANGE -> showDemonstration("No new selected tab. ")
                    else -> discard("Tab change ambiguous or screen changed. Nothing saved. ")
                }
            }},250)
        }
        if(labels.size>=2)option("Review and save workflow"){
            if(!valid()){discard("Teaching expired. ");return@option}
            val shown=now();val id=page("Save just this tab order for this app? "+labels.joinToString(" → ")+
                ". Name it or open an editable replay draft in Learned shortcuts. Does not record gestures or other app activity.")
            option("Save this tab order"){
                val saved=valid() && now()-shown in 0L until 12_000L &&
                    LearnedRoutes.saveDemonstration(this,pkg,demo,deviceEngine.session().orEmpty(),windowRevision,now())
                discard(if(saved)"Saved verified tab order. " else "Not saved. Check consent, expiry or shortcut capacity. ")
            }
            option("Discard demonstration"){discard("Nothing saved. ")}
            main.postDelayed({if(generation==id && demonstration===demo)guard { discard("Save review expired. Nothing saved. ") }},12_000)
        }
        option("Discard demonstration"){discard("Nothing saved. ")}
    }

    private fun readDiscoveryObservation(): Pair<String,DeviceObservation>? {
        if(Looper.myLooper()!=Looper.getMainLooper() || !assistDiscoveryActive() ||
            inFlight || pendingDeviceOffer!=null)return null
        val session=deviceEngine.session() ?: return null
        val snapshot=deviceEngine.observe() ?: return null
        return session to snapshot
    }

    /** This tool never dispatches directly. A spoken request opens a local goal preview; each
     * proposed scroll uses the exact same one-use native review, executor and directional proof
     * as a normal action. Finding the control leaves the final tap to its own review. */
    private fun offerSpokenScroll(direction:DeviceActionType):Boolean {
        if(!canNavigate())return false
        val run=plan ?: return false
        val owner=deviceEngine.session() ?: return false
        val epoch=windowRevision
        fun scoped()=plan===run && shownScrollPanel() && deviceEngine.session()==owner && windowRevision==epoch &&
            navigation==null && scrollSearch==null && demonstration==null && journey==null
        if(!scoped())return false
        val source=deviceEngine.observe()
        val request=DeviceScrollSearch.single(owner,source,direction,now())
        if(request==null){
            val choices=DeviceScrollSearch.PaneChoice.offer(owner,source,direction,now())
            if(choices==null){discover("No clear scrolling target. Focus the intended list; it needs two visible, identifiable rows. ");return true}
            val card=page("Which list should scroll? Choose a pane for review. No action has been sent.")
            choices.labels.forEachIndexed{index,label->option(label){
                if(generation!=card || !scoped())return@option
                val selected=choices.choose(index,deviceEngine.session(),deviceEngine.observe(),now())
                if(selected==null || !presentDeviceReview(selected,{},::scoped))
                    discover("The list changed. Ask again from the current screen. Nothing was sent. ")
            }}
            option("Cancel"){if(generation==card)discover("No list selected. ")}
            main.postDelayed({if(generation==card)guard{discover("List choice expired. Nothing was sent. ")}},8000)
            return true
        }
        // Bound to this fresh observation. Native card then independently verifies direction and
        // movement; recognizing speech does not count as app authorization or a successful scroll.
        return presentDeviceReview(request,{},::scoped)
    }

    /** A spoken scroll in Keep Talking releases Buddy's recognizer while the
     * user reviews one real Android action. No retry, inferred gesture or
     * generic "dispatched" callback may re-arm the microphone. An ambiguous
     * pane still uses the ordinary visible, single-turn pane chooser. */
    private fun beginLiveScroll(direction:DeviceActionType,scope:VoiceChoiceCohort.Scope,
        reply:java.util.function.Consumer<java.util.function.BooleanSupplier?>):Runnable? {
        if(voiceChoiceScope()!=scope || voiceFinish!=null)return null
        val sample=voiceChoiceSample()?.takeIf{it.first==scope}?.second ?: return null
        val request=DeviceScrollSearch.single(scope.session,sample,direction,now()) ?: return null
        val run=plan ?: return null
        val turn=LiveNavigation(scope,now())
        var cancelled=false
        // This predicate runs for each node in a bounded scan. Do not flush
        // Android's accessibility cache or rescan its window hierarchy here.
        // Staging, native approval, executor and verifier independently bind
        // the original package/window/frame; foreground loss also latches
        // the reviewWindow fence, and the terminal turn checks scope anew.
        fun current()=!cancelled && plan===run && deviceEngine.session()==scope.session &&
            pkg==scope.pkg && windowRevision==scope.epoch && ArrowIslandSessions.stopEpoch()==scope.stop &&
            panel?.isShown==true && !guideOnly && !paused && now()<deadline &&
            journey==null && navigation==null && demonstration==null && scrollSearch==null
        val offered=presentDeviceReview(request,{result->
            // presentDeviceReview clears the card and redraws the panel before
            // this post. Bind one follow-up to its resulting generation only.
            val proven=DeviceScrollSearch.confirmedScroll(request,result)
            terminalReplies.post {
                val ok=!cancelled && turn.finish(proven,voiceChoiceScope(),now())
                reply.accept(if(ok)java.util.function.BooleanSupplier{
                    !cancelled && turn.consume(voiceChoiceScope(),now())
                } else null)
            }
        },::current)
        if(!offered)return null
        return Runnable{
            cancelled=true
            if(pendingDeviceOffer===request)end("Buddy cancelled the reviewed scroll")
        }
    }

    private fun previewScrollSearch(goal:DeviceScrollSearch.Goal):Boolean {
        val run=plan ?: return false
        val owner=deviceEngine.session() ?: return false
        val epoch=windowRevision
        fun scoped()=plan===run && deviceEngine.session()==owner && shownScrollPanel() && scrollSearch==null &&
            navigation==null && journey==null && demonstration==null && pendingDeviceOffer==null && !inFlight && epoch==windowRevision
        if(!scoped())return false
        val direction=if(goal.direction==DeviceActionType.SCROLL_FORWARD)"down" else "up"
        val id=page("Look $direction the current list for ${goal.name}? Up to three scrolls in $pkg. You can review each one or allow the displayed list and direction for this search. Finding the control will not press it.")
        option("Start looking locally"){
            if(!scoped())return@option
            val first=deviceEngine.observe()
            fun begin(seek:DeviceScrollSearch?,frame:DeviceObservation?){
                if(seek==null || frame==null || !scoped()){
                    discover("The list changed or is unavailable. Nothing was sent. ");return
                }
                scrollSearch=seek;scrollEpoch=epoch
                runScrollSearch(seek,frame)
            }
            if(first!=null && first.elements.count{it.scrollable}>1 &&
                DeviceScrollSearch.single(owner,first,goal.direction,now())==null){
                val choice=DeviceScrollSearch.PaneChoice.offer(owner,first,goal.direction,now())
                if(choice==null){discover("No clearly identifiable list to search. ");return@option}
                val card=page("Which list should Arrow look in for ${goal.name}? Choose a pane, then review the first scroll.")
                choice.labels.forEachIndexed{index,label->option(label) pane@{
                    if(generation!=card || !scoped())return@pane
                    val fresh=deviceEngine.observe()
                    begin(choice.chooseForSearch(index,owner,fresh,now(),goal),fresh)
                }}
                option("Cancel"){if(generation==card)discover("No list selected. ")}
                main.postDelayed({if(generation==card)guard{discover("List choice expired. Nothing was sent. ")}},8000)
            }else begin(DeviceScrollSearch.start(owner,first,goal,now()),first)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(generation==id)guard {discover("Scroll search preview expired. ")}},12_000)
        return true
    }
    private fun shownScrollPanel()=plan!=null && arrived && !guideOnly && !paused && automation==null &&
        panel?.isShown==true && now()<deadline && allowed() && deviceEngine.active()
    private fun runScrollSearch(seek:DeviceScrollSearch,first:DeviceObservation?=null){
        if(scrollSearch!==seek)return
        fun valid()=scrollSearch===seek && seek.current(now()) && windowRevision==scrollEpoch && shownScrollPanel() &&
            navigation==null && demonstration==null
        fun finish(reason:String){stopScrollSearch();page(reason);option("Review current controls"){discover()}}
        if(!valid()){finish("Search ended because the session or window changed. Check the app.");return}
        when(val step=seek.observe(deviceEngine.session(),first ?: deviceEngine.observe(),now())){
            is DeviceScrollSearch.Step.Stop -> finish(step.why)
            DeviceScrollSearch.Step.Found -> finish("${seek.goal} visible on two fresh observations. ${seek.confirmedScrolls} verified scroll(s). It was not pressed.")
            DeviceScrollSearch.Step.Stabilize,DeviceScrollSearch.Step.AwaitList -> {
                val id=page(if(step===DeviceScrollSearch.Step.AwaitList)"Waiting for the reviewed list to settle. No scroll is being repeated."
                    else "Checking whether ${seek.goal} stays visible; no tap.",ArrowIslandSessions.Phase.READING_SCREEN)
                option("Stop looking"){stopScrollSearch();discover("Stopped locating the control. ")}
                main.postDelayed({if(scrollSearch===seek && generation==id)guard{runScrollSearch(seek)}},350)
            }
            is DeviceScrollSearch.Step.Review -> {
                if(!presentDeviceReview(step.request,{result->
                    if(scrollSearch===seek && !seek.reply(result,now()))stopScrollSearch()
                },::valid,seek=seek))finish("No safe scroll review available. No further action sent.")
            }
        }
    }

    private fun reviewKeyboardRecovery(run:AgentPlan,step:AgentStep?,before:Policy.Page) {
        val index=run.index
        val session=deviceEngine.session() ?: return
        fun scoped()=plan===run && run.index==index && run.current==step && !guideOnly && !paused &&
            navigation==null && automation==null && panel?.isShown==true && arrived && now()<deadline &&
            deviceEngine.session()==session && allowed()
        if(!scoped() || (step!=null && keyboardRecoveryAt==index) || pendingDeviceOffer!=null || inFlight || !samePage(before)) {
            discover("Screen changed; no Back action sent. ");return
        }
        val observed=deviceEngine.observe()
        if(observed==null || !DeviceActionVerifier.recoverableKeyboard(observed) ||
            observed.packageName!=before.pkg || observed.windowId!=before.window){
            discover("No unambiguous focused Search keyboard. Hide it manually if needed. ");return
        }
        val request=DeviceActionRequest(sessionId=session,actionId=java.util.UUID.randomUUID().toString(),
            observationId=observed.id,targetPackage=pkg,type=DeviceActionType.DISMISS_KEYBOARD,
            expected=DeviceExpected(keyboardVisible=false), timeoutMs=4000)
        // A discovery request is a deliberate human choice on the current panel;
        // a planned recovery must never repropose Back after an uncertain dispatch.
        if(step!=null)keyboardRecoveryAt=index
        if(!presentDeviceReview(request,{},::scoped))
            discover("Keyboard review unavailable. No action sent. ")
    }

    /** Native Brain seam for the visible, user-selected Assist discovery session only.
     * Native review is rendered in the existing panel. No provider or JS can approve it. */
    private fun offerDeviceAction(request:DeviceActionRequest,done:(DeviceActionResult)->Unit,stillActive:()->Boolean={true}):Boolean {
        if(!assistDiscoveryActive() || scrollSearch!=null)return false
        return presentDeviceReview(request,done,stillActive)
    }

    /** Correct or separately review Enter on only the user's still-visible verified native Search. */
    private fun reviewOwnedEdit(change:String="",submit:Boolean=false):Boolean {
        val grant=ownedSearch ?: return false
        val handler=ownedHandler ?: return false
        val run=plan ?: return false
        val session=deviceEngine.session() ?: return false
        val epoch=windowRevision
        fun inScope()=plan===run && run.done && navigation==null && scrollSearch==null && demonstration==null &&
            ownedSearch===grant && windowRevision==epoch && deviceEngine.session()==session &&
            !guideOnly && !paused && panel?.isShown==true && allowed() && now()<deadline
        if(inFlight || pendingDeviceOffer!=null || !inScope() || searchHandler()!=handler)return false
        val observed=deviceEngine.observe() ?: return false
        val request=(if(submit)grant.submitProposal(session,epoch,observed,now())
            else grant.proposal(session,epoch,observed,change,now())) ?: return false
        val target=request.targetElementId ?: return false
        val previous=request.arguments["previous"] ?: return false
        if(!DeviceScreenObservation.matchesCurrentSearchText(this,pkg,observed,target,previous,::inScope)){forgetOwned();return false}
        // The exact grant is consumed before dispatch. A legitimate IME hide may
        // emit a Window-State event; after submission verify only within the original
        // still-selected app/install/window. Do not restore the old grant on success.
        fun provingSubmit()=submit && plan===run && deviceEngine.session()==session &&
            navigation==null && scrollSearch==null && demonstration==null && !guideOnly && !paused &&
            panel?.isShown==true && allowed() && now()<deadline && searchHandler()==handler &&
            AgentScreen.focused(this,pkg)?.windowId==observed.windowId
        val shown=presentDeviceReview(request,{ if(ownedSearch===grant)forgetOwned() },::inScope,grant,epoch,
            verifyScope=if(submit)::provingSubmit else ::inScope)
        if(shown && submit)resultReceipt=null
        if(!shown && ownedSearch===grant)forgetOwned()
        return shown
    }

    private fun presentDeviceReview(request:DeviceActionRequest,done:(DeviceActionResult)->Unit,stillActive:()->Boolean,
                                    edit:DeviceOwnedSearch?=null,editEpoch:Long=-1,
                                    verifyScope:()->Boolean=stillActive,seek:DeviceScrollSearch?=null):Boolean {
        val run=plan ?: return false
        if(inFlight || pendingDeviceOffer!=null || !stillActive())return false
        if(request.type !in setOf(DeviceActionType.TAP,DeviceActionType.TYPE_TEXT,DeviceActionType.SCROLL_FORWARD,
                DeviceActionType.SCROLL_BACKWARD,DeviceActionType.SCROLL_LEFT,DeviceActionType.SCROLL_RIGHT,
                DeviceActionType.PLAY_MEDIA,DeviceActionType.PAUSE_MEDIA,DeviceActionType.BACK,
                DeviceActionType.DISMISS_KEYBOARD) && !(DeviceOwnedSearch.requiresGrant(request.type) && edit!=null))return false
        val review=deviceEngine.stage(request,edit,editEpoch) ?: return false
        val element=review.before.elements.singleOrNull{it.id==request.targetElementId}
        if(request.targetElementId!=null && element==null)return false
        val target=element?.let{
            if(it.scrollable && review.before.elements.count{e->e.scrollable}>1)
                it.role+" ("+it.resourceId+")"
            else it.label.ifBlank {it.role}
        } ?: "current app"
        val text=request.arguments["text"]?.let{" · enter “"+it+"”"}.orEmpty()
        val objective=scrollSearch?.let{"Find ${it.goal} · ${it.confirmedScrolls}/3 verified scrolls.\n"}.orEmpty()+journey?.let{it.progress+"\n"}.orEmpty()+navigationGoal?.let{"Goal: $it · $navigationProofs verified steps.\n"}.orEmpty()
        // Native review is staged above. A proposal alone has neither user approval nor input.
        reviewCounts?.let { publishReviews(it.proposed()) }
        val scopedSeek=seek?.takeIf{it===scrollSearch && edit==null}
        val continuing=scopedSeek?.hasBoundedScroll(request,review.before,now())==true
        if(scopedSeek?.boundedScrollEnabled()==true && !continuing){deviceEngine.abandon(request);return false}
        val enroll=scopedSeek?.offersBoundedScroll(request,review.before,now())==true
        val direction=if(request.type==DeviceActionType.SCROLL_FORWARD)"down" else "up"
        val pane=element?.resourceId?.replace('_',' ').orEmpty()
        val id=page(if(continuing){
            objective+"Scrolling $direction in $pane in 1.5 seconds. Stop cancels all remaining scrolls. Nothing will be tapped."
        }else if(edit!=null){
            val previous=request.arguments.getValue("previous")
            if(request.type==DeviceActionType.SUBMIT_SEARCH)
                "Submit just your previously verified search “$previous” in $pkg using Android’s focused Search action? Matching visible results will be checked locally; no result will be opened."
            else if(request.type==DeviceActionType.CLEAR_TEXT)"Clear just your previously verified search “$previous” in $pkg? No search will be submitted."
            else "Replace your verified search “$previous” with “${request.arguments.getValue("text")}” in $pkg? No search will be submitted."
        } else if(request.type==DeviceActionType.DISMISS_KEYBOARD)
            "Hide the visible keyboard in $pkg using Android Back? No text is submitted. The original step stays pending."
            else objective+"Review "+request.type.name.lowercase(java.util.Locale.ROOT)+" · "+target+text+
                (if(enroll)". Approve once, or allow at most 3 verified $direction scrolls in $pane for this search only (up to 45 seconds). No taps."
                 else ". Approve only this action."),
            activeReceipt=true)
        reviewWindow=DeviceActionVerifier.ReviewWindow.forAction(request,review.before,SystemClock.uptimeMillis())
        pendingDeviceOffer=request;deviceOfferCallback=done;deviceOfferDispatched=false
        fun dispatch(scrollScope:DeviceScrollSearch?,buttonPress:Boolean){
            if(id!=generation || pendingDeviceOffer!==request || !stillActive())return
            if(edit!=null && (edit!==ownedSearch || ownedHandler==null || searchHandler()!=ownedHandler)){
                cancelDeviceOffer("The selected search handler changed");discover("Search identity changed. Nothing edited. ");return
            }
            if(buttonPress)reviewCounts?.let { publishReviews(it.approved()) } // count taps, not preauthorized continuations
            navigation?.nativeApproved(request.actionId)
            val verification=page("Approval received. Checking whether Android accepts the reviewed step…",
                ArrowIslandSessions.Phase.EXECUTING,activeReceipt=true)
            val started=now()
            fun validScope()=pendingDeviceOffer===request && plan===run && !paused && !guideOnly &&
                panel?.isShown==true && generation==verification && now()<deadline && allowed()
            fun valid()=validScope() && stillActive()
            val startUptime=SystemClock.uptimeMillis()
            // Subscribe only after the visible approval. Android queues accessibility
            // events on this service's main thread. No collector or verifier exists
            // until the actual native dispatch acknowledges the action.
            val collectScrollProof=scrollEvents.begin(valid() && DeviceActionVerifier.scrollSignalTarget(request,review.before)!=null)
            val dispatched=if(scrollScope==null)deviceEngine.nativeReviewAccepted(review,::valid)
                else deviceEngine.boundedScrollAccepted(review,scrollScope){valid() && scrollSearch===scrollScope}
            deviceOfferDispatched=dispatched.executed
            if(dispatched.executed){
                reviewLatency?.acknowledged(now())
                navigation?.nativeDispatched(request.actionId)
                reviewCounts?.let { publishReviews(it.dispatched()) }
            }
            if(dispatched.status!=DeviceStatus.EXECUTED_UNVERIFIED){finishDeviceOffer(dispatched);discover(dispatched.reason+" ");return}
            inFlight=true
            updateTaskPhase("verifying")
            val poll=deviceEngine.poll(review,started)
            if(collectScrollProof && poll.acceptsScrollSignals()){
                scrollProofHint={event->if(validScope() && inFlight){
                    poll.scrollEvent(event.packageName?.toString(),event.windowId,event.className?.toString(),
                        event.fromIndex,event.toIndex,event.itemCount,event.scrollDeltaY,
                        event.eventTime,startUptime,SystemClock.uptimeMillis(),now())
                }}
            }
            // The early sample hint uses the existing scoped service/content event; no new
            // observation permission. Never read event text or event.source.
            val hint=DeviceActionVerifier.FirstSampleHint(pkg,review.before.windowId,SystemClock.uptimeMillis())
            lateinit var proofRead:Runnable
            fun scheduleProof(delay:Long){
                nextProofRead?.let(main::removeCallbacks)
                nextProofRead=proofRead;main.postDelayed(proofRead,delay)
            }
            fun tick(){
                if(pendingDeviceOffer!==request)return
                hint.stop()
                verificationHint=null
                nextProofRead=null
                if(!validScope() || !verifyScope() || !inFlight){
                    // Input may already have been dispatched. End this session, without retrying.
                    end("Navigation interrupted during verification")
                    return
                }
                val local=review.before.localTabWords
                val observed=if(local==null)deviceEngine.observe() else deviceEngine.observeAuthoredTab(local){validScope() && verifyScope()}
                if(reviewWindow?.foreground(observed?.windowId ?: AgentScreen.focused(this,pkg)?.windowId)==false){
                    end("The original reviewed window is no longer active. No repeat was attempted");return
                }
                val result=poll.sample(observed,now())
                if(result==null)scheduleProof(400L)
                else {
                    inFlight=false
                    if(result.status==DeviceStatus.VERIFIED && result.executed && result.verified) {
                        count++
                        reviewCounts?.let { publishReviews(it.verified()) }
                    }
                    if(scopedSeek!=null && scrollSearch===scopedSeek)scopedSeek.onVerifiedPoll(request,result,poll)
                    finishDeviceOffer(result)
                    discover(if(edit!=null && DeviceOwnedSearch.edited(request.type) && result.executed && result.verified)
                        "Edited search field verified. Arrow did not press Submit. " else result.reason+" ")
                }
            }
            proofRead=Runnable{
                if(pendingDeviceOffer===request && nextProofRead===proofRead)guard{tick()}
            }
            verificationHint={ event->
                // tick() rechecks full live authorization before reading any tree.
                if(pendingDeviceOffer===request && nextProofRead===proofRead){
                    hint.earlierDelay(event.packageName?.toString(),event.windowId,event.eventTime,SystemClock.uptimeMillis())
                        ?.let(::scheduleProof)
                }
            }
            scheduleProof(400L)
        }
        if(continuing && scopedSeek!=null){
            // Expose a cancellable countdown between verified steps; it cannot outlive this card,
            // session or task. The engine independently consumes a fresh, narrowly typed lease.
            main.postDelayed({if(generation==id && pendingDeviceOffer===request && scrollSearch===scopedSeek)
                guard{dispatch(scopedSeek,false)}},1500)
        }else{
            option("Approve device action once"){dispatch(null,true)}
            if(enroll && scopedSeek!=null)option("Allow up to 3 scrolls for this search"){
                if(scrollSearch===scopedSeek && stillActive() &&
                    scopedSeek.enableBoundedScrollFromUser(request,review.before,now()))dispatch(scopedSeek,true)
                else {cancelDeviceOffer("Scoped consent expired");discover("Review the current list again. ")}
            }
        }
        option("Cancel device action"){cancelDeviceOffer("Review cancelled");discover()}
        main.postDelayed({if(generation==id && pendingDeviceOffer===request){cancelDeviceOffer("Review expired");discover()}},12000)
        return true
    }

    /** Local speech in an already visible user-selected Assist session. Resolve
     * a goal only. Every input still passes through offerDeviceAction and native review. */
    private fun beginLiveGoal(phrase:String,scope:VoiceChoiceCohort.Scope,
        reply:java.util.function.Consumer<java.util.function.BooleanSupplier?>):Runnable? {
        if(!BuddyVoiceChoice.planEligible(phrase))return null
        val position=DeviceBrain.relativeTab(phrase)
        val direct=DeviceBrain.spoken(phrase)
        val named=DeviceBrain.observedTabWords(phrase)
        val remembered=if(direct==null && position==null && destinationMemory.enabled())
            destinations.localReference(phrase,scope.session,offlineSelection,now(),scope.window) else null
        val requested=direct ?: remembered ?: named
        if(requested==null && position==null)return null
        var binding:VoiceChoiceCohort.Binding?=null
        val destination=if(requested in DeviceBrain.goals && position==null)checkNotNull(requested) else {
            val sample=voiceChoiceSample()?.takeIf{it.first==scope} ?: return null
            val group=VoiceChoiceCohort.Binding.create(scope.session,scope.pkg,sample.second)
            val existing=if(position!=null)group?.relative(position,sample.second)
                else group?.labels?.singleOrNull{it.equals(requested,true)&&group.structuralName(it)}
            if(existing==null && named!=null && position==null && remembered==null && voiceChoiceScope()==scope && voiceFinish==null){
                // Never grant bespoke caption inspection just from an ASR transcript.
                if(!previewObservedTab(named,allowAuthored=true))return null
                return watchLiveGoal(scope,reply)
            }
            binding=group
            existing ?: return null
        }
        if(voiceChoiceScope()!=scope || voiceFinish!=null)return null
        startNavigation(destination,offlineSelection,nomination=binding)
        if(navigation==null)return null
        return watchLiveGoal(scope,reply)
    }

    private fun watchLiveGoal(scope:VoiceChoiceCohort.Scope,reply:java.util.function.Consumer<java.util.function.BooleanSupplier?>):Runnable {
        val turn=LiveNavigation(scope,now())
        val listener:(Boolean)->Unit={verified ->
            // Let the terminal review card settle before capturing its generation.
            terminalReplies.post {
                val ok=verified && turn.finish(true,voiceChoiceScope(),now())
                reply.accept(if(ok)java.util.function.BooleanSupplier{turn.consume(voiceChoiceScope(),now())} else null)
            }
        }
        voiceFinish=listener
        return Runnable {
            if(voiceFinish===listener)end("Buddy cancelled navigation")
        }
    }

    /** Ephemeral Buddy search. Reuses the native policy and never sends a global key. */
    internal class AppSearch(private val owner:PhoneAgentService,private val plan:VoiceAppSearch.Plan?,
        private val window:Int,private val stop:Long,private val epoch:Long,
        private val pkg:String=checkNotNull(plan).target.app.packageName,
        private val input:VoiceAppSearch=checkNotNull(plan).input,
        private val scoped:()->Boolean={true}):AgentRuntime.Editor,NativeSearchExit {
        private var reason:SearchExit?=null
        override fun failure()=reason
        private fun stop(why:SearchExit):EditorState { reason=why;return EditorState.STOP }

        private val engine=DeviceEngine(owner)
        private val start=owner.now()
        private val lease=owner.armSearch(pkg,window)
        private var lastWitness:AgentSearchResultCheck.Witness?=null
        private val readiness=SearchReadiness()
        private var review:DeviceEngine.Review?=null
        private var poll:DeviceActionVerifier.Poll?=null
        private var revision=owner.launchWindowRevision
        private var opened=false
        private var previous:DeviceObservation?=null
        private var attempts=0
        private var ended=false
        private var typed=false
        private var submitted=false
        private var submitFrame:DeviceObservation?=null
        private var receipt:DeviceOwnedSearch?=null
        override fun close(){owner.releaseSearch(lease);lastWitness=null;ended=true;review=null;poll=null;previous=null;submitFrame=null;receipt?.clear();receipt=null;engine.stop()}
        private fun active()=!ended && owner.searchLease===lease && lease.valid(owner.now()) && live===owner && owner.plan==null && owner.readEpoch==epoch &&
            owner.now()-start in 0L until 40_000L && stop==ArrowIslandSessions.stopEpoch() && owner.allowed()
        private fun current()=active() && scoped() && (plan==null || DeviceVoiceLaunch.installedGuide(owner,plan.target)!=null) &&
            AgentScreen.focused(owner,pkg)?.windowId==window && AgentScreen.windowContext(owner,pkg)?.multiWindow==false
        private fun matches(frame:DeviceObservation)=frame.packageName==pkg && frame.windowId==window &&
            !frame.protected && !frame.multiWindow && current()
        private fun stage(frame:DeviceObservation):EditorState {
            val req=input.request(engine.session() ?: return EditorState.STOP,frame,!opened) ?: return EditorState.STOP
            if(req.type==DeviceActionType.TYPE_TEXT && !empty(frame,req))return EditorState.STOP
            if(!matches(frame))return EditorState.STOP
            revision=owner.launchWindowRevision
            review=engine.stage(req) ?: return EditorState.STOP
            return if(req.type==DeviceActionType.TYPE_TEXT)EditorState.TYPE else EditorState.OPEN
        }
        private fun empty(frame:DeviceObservation,req:DeviceActionRequest)=DeviceScreenObservation.matchesCurrentSearchText(
            owner,pkg,frame,req.targetElementId ?: "", "",::active)
        private fun unchanged(frame:DeviceObservation):Boolean {
            val id=frame.elements.singleOrNull{it.editable}?.id ?: return false
            return DeviceScreenObservation.matchesCurrentSearchText(owner,pkg,frame,id,input.words,::active)
        }
        override fun confirm():Boolean=runCatching {
            val item=review ?: return false
            review=null
            if(!current() || revision!=owner.launchWindowRevision){reason=SearchExit.FOCUS;return false}
            val submit=submitFrame
            submitFrame=null
            if(submit!=null && (!typed || submitted || input.draft || !unchanged(submit)))return false
            val started=owner.now()
            val dispatched=engine.nativeReviewAccepted(item){ active() && revision==owner.launchWindowRevision }
            if(!dispatched.executed || dispatched.status!=DeviceStatus.EXECUTED_UNVERIFIED){reason=SearchExit.REVIEW;return false}
            when {
                submit!=null->submitted=true
                item.request.type==DeviceActionType.TAP->opened=true
                else->poll=engine.poll(item,started)
            }
            attempts=0;previous=null;lastWitness=null;readiness.reset()
            true
        }.getOrDefault(false)
        private fun advance():EditorState {
            if(!current())return stop(SearchExit.FOCUS)
            if(review!=null)return stop(SearchExit.REVIEW)
            if(++attempts>32)return stop(SearchExit.TIME)
            if(engine.session()==null && !engine.startFromNativeUser(pkg,::active))return EditorState.STOP
            val frame=engine.observe()?.takeIf(::matches) ?: return EditorState.STOP
            val verifier=poll
            // Some UIs publish a loading indicator while keeping the old result tree and search
            // button alive. Wait passively; never submit again because a request is slow.
            if(!readiness.ready(frame.loading,frame.createdAtMs)){
                previous=null;lastWitness=null
                return EditorState.WAIT
            }
            if(verifier!=null){
                val proof=verifier.sample(frame,owner.now()) ?: return EditorState.WAIT
                if(!proof.verified || "approved_field_value_matches" !in proof.evidence ||
                    "confirmed_on_second_sample" !in proof.evidence)return stop(SearchExit.PROOF)
                poll=null
                typed=true
                attempts=0;readiness.reset()
                if(input.draft)return EditorState.TYPED
                revision=owner.launchWindowRevision
                val page=AgentScreen.scan(owner,pkg,strictResourceOwner=true)
                if(page!=null && !page.loading && page.window==window && current())
                    receipt=DeviceOwnedSearch.verified(engine.session(),page,input.words,revision,owner.now(),submitOnly=true)
                return EditorState.WAIT
            }
            if(typed){
                val hit=DeviceScreenObservation.inlineResult(owner,pkg,frame,input.words,::active)
                val old=previous
                val priorWitness=lastWitness
                lastWitness=hit;previous=if(hit!=null)frame else null
                if(hit!=null && hit==priorWitness && old!=null && old.id!=frame.id && old.fingerprint==frame.fingerprint &&
                    old.bounds==frame.bounds && old.rotation==frame.rotation && frame.createdAtMs-old.createdAtMs>=250L)
                    return if(hit.empty)stop(SearchExit.EMPTY) else EditorState.RESULTS
                if(!submitted && hit==null && readiness.clearSamples>=2){
                    val req=input.submitButton(engine.session() ?: return EditorState.STOP,frame)
                    if(req!=null && unchanged(frame) && matches(frame)){
                        revision=owner.launchWindowRevision
                        review=engine.stage(req)?.copy(beforeTap={ current() && unchanged(frame) })
                            ?: return EditorState.STOP
                        submitFrame=frame
                        return EditorState.SUBMIT
                    }
                    if(req==null && revision==owner.launchWindowRevision && unchanged(frame) && matches(frame)){
                        val enter=receipt?.submitProposal(engine.session(),revision,frame,owner.now())
                        if(enter!=null){
                            review=engine.stage(enter,receipt,revision) ?: return EditorState.STOP
                            submitFrame=frame
                            return EditorState.SUBMIT
                        }
                    }
                    if(readiness.clearSamples>=7)return if(unchanged(frame))EditorState.TYPED else EditorState.STOP
                }
                return EditorState.WAIT
            }
            val results=plan?.handler!=null
            if(!results && !opened)return stage(frame)
            val witness=if(results)DeviceScreenObservation.matchesSearchHandoff(owner,checkNotNull(plan),frame,::active) else null
            val priorWitness=lastWitness
            lastWitness=witness
            val match=if(results)witness!=null
                else input.request(engine.session() ?: return EditorState.STOP,frame,false)!=null
            val last=previous
            previous=if(match)frame else null
            if(!match || (results && witness!=priorWitness) || last==null || last.id==frame.id || last.fingerprint!=frame.fingerprint ||
                last.bounds!=frame.bounds || last.rotation!=frame.rotation || frame.createdAtMs-last.createdAtMs<250L)return EditorState.WAIT
            return if(results && witness?.empty==true)stop(SearchExit.EMPTY) else if(results)EditorState.RESULTS else stage(frame)
        }
        override fun sample():EditorState {
            val state=runCatching{advance()}.getOrDefault(EditorState.STOP)
            if(state in setOf(EditorState.STOP,EditorState.RESULTS,EditorState.TYPED))close()
            return state
        }
    }

    /** A single-purpose session. Only a visible Buddy review can consume the staged action. */
    internal class LaunchedTab(private val owner:PhoneAgentService,private val target:DeviceVoiceLaunch.Target,
        private val window:Int,private val words:String,private val scope:DeviceVoiceLaunch.GuideScope,
        private val epoch:Long,private val stop:Long) {
        private val pkg=target.app.packageName
        private val engine=DeviceEngine(owner)
        private var authored:LocalTabWords?=null
        private var staged:DeviceEngine.Review?=null
        private var poll:DeviceActionVerifier.Poll?=null
        private var initial:DeviceObservation?=null
        private var consumed=false
        private val revision=owner.launchWindowRevision
        private fun active()=live===owner && owner.plan==null && owner.readEpoch==epoch &&
            revision==owner.launchWindowRevision && stop==ArrowIslandSessions.stopEpoch() && owner.allowed()
        private fun current()=active() && scope.matches(owner.now(),DeviceVoiceLaunch.installedGuide(owner,target),
            buddyForegroundWindow(pkg),AgentScreen.windowContext(owner,pkg),ArrowIslandSessions.stopEpoch())
        private fun observe():DeviceObservation? {
            val local=authored
            return if(local==null)engine.observe() else engine.observeAuthoredTab(local,::active)
        }
        fun prepare():Boolean {
            if(initial!=null || consumed || !current() || !engine.startFromNativeUser(pkg,::active))return false
            val session=engine.session() ?: return false
            if(DevicePublicNavigation.goal(words)==null)
                authored=LocalTabWords.reviewed(words,session,pkg,window,revision,stop,owner.now()) ?: return false
            val before=observe() ?: return false
            val tab=LaunchTab.target(before,pkg,window,words) ?: return false
            if(!current())return false
            initial=before
            if(!tab.selected){
                val request=DeviceActionRequest(sessionId=session,actionId=java.util.UUID.randomUUID().toString(),
                    observationId=before.id,targetPackage=pkg,type=DeviceActionType.TAP,targetElementId=tab.id,
                    expected=DeviceExpected(selectedElement=tab.label))
                staged=engine.stage(request) ?: return false
            }
            return true
        }
        fun needsTap()=staged!=null
        fun confirm():Boolean=runCatching {
            val review=staged ?: return false
            if(consumed)return false
            consumed=true
            if(!current())return false
            val started=owner.now()
            val receipt=engine.nativeReviewAccepted(review,::active)
            if(!receipt.executed || receipt.status!=DeviceStatus.EXECUTED_UNVERIFIED)return false
            poll=engine.poll(review,started)
            true
        }.getOrDefault(false)
        enum class State { WAIT, VERIFIED, STOP }
        fun sample():State=runCatching {
            val before=initial ?: return State.STOP
            if(!current())return State.STOP
            val after=observe() ?: return State.STOP
            if(!current())return State.STOP
            if(staged==null){
                initial=null
                return if(LaunchTab.alreadySelected(before,after,pkg,window,words))State.VERIFIED else State.STOP
            }
            val verifier=poll ?: return State.STOP
            val proof=verifier.sample(after,owner.now()) ?: return State.WAIT
            initial=null
            if(proof.verified && proof.status==DeviceStatus.VERIFIED && "selection_changed" in proof.evidence &&
                "confirmed_on_second_sample" in proof.evidence && LaunchTab.target(after,pkg,window,words)?.selected==true)
                State.VERIFIED else State.STOP
        }.getOrDefault(State.STOP)
    }

    companion object {
        private var live:PhoneAgentService?=null
        private var report=""
        private val shortcutApps=LearnedRoutes.apps
        private fun shortcutPrefs(c:Context)=c.getSharedPreferences("arrow_verified_shapes",Context.MODE_PRIVATE)
        private fun appVersion(c:Context,pkg:String)=runCatching {
            c.packageManager.getPackageInfo(pkg,0).longVersionCode
        }.getOrNull()
        fun verifiedShortcut(c:Context,pkg:String):String? {
            if(pkg !in shortcutApps)return null
            val version=appVersion(c,pkg) ?: return null
            val raw=shortcutPrefs(c).getString(pkg,null) ?: return null
            return AgentShortcutProof.fromRecord(raw, version, System.currentTimeMillis())
        }
        fun forgetVerifiedShortcut(c:Context,pkg:String):Boolean =
            pkg in shortcutApps && shortcutPrefs(c).edit().remove(pkg).commit()

        fun available(c:Context)=Build.VERSION.SDK_INT>=33 && ArrowShortcutOverlayService.available(c)
        // In-process native API; no screen tree, coordinates or approval tokens exported through Expo.
        // Compound speech is restricted to complete public goals, not arbitrary commands.
        @JvmStatic fun proposeLocalJourney(phrase:String):Boolean {
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper() || !service.canNavigate())return false
            NavigationJourney.correction(phrase)?.let { correction ->
                val pending=service.journeyReview ?: return false
                if(!service.sourceCurrent(pending.source))return false
                val index=if(correction.ordinal<0)pending.goals.lastIndex else correction.ordinal
                val revised=pending.replace(index,correction.label,service.itineraryScope(),service.generation,service.now()) ?: return false
                // New preview, never run or overwrite the named original.
                return service.previewJourney(revised)
            }
            val spoken=NavigationJourney.spoken(phrase)
            if(spoken!=null)return service.previewJourney(spoken)
            NavigationJourney.observedTabOrder(phrase)?.let{return service.previewLocalObservedOrder(it)}
            val name=NavigationJourney.requestedName(phrase) ?: return false
            val source=LearnedRoutes.namedTabs(service,service.pkg,name) ?: return false
            val tabs=VerifiedRoute.tabOrder(source.shape) ?: return false
            return service.previewJourney(tabs,source)
        }
        // Only a final phrase from the on-device recognizer can open a named/multi-step
        // learning preview. A remote recognizer/model may still propose a reviewed
        // single public destination; it cannot implicitly select a personal workflow.
        // Before asking to inspect, identify the current reviewed app/window from
        // scope metadata only. The later consent must still match this exact owner.
        @JvmStatic @JvmName("offerVoiceChoiceScope")
        internal fun offerVoiceChoiceScope():VoiceChoiceCohort.Scope?=runCatching {
            val service=live ?: return null
            if(Looper.myLooper()!=Looper.getMainLooper())return null
            service.voiceChoiceScope()
        }.getOrNull()

        @JvmStatic @JvmName("captureVoiceChoice")
        internal fun captureVoiceChoice(expected:VoiceChoiceCohort.Scope):VoiceChoiceCohort?=runCatching {
            val service=live ?: return null
            if(Looper.myLooper()!=Looper.getMainLooper()||service.voiceChoiceScope()!=expected)return null
            val (scope,observed)=service.voiceChoiceSample() ?: return null
            if(scope!=expected)return null
            VoiceChoiceCohort.capture(scope,observed,service.now())
        }.getOrNull()

        // The earlier independently accepted local inspection is the only
        // caller. Snapshot the currently empty native editor, not its content.
        @JvmStatic @JvmName("captureVoiceSearchDraft")
        internal fun captureVoiceSearchDraft(expected:VoiceChoiceCohort.Scope,words:String):VoiceSearchDraft?=runCatching{
            val service=live ?: return null
            if(Looper.myLooper()!=Looper.getMainLooper()||service.voiceChoiceScope()!=expected)return null
            val page=AgentScreen.scan(service,expected.pkg) ?: return null
            if(service.voiceChoiceScope()!=expected)return null
            VoiceSearchDraft.capture(expected,page,words,service.now())
        }.getOrNull()

        @JvmStatic @JvmName("authorizeVoiceSearchDraft")
        internal fun authorizeVoiceSearchDraft(draft:VoiceSearchDraft):Boolean=runCatching{
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            val scope=service.voiceChoiceScope() ?: return false
            val page=AgentScreen.scan(service,scope.pkg) ?: return false
            service.voiceChoiceScope()==scope && draft.authorize(scope,page,service.now())
        }.getOrDefault(false)

        @JvmStatic @JvmName("reviewVoiceSearchDraft")
        internal fun reviewVoiceSearchDraft(draft:VoiceSearchDraft,reply:String):Boolean=runCatching{
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            val scope=service.voiceChoiceScope() ?: return false
            val page=AgentScreen.scan(service,scope.pkg) ?: return false
            if(service.voiceChoiceScope()!=scope)return false
            val step=draft.result(reply,scope,page,service.now()) ?: return false
            service.previewSearchDraft(step,draft)
        }.getOrDefault(false)

        @JvmStatic @JvmName("authorizeVoiceChoice")
        internal fun authorizeVoiceChoice(cohort:VoiceChoiceCohort):Boolean=runCatching {
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            val (scope,observed)=service.voiceChoiceSample() ?: return false
            cohort.authorizeSend(scope,observed,service.now())
        }.getOrDefault(false)

        @JvmStatic @JvmName("reviewVoiceChoice")
        internal fun reviewVoiceChoice(cohort:VoiceChoiceCohort,label:String):Boolean=runCatching{
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            service.previewVoiceChoice(cohort,label)
        }.getOrDefault(false)

        @JvmStatic @JvmName("reviewVoiceMilestones")
        internal fun reviewVoiceMilestones(cohort:VoiceChoiceCohort,goals:List<String>):Boolean=runCatching{
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            service.previewVoiceMilestones(cohort,goals)
        }.getOrDefault(false)

        @JvmStatic fun proposeSearchDraft(raw:String):Boolean {
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            val draft=ObservedSearchDraft.authored(raw) ?: return false
            return live?.previewSearchDraft(draft)==true
        }
        @JvmStatic @JvmName("liveNavigation")
        internal fun liveNavigation(phrase:String,cohort:VoiceChoiceCohort?,proposed:List<String>?,
            reply:java.util.function.Consumer<java.util.function.BooleanSupplier?>):Runnable? {
            if(Looper.myLooper()!=Looper.getMainLooper())return null
            val service=live ?: return null
            if(service.voiceFinish!=null || service.journey!=null || service.journeyReview!=null)return null
            val scope=service.voiceChoiceScope() ?: return null
            val reviewed=if(cohort!=null){
                val goals=proposed ?: return null
                if(goals.size==1)service.previewVoiceChoice(cohort,goals.single())
                else service.previewVoiceMilestones(cohort,goals)
            } else {
                DeviceScrollSearch.spokenDirection(phrase)?.let{return service.beginLiveScroll(it,scope,reply)}
                val goals=NavigationJourney.spoken(phrase)
                if(goals!=null)service.previewJourney(goals)
                else NavigationJourney.observedTabOrder(phrase)?.let{service.previewLocalObservedOrder(it,liveTurn=true)}
                    ?: return service.beginLiveGoal(phrase,scope,reply)
            }
            return if(reviewed)service.watchLiveGoal(scope,reply) else null
        }
        /** Voice history is local, explicitly opted-in and revocable independently of Assist. */
        @JvmStatic fun setBuddyNavigationHistory(enabled:Boolean){
            val service=live ?: return
            if(Looper.myLooper()!=Looper.getMainLooper())return
            if(!enabled){service.destinations.clear();service.menuMemory.clear();service.runtimeHints.clear()}
            service.destinationMemory.enable(enabled)
        }
        @JvmStatic fun forgetBuddyNavigationHistory(){
            val service=live ?: return
            if(Looper.myLooper()!=Looper.getMainLooper())return
            service.destinationMemory.forget()
            service.destinations.clear();service.menuMemory.clear();service.runtimeHints.clear()
        }
        @JvmStatic fun proposeNavigation(phrase: String,localVoice:Boolean): Boolean {
            val service = live ?: return false
            if (Looper.myLooper()!=Looper.getMainLooper()) return false
            if(localVoice && DeviceOwnedSearch.submitRequested(phrase))return service.reviewOwnedEdit(submit=true)
            if(localVoice)DeviceOwnedSearch.correction(phrase)?.let { if(service.reviewOwnedEdit(it))return true }
            DeviceBrain.replacement(phrase)?.let { return service.replaceChoosingNavigation(it) }
            if (!service.canNavigate()) return false
            if(localVoice){
                DeviceScrollSearch.spokenDirection(phrase)?.let{return service.offerSpokenScroll(it)}
                DeviceScrollSearch.spoken(phrase)?.let { return service.previewScrollSearch(it) }
                DeviceBrain.VisibleAlternative.parse(phrase)?.let { return service.previewConditional(it) }
                if(proposeLocalJourney(phrase))return true
                DeviceBrain.observedTabWords(phrase)?.let{return service.previewObservedTab(it,allowAuthored=true)}
            }
            // A direct spoken public destination defaults to on-device. A follow-up
            // inherits only a still-valid, previously reviewed provider identity.
            val destination = DeviceBrain.spoken(phrase)?.let { it to service.offlineSelection }
                ?: service.destinations.takeIf{service.destinationMemory.enabled()}?.followUp(phrase,service.deviceEngine.session() ?: return false,
                    listOfNotNull(service.offlineSelection,PhonePlanning.selection()),service.now(),service.discoveryWindow()) ?: return false
            if(destination.first !in DeviceBrain.goals){
                // Memory names the goal, not a control or approval. Local follow-ups must
                // resolve it from the current native group's fresh registration once more.
                return localVoice && destination.second===service.offlineSelection && service.previewObservedTab(destination.first)
            }
            service.guard { service.previewNavigation(destination.first,local=destination.second===service.offlineSelection) }
            return true
        }

        // A native goal owns its observation handles and review slot for its lifetime.
        // Another native caller must not replace an observation or present a competing card.
        internal fun deviceEngineObservation():Pair<String,DeviceObservation>? {
            if(Looper.myLooper()!=Looper.getMainLooper())return null
            return live?.takeIf { it.navigation==null && it.demonstration==null && it.scrollSearch==null }?.readDiscoveryObservation()
        }
        internal fun offerDeviceEngineAction(request:DeviceActionRequest,done:(DeviceActionResult)->Unit):Boolean {
            if(Looper.myLooper()!=Looper.getMainLooper())return false
            return live?.takeIf { it.navigation==null && it.demonstration==null && it.scrollSearch==null }?.offerDeviceAction(request,done)==true
        }
        internal fun deviceEngineCapabilities(c:Context):List<DeviceCapability> =
            live?.deviceEngine?.capabilities() ?: listOf(DeviceCapability("semantic_observation",false,"Enable and start a selected-app Phone Agent session"))

        // Session opt-in only. No event filter changes, plans or raw data returned.
        // One metadata-only sample for the explicit Buddy launch check. This exposes
        // neither a package inventory nor screen contents; caller only tests the
        // expected package for the current reviewed intent. Do not widen read leases.
        /** Returns a one-use review proof. Any non-Arrow window-state transition
         * or loss of the exact foreground during this review revokes it, including
         * switching away and restoring the same window ID before confirmation. */
        @JvmStatic fun reviewBuddyMemoryWindow(pkg:String,window:Int):java.util.function.BooleanSupplier? {
            val owner=live ?:return null
            if(window<0||buddyForegroundWindow(pkg)!=window)return null
            val r=MemoryWindowReview(pkg,window,owner.readEpoch,ArrowIslandSessions.stopEpoch(),
                BuddyTaskContext.WindowReviewFence(owner.now()))
            owner.memoryReview=r
            owner.main.postDelayed({if(owner.memoryReview===r)owner.memoryReview=null},12_000L)
            return java.util.function.BooleanSupplier {
                val current=live===owner&&owner.memoryReview===r&&owner.readEpoch==r.epoch&&
                    ArrowIslandSessions.stopEpoch()==r.stop
                val accepted=r.gate.consume(owner.now(),current&&buddyForegroundWindow(pkg)==window,current)
                if(owner.memoryReview===r)owner.memoryReview=null
                accepted
            }
        }
        @JvmStatic fun invalidateBuddyMemoryReview(){live?.memoryReview=null}

        @JvmStatic fun buddyForegroundWindow(pkg:String):Int {
            val service=live ?: return -1
            if(Build.VERSION.SDK_INT<33 || Looper.myLooper()!=Looper.getMainLooper() ||
                service.plan!=null || !Policy.allowedPackage(pkg))return -1
            return runCatching {
                if(!service.allowed())return -1
                service.clearCache()
                val root=AgentScreen.focused(service,pkg) ?: return -1
                val id=root.windowId.takeIf { it>=0 } ?: return -1
                val context=AgentScreen.windowContext(service,pkg) ?: return -1
                if(context.multiWindow || context.keyboardVisible ||
                    AgentScreen.focused(service,pkg)?.windowId!=id)return -1
                id
            }.getOrDefault(-1)
        }
        // Created only during an approved sequence. Keep a local witness for the
        // same app and window, and never return screen contents to the planner.
        @JvmStatic fun routeResultProbe(pkg:String,query:String,window:Int):java.util.function.BooleanSupplier? {
            val service=live ?: return null
            if(pkg !in AgentSearchResultCheck.supported || !Policy.permittedQuery(query) ||
                window<0 || buddyForegroundWindow(pkg)!=window)return null
            val epoch=service.readEpoch
            val start=service.now()
            var proof:AgentSearchResultCheck?=null
            return java.util.function.BooleanSupplier {
                runCatching {
                    if(live!==service || epoch!=service.readEpoch || service.now()-start !in 1..4000 ||
                        buddyForegroundWindow(pkg)!=window)return@runCatching false
                    val page=AgentScreen.scan({AgentScreen.focused(service,pkg)?.takeIf{it.windowId==window}},
                        pkg,{AgentScreen.windowContext(service,pkg)?.takeUnless{it.multiWindow||it.keyboardVisible}})
                        ?: return@runCatching false
                    val check=proof ?: AgentSearchResultCheck(pkg,window,page.frame,query,start).also{proof=it}
                    check.sample(page,service.now())==AgentSearchResultCheck.Result.MATCH &&
                        live===service && epoch==service.readEpoch && buddyForegroundWindow(pkg)==window
                }.getOrDefault(false)
            }
        }
        /** Metadata only, for a short user-staged Android system PiP handoff. Never
         * infers the video subject, reads node text, takes a screenshot or injects a surface.
         * Unknown/private layouts, keyboards, dialogs and other windows reject the handoff. */
        @JvmStatic fun buddyPipWatchWindow(ownPipWindow: Int): Int = runCatching {
            val owner=live ?: return -1
            val pkg=AgentBuddyProof.packageName
            if(Build.VERSION.SDK_INT<34 || Looper.myLooper()!=Looper.getMainLooper() ||
                owner.plan!=null || !owner.allowed() || !WakeService.videoTopicsEnabled()) return -1
            owner.clearCache()
            val root=AgentScreen.focused(owner,pkg) ?: return -1
            val win=root.window ?: return -1
            val windows=owner.windows.filter { it.displayId==Display.DEFAULT_DISPLAY }
            if(windows.isEmpty() || windows.size>30 || windows.none{it.id==win.id} ||
                windows.any{ other ->
                    other.id!=win.id && when(other.type){
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION ->
                            !(other.isInPictureInPictureMode && ownPipWindow>=0 && other.id==ownPipWindow)
                        android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD -> true
                        else -> other.isActive || other.isFocused
                    }
                }) return -1
            // Reject obscuring same-window forms or sensitive nodes without looking at their contents.
            val scanStarted=SystemClock.elapsedRealtime()
            var player=false; var metadata=false
            val visited=java.util.HashSet<android.view.accessibility.AccessibilityNodeInfo>()
            val q=java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>();q.add(root)
            while(q.isNotEmpty()){
                val n=q.removeFirst()
                if(!visited.add(n) || visited.size>240 || n.windowId!=win.id || SystemClock.elapsedRealtime()-scanStarted>350L) return -1
                if(!n.isVisibleToUser)continue
                if(n.packageName?.toString()!=pkg || n.isPassword || n.isEditable || n.isAccessibilityDataSensitive) return -1
                val id=n.viewIdResourceName ?: ""
                if(id=="$pkg:id/player_view" || id=="$pkg:id/watch_player" || id=="$pkg:id/player_container")player=true
                if(id=="$pkg:id/watch_metadata" || id=="$pkg:id/watch_title" || id=="$pkg:id/player_title")metadata=true
                if(id.contains("sign_in",true) || id.contains("purchase",true) || id.contains("payment",true) ||
                    id.contains("dialog",true) || id.contains("checkout",true) || id.contains("credit_card",true))return -1
                val count=n.childCount
                if(count>80 || q.size+visited.size+count>240)return -1
                for(i in 0 until count){ val child=n.getChild(i) ?: return -1; q.add(child) }
            }
            if(player && metadata && live===owner && AgentScreen.focused(owner,pkg)?.windowId==win.id)win.id else -1
        }.getOrDefault(-1)

        private fun videoTitleTree(pkg:String,window:Int):AgentVideoTitleReader.Tree<android.view.accessibility.AccessibilityNodeInfo>{
            val prefix="$pkg:id/"
            return object:AgentVideoTitleReader.Tree<android.view.accessibility.AccessibilityNodeInfo>{
                override fun meta(n:android.view.accessibility.AccessibilityNodeInfo):AgentVideoTitleReader.Meta {
                    val raw=n.viewIdResourceName.orEmpty()
                    val id=if(raw.startsWith(prefix))raw.substring(prefix.length) else ""
                    return AgentVideoTitleReader.Meta(id,n.className?.toString().orEmpty(),
                        n.packageName?.toString()==pkg && n.windowId==window,n.isVisibleToUser,
                        !AgentVideoTitleReader.knownResourceOwner(raw,pkg) || n.isPassword || n.isEditable || n.inputType!=0 ||
                            (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive))
                }
                override fun childCount(n:android.view.accessibility.AccessibilityNodeInfo)=n.childCount
                override fun child(n:android.view.accessibility.AccessibilityNodeInfo,i:Int)=n.getChild(i,0)
                override fun title(n:android.view.accessibility.AccessibilityNodeInfo)=n.text
            }
        }
        /** Native reviewed Buddy only. Compare candidate without exposing or importing any
         * player text. Two passes on separate event-loop ticks are required by its caller.
         * A matching title proves neither public visibility nor audible playback. */
        @JvmStatic fun reviewedYouTubeTitle(window:Int,wanted:String,grant:java.util.function.BooleanSupplier):java.util.function.IntSupplier? {
            val initial=live ?:return null
            val pkg=AgentBuddyProof.packageName
            if(Build.VERSION.SDK_INT<34||!grant.asBoolean||window<0||!Policy.permittedQuery(wanted)||!canCheckYouTube()||
                buddyForegroundWindow(pkg)!=window)return null
            val epoch=initial.readEpoch;val start=initial.now();val stop=ArrowIslandSessions.stopEpoch()
            val tree=videoTitleTree(pkg,window)
            val gate=AgentVideoTitleReader.MatchGate(start)
            val fence=TitleWindowFence();initial.titleFence=fence
            initial.main.postDelayed({if(initial.titleFence===fence)initial.titleFence=null},3501L)
            fun authorized()=initial.titleFence===fence&&live===initial && initial.readEpoch==epoch && initial.plan==null && initial.allowed() &&
                ArrowIslandSessions.stopEpoch()==stop && grant.asBoolean && initial.now()-start in 0..3500L
            return java.util.function.IntSupplier {
                runCatching {
                    val tick=initial.now()
                    gate.sample(tick,authorized()&&buddyForegroundWindow(pkg)==window){
                    val root=AgentScreen.focused(initial,pkg)?.takeIf{it.windowId==window} ?:return@sample -1
                    // Non-blocking per-node lease check on the serialized main queue.
                    // Android permission/focus checks bracket each entire observation.
                    fun liveRead()=initial.titleFence===fence&&live===initial&&initial.readEpoch==epoch&&ArrowIslandSessions.stopEpoch()==stop&&
                        grant.asBoolean&&initial.now()-tick in 0..300L
                    val state=AgentVideoTitleReader.matchedPlayer(root,tree,::liveRead,wanted){node->
                        if(node.isEnabled&&node.isClickable)node.contentDescription else null
                    }
                    if(!authorized()||buddyForegroundWindow(pkg)!=window)-1 else state
                    }
                }.getOrDefault(-1).also{state->if(state!=0&&initial.titleFence===fence)initial.titleFence=null}
            }
        }

        @JvmStatic fun buddyVideoTopic():String? = runCatching {
            val owner=live ?: return null
            val pkg=AgentBuddyProof.packageName
            if(!WakeService.videoTopicsEnabled() || !canCheckYouTube())return null
            val window=buddyForegroundWindow(pkg)
            if(window<0)return null
            val epoch=owner.readEpoch
            val start=SystemClock.elapsedRealtime()
            fun alive()=live===owner && owner.readEpoch==epoch && WakeService.videoTopicsEnabled() &&
                SystemClock.elapsedRealtime()-start in 0..550
            val tree=videoTitleTree(pkg,window)
            fun sample():String? {
                if(!alive() || buddyForegroundWindow(pkg)!=window)return null
                val root=AgentScreen.focused(owner,pkg)?.takeIf { it.windowId==window } ?: return null
                return AgentVideoTitleReader.infer(root,tree,::alive,BuddyScene::title)
            }
            val topic=sample() ?: return null
            topic.takeIf { sample()==it && alive() && buddyForegroundWindow(pkg)==window }

        }.getOrNull()

        @JvmStatic fun canCheckYouTube(): Boolean {
            val service = live ?: return false
            return runCatching {
                // System/preinstalled and user-installed are treated identically ONLY
                // for this one pinned package and the opt-in boolean result below.
                VoiceLaunchController.officialYouTube(service.packageManager)
            }.getOrDefault(false)
        }

        @JvmStatic @JvmName("reviewPublicResult")
        internal fun reviewPublicResult(window:Int,kind:PublicResultStep.Kind,query:String):PublicReview?=runCatching{
            val owner=live ?: return null
            val app=if(kind==PublicResultStep.Kind.PLACE)WakeCommand.Target.MAPS else WakeCommand.Target.SPOTIFY
            val cmd=WakeCommand.search(app,query) ?: return null
            // buddyIntent resolves only; it verifies the Spotify App Link or installed system Maps
            // identity and exported component. This code does not fire that intent or send the query.
            val component=VoiceLaunchController.buddyIntent(owner,cmd)?.component?.takeIf{it.packageName==kind.pkg} ?: return null
            fun installStamp()=runCatching {
                @Suppress("DEPRECATION")
                val info=owner.packageManager.getPackageInfo(kind.pkg,0)
                Triple(info.applicationInfo?.uid ?: return@runCatching null,info.firstInstallTime,info.lastUpdateTime)
            }.getOrNull()
            val stamp=installStamp() ?: return null
            fun trusted()=installStamp()==stamp && VoiceLaunchController.buddyIntent(owner,cmd)?.component==component
            if(window<0 || buddyForegroundWindow(kind.pkg)!=window)return null
            val epoch=owner.readEpoch;val version=owner.generation;val stopStamp=ArrowIslandSessions.stopEpoch()
            val page=AgentScreen.scan(owner,kind.pkg,strictResourceOwner=true) ?: return null
            val selection=PublicResultStep.resolve(page,kind,query) ?: return null
            if(page.window!=window || live!==owner || epoch!=owner.readEpoch || version!=owner.generation ||
                buddyForegroundWindow(kind.pkg)!=window || ArrowIslandSessions.stopEpoch()!=stopStamp || !trusted())return null
            PublicReview(owner,selection,epoch,version,stopStamp,::trusted)
        }.getOrNull()

        @JvmStatic @JvmName("reviewChannel")
        internal fun reviewChannel(window: Int, video: Boolean, expected:String?): ChannelReview? =
            reviewedYouTube(window){page->AgentChannel.plan(page,video,expected)}

        @JvmStatic @JvmName("reviewVideoResult")
        internal fun reviewVideoResult(window:Int,pick:AgentChannel.ResultPick,expected:String):ChannelReview? =
            reviewedYouTube(window){page->AgentChannel.searchVideo(page,pick,expected)}

        @JvmStatic @JvmName("reviewNamedVideo")
        internal fun reviewNamedVideo(window:Int,expected:String,requestedTitle:String):ChannelReview? =
            reviewedYouTube(window){page->AgentChannel.searchNamedVideo(page,expected,requestedTitle)}

        @JvmStatic @JvmName("reviewPlayerBack")
        internal fun reviewPlayerBack(window:Int,subject:String,toChannel:Boolean):ChannelReview? =
            reviewedYouTube(window){page->AgentChannel.back(page,subject,toChannel)}

        @JvmStatic @JvmName("reviewPlayer")
        internal fun reviewPlayer(window:Int,stage:AgentChannel.Stage):ChannelReview? =
            reviewedYouTube(window){page->AgentChannel.player(page,stage)}

        private fun reviewedYouTube(window:Int,resolve:(Policy.Page)->AgentChannel?):ChannelReview? = runCatching {
            val owner = live ?: return null
            val pkg = AgentBuddyProof.packageName
            if (window < 0 || buddyForegroundWindow(pkg) != window || !canCheckYouTube()) return null
            val epoch = owner.readEpoch
            val generation = owner.generation
            val stopStamp=ArrowIslandSessions.stopEpoch()
            fun installStamp()=runCatching {
                @Suppress("DEPRECATION") val app=owner.packageManager.getPackageInfo(pkg,0)
                Triple(app.applicationInfo?.uid ?: return@runCatching null,app.firstInstallTime,app.lastUpdateTime)
            }.getOrNull()
            val stamp=installStamp() ?: return null
            val page = AgentScreen.scan(owner,pkg,strictResourceOwner=true) ?: return null
            val match = resolve(page) ?: return null
            if (page.window != window || live !== owner || owner.readEpoch != epoch ||
                owner.generation != generation || ArrowIslandSessions.stopEpoch()!=stopStamp || installStamp()!=stamp || buddyForegroundWindow(pkg) != window) return null
            ChannelReview(owner,match,epoch,generation,stopStamp){installStamp()==stamp}
        }.getOrNull()

        @JvmStatic fun checkBuddySearch(query:String,sessionOptedIn:Boolean):Boolean {
            val service=live ?: return false
            val pkg=VoiceLaunchPolicy.YOUTUBE
            if(!sessionOptedIn || Looper.myLooper()!=Looper.getMainLooper() || !Policy.permittedQuery(query))return false
            return runCatching {
                val window=buddyForegroundWindow(pkg)
                if(window<0)return false
                val geometry=AgentScreen.windowContext(service,pkg) ?: return false
                if(!AgentBuddyProof.accepts(sessionOptedIn,canCheckYouTube(),pkg,window,geometry,query))return false
                val epoch=service.readEpoch
                val revision=service.windowRevision
                AgentScreen.buddySearchResult(service,query,window) {
                    live===service && service.plan==null && service.readEpoch==epoch && service.windowRevision==revision &&
                        service.allowed() && AgentScreen.focused(service,pkg)?.windowId==window
                }
            }.getOrDefault(false)
        }

        fun status(c:Context)=buildMap<String,Any>{
            val service=live
            val run=service?.plan
            put("available",available(c));put("connected",service!=null)
            put("running",run!=null);put("message",report)
            if(service!=null && run!=null){
                put("phase",service.taskPhase)
                service.reviewLatency?.snapshot(service.now())?.let { t->
                    put("reviewTiming",buildMap<String,Long>{
                        put("sessionElapsedMs",t.sessionElapsedMs);put("verifiedSamples",t.proved.toLong())
                        t.lastProofMs?.let{put("lastDispatchToProofMs",it)}
                    })
                }
                service.reviewCounts?.let { c->
                    put("navigationReviews",mapOf("proposed" to c.proposed,"approved" to c.approved,
                        "dispatched" to c.dispatched,"verified" to c.verified))
                }
                if(run.index in run.steps.indices){
                    put("currentStep",run.index+1);put("totalSteps",run.steps.size)
                }
            }
        }
        fun stop(){live?.apply { readEpoch++;end("Stopped") }}
        @JvmStatic fun buddyConnected()=live!=null
        @JvmStatic @JvmName("offerBuddyLocator") internal fun offerBuddyLocator(question:AgentBuddyScreen.Question):Boolean {
            val service=live ?: return false
            if(Looper.myLooper()!=Looper.getMainLooper() || (question.detail==null && AgentBuddyScreen.visualName(question)==null) ||
                !service.locatorReady())return false
            service.guard { service.showLocator(question) }
            return true
        }
        internal interface RuntimeUi {
            fun display():Display?
            fun current():Boolean
            fun ask(prompt:String,accept:Runnable)
            fun status(message:String)
            fun phase(state:AgentBrain.Phase)
            fun end(message:String)
        }
        internal class RuntimeOffer(private val owner:PhoneAgentService,val goal:AgentRuntime.Goal,
            private val pkg:String,private val window:Int,private val version:Long,private val stop:Long,
            private val selection:PhonePlanning.NavigationSelection?,private val revision:Long) {
            private val created=owner.now()
            private val serial=++owner.readEpoch
            fun matches(expected:String,id:Int)=expected==pkg && id==window
            fun localNavigation()=selection==null
            fun searchSource()=searchScope()?.takeIf{matches(it.pkg,it.window) && stop==ArrowIslandSessions.stopEpoch()}
            private var used=false
            private val instructions=when(goal.mode){
                AgentRuntime.Mode.SHOW->"Show Me · follow the blue ring. You tap."
                AgentRuntime.Mode.DO->"Auto-scroll, select tabs & tap named public sections"
                else->when{
                    goal.visibleOnly->"No matching app · review a visible button here?"
                    goal.startsWithSearch->"Inspect Search · review typing & actions"
                    else->"Auto-scroll & select named tabs"
                }
            }
            val preview="$pkg · ${goal.summary}\n$instructions" +
                (selection?.let{"\nShare goals + public routes with ${it.recipient} (${it.reviewModels}) · ≤3 calls"} ?: " · local")
            /** This DOES NOT dispatch anything. The previous card cannot approve the new goal.
             * Bind a fresh local-only offer to exactly the original app/window; refuse after a
             * transition, foreground departure, package change, expired task or provider revocation. */
            fun correctionOffer(replacement:AgentRuntime.Goal):RuntimeOffer?=runCatching {
                if(!used || Looper.myLooper()!=Looper.getMainLooper() || live!==owner || !owner.allowed() ||
                    owner.plan!=null || owner.readEpoch!=serial || owner.launchWindowRevision!=revision ||
                    owner.now()-created !in 0L until 75_000L || ArrowIslandSessions.stopEpoch()!=stop ||
                    selection!=null && PhonePlanning.selection()!==selection || buddyForegroundWindow(pkg)!=window ||
                    owner.packageManager.getPackageInfo(pkg,0).lastUpdateTime!=version ||
                    replacement.ai || replacement.intent || replacement.search!=null || replacement.resultIndex>=0 ||
                    replacement.labels.size!=1)return null
                val page=AgentScreen.scan(owner,pkg,strictResourceOwner=true) ?: return null
                if(page.window!=window || page.loading || page.dialogVisible || page.context.keyboardVisible ||
                    page.context.multiWindow || page.nodes.any{it.unsafe || it.edit || it.foreignResource} ||
                    DeviceScreenProjection.snapshot(page)==null || buddyForegroundWindow(pkg)!=window)return null
                RuntimeOffer(owner,replacement,pkg,window,version,stop,null,revision)
            }.getOrNull()
            /** Microphone continuation only, never an execution grant. A fresh, unchanged,
             * public foreground must still be present after the success cue. No labels retained. */
            fun followupWindow():java.util.function.BooleanSupplier? {
                val at=owner.now()
                val screen=owner.launchWindowRevision
                fun fingerprint():String?=runCatching {
                    if(!used || Looper.myLooper()!=Looper.getMainLooper() || live!==owner ||
                        owner.plan!=null || owner.readEpoch!=serial || owner.launchWindowRevision!=screen ||
                        !owner.allowed() || ArrowIslandSessions.stopEpoch()!=stop ||
                        selection!=null && PhonePlanning.selection()!==selection ||
                        buddyForegroundWindow(pkg)!=window)return null
                    val page=AgentScreen.scan(owner,pkg,strictResourceOwner=true) ?: return null
                    if(page.window!=window || page.loading || page.dialogVisible || page.context.keyboardVisible ||
                        page.context.multiWindow || page.nodes.any{it.unsafe || it.edit || it.foreignResource})return null
                    DeviceScreenProjection.snapshot(page)?.fingerprint
                }.getOrNull()
                val initial=fingerprint() ?: return null
                val grant=BuddySession.MicContinuation(at,initial)
                return java.util.function.BooleanSupplier { grant.consume(owner.now()) { fingerprint() } }
            }
            fun begin(ui:RuntimeUi):AgentRuntime? {
                if(used || owner.now()-created !in 0L until 12_000L)return null
                used=true
                val handler=Handler(Looper.getMainLooper())
                var disposed=false
                var editing=false
                var screenRevision=revision
                val ring=PairingOutline(handler)
                val speech=AgentGuideSpeech(handler)
                val permit=owner.destinationMemory.writer()
                val port=object:AgentRuntime.Port {
                    override fun hints()=if(owner.destinationMemory.accepts(permit))owner.runtimeHints else null
                    override fun endEditing(){
                        screenRevision=owner.launchWindowRevision
                        editing=false
                    }
                    override fun now()=owner.now()
                    override fun active()=runCatching {
                        !disposed && live===owner && owner.allowed() && ui.current() && owner.plan==null && owner.readEpoch==serial &&
                            (editing || owner.launchWindowRevision==screenRevision) && ArrowIslandSessions.stopEpoch()==stop &&
                            owner.now()-created in 0L until 87_000L &&
                            (if(editing || goal.startsWithSearch)searchWindow(pkg) else buddyForegroundWindow(pkg))==window &&
                            owner.packageManager.getPackageInfo(pkg,0).lastUpdateTime==version &&
                            (selection==null || PhonePlanning.selection()===selection)
                    }.getOrDefault(false)
                    override fun read()=runCatching {
                        if(!active())null else AgentScreen.scan(owner,pkg,strictResourceOwner=true)?.takeIf{
                            it.window==window && active()
                        }
                    }.getOrNull()
                    override fun later(ms:Long,run:()->Unit){ handler.postDelayed({run()},ms) }
                    override fun editor(input:VoiceAppSearch):AgentRuntime.Editor? {
                        if(editing || goal.search!==input || !active())return null
                        editing=true
                        return AppSearch(owner,null,window,stop,serial,pkg,input,::active)
                    }
                    override fun hideSpotlight(){
                        ring.clear()
                        speech.close()
                    }
                    override fun spotlight(page:Policy.Page,index:Int,cue:AgentRuntime.Cue):Boolean {
                        if(goal.mode!=AgentRuntime.Mode.SHOW || !active())return false
                        val display=ui.display()?.takeIf{it.displayId==Display.DEFAULT_DISPLAY} ?: return false
                        val node=page.nodes[page.targets[index].index]
                        if(node.clippedAtWindow || !page.readable(node) || !node.enabled)return false
                        val b=node.box
                        hideSpotlight()
                        val bounds=BluetoothObservationPolicy.Pixels(b.left,b.top,b.right,b.bottom)
                        ring.show(owner,display,bounds,verb="spotlight",windowId=window){
                            if(!active())false else {
                                val raw=read()
                                val fresh=if(raw==null)null else page.iconCaption?.let{Policy.navigationIcon(raw,it)} ?: raw
                                fresh?.changeSince(page)==Policy.Change.STABLE && fresh.iconCaption==page.iconCaption
                            }
                        }
                        if(!ring.showing())return false
                        ui.status(cue.words)
                        speech.speak(owner,cue,PhonePlanning.guideCue(selection,cue)){ring.showing() && active()}
                        return true
                    }
                    override fun reviewSearch(prompt:String,accept:()->Unit){ui.ask(prompt,Runnable{accept()})}
                    override fun review(label:String,accept:()->Unit){ui.ask("Tap “$label”?",Runnable {accept()})}
                    override fun share(labels:List<String>,accept:()->Unit){
                        val recipient=selection?.recipient ?: return
                        ui.ask("Send these labels once to $recipient?\n"+labels.joinToString(" · "),Runnable {accept()})
                    }
                    override fun locate(page:Policy.Page,label:String,reply:(Boolean)->Unit){
                        fun mark(box:Policy.Box){
                            val display=ui.display()?.takeIf{it.displayId==Display.DEFAULT_DISPLAY} ?: return reply(false)
                            val area=BluetoothObservationPolicy.Pixels(box.left,box.top,box.right,box.bottom)
                            hideSpotlight()
                            ring.show(owner,display,area,verb="spotlight",windowId=window){
                                active() && read()?.changeSince(page)==Policy.Change.STABLE
                            }
                            if(!ring.showing())return reply(false)
                            ui.status("Possible $label · ${AgentGuidePosition.describe(box,page.frame)}. Check the blue ring.")
                            reply(true)
                        }
                        if(!active())return reply(false)
                        AgentBuddyScreen.iconGuide(page,label)?.let{return mark(it)}
                        if(Build.VERSION.SDK_INT<34)return reply(false)
                        ui.ask("Locate “$label” using one local screenshot? No upload or tap.",Runnable {
                            val fresh=read()
                            if(fresh==null || fresh.changeSince(page)!=Policy.Change.STABLE)return@Runnable reply(false)
                            val image=DeviceScreenObservation.fromPage(fresh) ?: return@Runnable reply(false)
                            val request=DeviceVisualRequest(java.util.UUID.randomUUID().toString(),image.id,pkg)
                            DeviceVisualContext.readApproved(owner,request,image,label,::active){result->
                                val hit=result.candidates.singleOrNull()
                                if(hit==null || !active() || result.status!=DeviceStatus.VERIFIED ||
                                    result.observationId!=image.id || hit.packageName!=pkg || hit.windowId!=window ||
                                    hit.source!="local_visual_guide" || hit.enabled || hit.actions.isNotEmpty() ||
                                    read()?.changeSince(fresh)!=Policy.Change.STABLE)return@readApproved reply(false)
                                val b=hit.bounds
                                mark(Policy.Box(b.left,b.top,b.right,b.bottom))
                            }
                        })
                    }
                    override fun perform(page:Policy.Page,index:Int,step:AgentStep)=runCatching {
                        active() && AgentScreen.perform({AgentScreen.focused(owner,pkg)},page,index,step,
                            {AgentScreen.windowContext(owner,pkg)},true,::active)
                    }.getOrDefault(false)
                    override fun plan(work:()->Int,reply:(Int)->Unit){
                        kotlin.concurrent.thread(name="Arrow runtime",isDaemon=true){
                            val result=work()
                            handler.post{reply(result)}
                        }
                    }
                    override fun clear(){disposed=true;hideSpotlight();handler.removeCallbacksAndMessages(null)}
                    override fun phase(phase:AgentBrain.Phase){ui.phase(phase)}
                    override fun finish(message:String){ui.end(message)}
                }
                if(!port.active())return null
                val model=if(selection==null)null else PhonePlanning.runtimeModel(selection) ?: return null
                return AgentRuntime(goal,port,model)
            }
        }
        @JvmStatic @JvmName("runtimeOffer")
        internal fun runtimeOffer(goal:AgentRuntime.Goal):RuntimeOffer?=runCatching {
            val owner=live ?: return null
            val pkg=searchForeground() ?: return null
            val window=if(goal.startsWithSearch)searchWindow(pkg) else buddyForegroundWindow(pkg)
            val info=owner.packageManager.getPackageInfo(pkg,0)
            val app=info.applicationInfo ?: return null
            if(window<0 || pkg==owner.packageName || !DeviceActionPolicy.allowedPackage(pkg) ||
                app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0)return null
            if(goal.visibleOnly){
                val page=AgentScreen.scan(owner,pkg,strictResourceOwner=true) ?: return null
                if(page.window!=window || page.loading || page.dialogVisible || page.nodes.any{it.unsafe || it.edit} ||
                    page.resolveLabel("tap",goal.labels.single())==null)return null
            }
            val selected=if(goal.localOnly)null else PhonePlanning.selection()
            if(goal.ai && selected==null)return null
            RuntimeOffer(owner,goal,pkg,window,info.lastUpdateTime,ArrowIslandSessions.stopEpoch(),selected,owner.launchWindowRevision)
        }.getOrNull()
        @JvmStatic @JvmName("searchScope")
        internal fun searchScope():AgentRuntime.SearchScope? {
            val owner=live ?: return null
            val pkg=searchForeground() ?: return null
            val window=searchWindow(pkg)
            if(window<0 || owner!==live)return null
            return AgentRuntime.SearchScope(pkg,window,owner.launchWindowRevision,ArrowIslandSessions.stopEpoch())
        }
        @JvmStatic fun searchForeground():String?=runCatching {
            val owner=live ?: return null
            if(Build.VERSION.SDK_INT<33 || Looper.myLooper()!=Looper.getMainLooper() || !owner.allowed() || owner.plan!=null)return null
            val root=owner.getRootInActiveWindow(0) ?: return null
            val pkg=root.packageName?.toString() ?: return null
            pkg.takeIf{DeviceActionPolicy.allowedPackage(it) && AgentScreen.focused(owner,it)?.windowId==root.windowId}
        }.getOrNull()
        @JvmStatic fun searchWindow(pkg:String):Int=runCatching {
            val owner=live ?: return -1
            if(searchForeground()!=pkg || AgentScreen.windowContext(owner,pkg)?.multiWindow!=false)return -1
            AgentScreen.focused(owner,pkg)?.windowId ?: -1
        }.getOrDefault(-1)
        @JvmStatic @JvmName("beginAppSearch") internal fun beginAppSearch(plan:VoiceAppSearch.Plan,window:Int,stop:Long):AppSearch? {
            val owner=live ?: return null
            if(window<0 || stop!=ArrowIslandSessions.stopEpoch() || searchWindow(plan.target.app.packageName)!=window)return null
            return AppSearch(owner,plan,window,stop,++owner.readEpoch)
        }
        @JvmStatic @JvmName("reviewLaunchedTab")
        internal fun reviewLaunchedTab(target:DeviceVoiceLaunch.Target,window:Int,words:String,stop:Long):LaunchedTab?=runCatching {
            val owner=live ?: return null
            if(Looper.myLooper()!=Looper.getMainLooper() || owner.plan!=null || stop!=ArrowIslandSessions.stopEpoch())return null
            val scope=DeviceVoiceLaunch.GuideScope.open(target,window,AgentScreen.windowContext(owner,target.app.packageName),
                stop,owner.now()) ?: return null
            LaunchedTab(owner,target,window,words,scope,++owner.readEpoch,stop).takeIf{it.prepare()}
        }.getOrNull()

        /** Only after a human-approved unique app launch AND a two-sample foreground proof.
         * Returns an inert review: AgentBuddyRead will not read until the user presses a second,
         * explicit short-lived approval. Never carry the read permission into the next app. */
        @JvmStatic @JvmName("offerLaunchedGuide")
        internal fun offerLaunchedGuide(target:DeviceVoiceLaunch.Target,observedWindow:Int):AgentBuddyRead?=runCatching {
            val service=live ?: return null
            val pkg=target.app.packageName
            if(Looper.myLooper()!=Looper.getMainLooper() || !service.allowed() || service.plan!=null ||
                observedWindow<0 || DeviceVoiceLaunch.installedGuide(service,target)==null ||
                buddyForegroundWindow(pkg)!=observedWindow)return null
            val scope=DeviceVoiceLaunch.GuideScope.open(target,observedWindow,AgentScreen.windowContext(service,pkg),
                ArrowIslandSessions.stopEpoch(),service.now()) ?: return null
            val epoch=++service.readEpoch
            val generation=service.generation
            // Only a closed structural overview; no raw app labels or screen text sent to a model.
            val question=AgentBuddyScreen.Question(null)
            AgentBuddyRead(service,pkg,observedWindow,question) {
                live===service && service.readEpoch==epoch && service.generation==generation && service.plan==null && service.allowed() &&
                    scope.matches(service.now(),DeviceVoiceLaunch.installedGuide(service,target),buddyForegroundWindow(pkg),
                        AgentScreen.windowContext(service,pkg),ArrowIslandSessions.stopEpoch())
            }
        }.getOrNull()
        @JvmStatic @JvmName("offerBuddyRead") internal fun offerBuddyRead(question:AgentBuddyScreen.Question):AgentBuddyRead? {
            val service=live ?: return null
            return runCatching {
                if(Looper.myLooper()!=Looper.getMainLooper() || !service.allowed() || service.plan!=null)return null
                // Only the active package and window identity are needed before approval.
                val root=service.getRootInActiveWindow(0) ?: return null
                val app=root.packageName?.toString() ?: return null
                if(!Policy.allowedPackage(app) || app.length>90)return null
                val flags=service.packageManager.getApplicationInfo(app,0).flags
                if(flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0)return null
                val window=root.windowId
                if(AgentScreen.focused(service,app)?.windowId!=window)return null
                val epoch=++service.readEpoch
                val generation=service.generation
                AgentBuddyRead(service,app,window,question){
                    live===service && service.readEpoch==epoch && service.plan==null &&
                        service.generation==generation && service.allowed()
                }
            }.getOrNull()
        }
        internal fun begin(activity:Activity,intent:Intent,json:String,mode:String="assist",planner:AgentRouteClient?=null):Boolean {
            if(mode!="assist" && mode!="guide" && mode!="automatic")return false
            val service=live ?: return false
            val pkg=intent.component?.packageName ?: return false
            if(!available(activity)||service.plan!=null||!service.allowed()||!activity.hasWindowFocus()||
                json.length>4096||!Policy.allowedPackage(pkg))return false
            return try {
                val flags=activity.packageManager.getApplicationInfo(pkg,0).flags
                if(flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0)return false
                val rows=JSONArray(json)
                require(rows.length()<=6)
                val plan=AgentPlan(List(rows.length()){ i ->
                    val row=rows.getJSONObject(i)
                    require(row.length()==3)
                    AgentStep(row.get("verb") as String,row.get("label") as String,row.get("text") as String).also {
                        if(it.verb=="tap")require(Policy.permittedLabel(it.label))
                        if(it.verb=="type")require(it.label=="Search" && Policy.permittedQuery(it.text))
                    }
                })
                require(mode!="automatic" || plan.steps.isNotEmpty())
                service.automation=if(mode=="automatic")AgentAutomation(pkg,plan) else null
                LearnedRoutes.bind(activity,pkg,plan)
                service.routeClient=planner ?: if(mode=="assist") PhonePlanning.navigation() else null
                service.routeHistory.clear()
                service.plan=plan
                service.pkg=pkg
                check(service.deviceEngine.startFromNativeUser(pkg) {
                    live===service && service.plan===plan && service.pkg==pkg && !service.paused && service.allowed()
                })
                service.count=0
                service.navigationCount=0
                service.waitedAt=-1
                service.keyboardRecoveryAt=-1
                service.guideOnly=mode=="guide"
                service.paused=false
                service.inFlight=false
                service.detours=0
                service.deadline=service.now()+180000
                service.arrived=false
                service.taskPhase="observing"
                service.registerTask()
                service.filter(pkg)
                report="Waiting for the selected app."
                activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                service.main.postDelayed(service::watch,350)
                true
            }catch(_:Exception){service.end("Launch failed");false}
        }
    }
}
