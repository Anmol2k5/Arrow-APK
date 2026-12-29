package dev.arrow.apk

import android.app.Activity
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.content.ComponentName
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewTreeObserver
import java.util.UUID
import android.provider.Settings
import dev.arrow.phone.MainActivity
import dev.arrow.phoneguide.R
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class PhoneGuideModule : Module() {
  private data class AppLaunchTicket(
    val token: String,
    val target: String,
    val activity: Activity,
    val component: ComponentName,
    val expiresAt: Long,
    val observer: ViewTreeObserver,
    val focus: ViewTreeObserver.OnWindowFocusChangeListener,
    val timeout: Runnable
  )

  private lateinit var videoStudy:AppContextActivityResultLauncher<String,String?>
  private var videoStudyOpen=false
  private val joyride = JoyrideHandoff()
  private val voiceLaunch = VoiceLaunchController()
  private val launchHandler = Handler(Looper.getMainLooper())
  private var forgetMusic:Runnable?=null
  private fun applyLocalPreferences(token:Double,music:String,language:String,style:String):Boolean {
    val a=appContext.currentActivity
    val grant=token.toLong()
    val loaded=a!=null&&!a.isFinishing&&!a.isDestroyed&&a.hasWindowFocus()&&!WakeService.locked(a)&&
      token.isFinite()&&token==grant.toDouble()&&
      BuddyTaskContext.MusicPreference.active.load(grant,music,language,style,SystemClock.elapsedRealtime())
    if(loaded&&(music.isNotEmpty()||language.isNotEmpty()||style.isNotEmpty())){
      val purge=Runnable{BuddyTaskContext.MusicPreference.active.expire(grant,SystemClock.elapsedRealtime())}
      forgetMusic=purge;launchHandler.postDelayed(purge,BuddyTaskContext.MusicPreference.TTL)
    }
    return loaded
  }
  private fun revokeMusic(){
    forgetMusic?.let(launchHandler::removeCallbacks);forgetMusic=null;BuddyTaskContext.MusicPreference.active.clear()
  }
  private fun onMain(work: () -> Unit) {
    if (Looper.myLooper() === Looper.getMainLooper()) work() else launchHandler.post { work() }
  }
  private val emergencyStopListener = Runnable {
    val epoch=ArrowIslandSessions.stopEpoch()
    onMain {
      BuddyOrganizerDraft.clear();BuddySkillRouter.clear();BuddyScene.clear()
      ArrowShortcutOverlayService.revokeDestination() // revoke an unconsumed own-app shortcut
      revokeMusic()
      LearnedRoutes.cancelRepair()
      // A native Buddy/Island Stop is authoritative even before React processes its event.
      DeviceIntentReview.cancel()
      BuddySceneCue.cancel()
      leaveSceneCue()
      CalendarReminderReview.cancel()
      voiceLaunch.clear()
      clearAppLaunch()
      sendEvent("onAssistantEmergencyStop", mapOf("epoch" to epoch.toDouble()))
    }
  }
  private var launchTicket: AppLaunchTicket? = null
  private var pairedMic: String? = null
  private var cueStamp:String?=null
  private var cueObserver:ViewTreeObserver?=null
  private var cueFocus:ViewTreeObserver.OnWindowFocusChangeListener?=null
  private fun leaveSceneCue(expected:String?=null){
    val previous=cueStamp?:return
    if(expected!=null&&expected!=previous)return
    cueStamp=null
    val obs=cueObserver;val listener=cueFocus;cueObserver=null;cueFocus=null
    if(obs!=null&&obs.isAlive&&listener!=null)obs.removeOnWindowFocusChangeListener(listener)
    BuddySceneCue.remove(previous)
  }

  private fun releasePairedMic(token: String) {
    val owner = pairedMic?.takeIf { it == token } ?: return
    pairedMic = null
    WakeService.releaseForegroundMic(owner)
  }

  private fun clearAppLaunch() {
    val previous = launchTicket ?: return
    launchTicket = null
    launchHandler.removeCallbacks(previous.timeout)
    if (previous.observer.isAlive) previous.observer.removeOnWindowFocusChangeListener(previous.focus)
  }

  private fun requireLaunchActivity(): Activity {
    val activity = checkNotNull(appContext.currentActivity) { "Open Arrow to use app shortcuts." }
    check(activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed) {
      "Open Arrow to use app shortcuts."
    }
    return activity
  }

  private fun launcherIntent(): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

  private fun resolveApprovedApp(activity: Activity, target: String): ComponentName {
    val packages = when (target) {
      "youtube" -> listOf("com.google.android.youtube")
      "calculator" -> listOf("com.google.android.calculator", "com.android.calculator2")
      else -> throw IllegalArgumentException("This app shortcut is not supported.")
    }
    val destination = packages.flatMap { pkg ->
      // MAIN/LAUNCHER does not require CATEGORY_DEFAULT. Match only the fixed package name.
      @Suppress("DEPRECATION")
      val handlers = activity.packageManager.queryIntentActivities(launcherIntent().setPackage(pkg), 0)
      handlers.mapNotNull { candidate ->
        val info = candidate.activityInfo ?: return@mapNotNull null
        if (info.packageName != pkg || !info.exported || !info.enabled || !info.applicationInfo.enabled ||
          (!info.permission.isNullOrEmpty() && activity.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        ) return@mapNotNull null
        ComponentName(info.packageName, info.name)
      }
    }.distinct().singleOrNull() ?: throw IllegalStateException("A unique supported launcher is unavailable.")
    return destination
  }

  private fun inspectorEnabled(): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
      appContext.reactContext?.resources?.getBoolean(R.bool.arrow_settings_inspector_enabled) == true

  private fun requireInspectorActivity(): Activity {
    check(inspectorEnabled()) { "Bluetooth Inspector is not available in this build." }
    val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
    check(!activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()) {
      "Open Arrow to use Bluetooth Inspector."
    }
    return activity
  }

  private fun startBuddySession(verify:Boolean, followUp:Boolean, handsFree:Boolean):String {
    val a=requireLaunchActivity()
    check(Build.VERSION.SDK_INT>=33 && ArrowShortcutOverlayService.available(a))
    if(!WakeService.allowed(a) || (handsFree && !WakeModelStore.exists(a)) || !ArrowShortcutOverlayService.allowed(a)){
      a.startActivity(Intent(a,WakeSetupActivity::class.java).putExtra("buddy",true)
        .putExtra("verifySearch",verify).putExtra("followUp",followUp).putExtra("handsFree",handsFree))
      return "setup"
    }
    return if(WakeService.startBuddy(a,verify,followUp,handsFree)) "started" else "blocked"
  }

  // A same-Activity focus transition can briefly lag delivery of an own-app
  // intent. Never wait across replacement, lock, background teardown or Stop.
  private suspend fun awaitOwnReceiptFocus(epoch:Long):Boolean {
    val owner=appContext.currentActivity ?: return false
    val guard=OwnAppReceiptFocus(SystemClock.elapsedRealtime(),epoch)
    repeat(13){
      when(guard.state(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),
          owner===appContext.currentActivity,!owner.isFinishing&&!owner.isDestroyed,
          owner.hasWindowFocus(),WakeService.locked(owner))){
        OwnAppReceiptFocus.State.READY -> return true
        OwnAppReceiptFocus.State.REJECT -> return false
        OwnAppReceiptFocus.State.WAIT -> delay(50L)
      }
    }
    return false
  }

  override fun definition() = ModuleDefinition {
    Name("ArrowPhoneGuide")
    RegisterActivityContracts { videoStudy=registerForActivityResult(LocalVideoStudyContract()) }
    AsyncFunction("reviewLocalVideoFrame") Coroutine { ->
      withContext(Dispatchers.Main.immediate) {
        val activity=requireLaunchActivity()
        check(!videoStudyOpen)
        videoStudyOpen=true
        val epoch=ArrowIslandSessions.stopEpoch()
        try {
          val selected=videoStudy.launch("review-one-local-frame")
          if(appContext.currentActivity===activity && !activity.isFinishing && !activity.isDestroyed &&
             ArrowIslandSessions.stopEpoch()==epoch) selected else null
        } finally {videoStudyOpen=false}
      }
    }
    Events("onAssistantEmergencyStop","onBuddySceneCue")
    OnCreate { onMain { ArrowIslandSessions.addStopListener(emergencyStopListener) } }

    // Voice is a draft, never an execution authorization. JS must review the returned
    // exact destination and call confirm only from a separate user action.
    AsyncFunction("pickLaunchApp") { promise: expo.modules.kotlin.Promise ->
      clearAppLaunch()
      voiceLaunch.pick(requireLaunchActivity()) { chosen -> promise.resolve(chosen) }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("findLaunchApp") { name: String, promise: expo.modules.kotlin.Promise ->
      clearAppLaunch()
      voiceLaunch.findApp(requireLaunchActivity(), name) { chosen -> promise.resolve(chosen) }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("previewVoiceLaunch") { target: String ->
      clearAppLaunch()
      voiceLaunch.preview(requireLaunchActivity(), target)
    }.runOnQueue(Queues.MAIN)
    // Purely an offline draft. No installed-app lookup, permission prompt or dispatch.
    Function("draftLocalSearch") { goal: String ->
      val command = WakeCommand.resolve(goal, null, false)
      val kind = when (command?.target) {
        WakeCommand.Target.CHROME -> "chrome_search"
        WakeCommand.Target.YOUTUBE -> "youtube_search"
        WakeCommand.Target.MAPS -> "maps_search"
        WakeCommand.Target.SPOTIFY -> "spotify_search"
        else -> null
      }
      if (kind == null || command == null || command.query.isEmpty()) null
      else mapOf("kind" to kind, "query" to command.query)
    }
    AsyncFunction("previewPublicSearch") { kind: String, query: String ->
      clearAppLaunch()
      voiceLaunch.previewPublicSearch(requireLaunchActivity(), kind, query)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("previewChromeSearch") { query: String ->
      clearAppLaunch()
      voiceLaunch.previewChromeSearch(requireLaunchActivity(), query)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("previewYouTubeSearch") { query: String ->
      clearAppLaunch()
      voiceLaunch.previewSearch(requireLaunchActivity(), query)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("pickTextShareApp") { promise: expo.modules.kotlin.Promise ->
      clearAppLaunch()
      voiceLaunch.pickShare(requireLaunchActivity()) { chosen -> promise.resolve(chosen) }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("previewTextShare") { target: String, text: String ->
      clearAppLaunch()
      voiceLaunch.previewShare(requireLaunchActivity(), target, text)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("cancelVoiceLaunch") { token: String ->
      voiceLaunch.cancel(token)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("confirmVoiceLaunch") { token: String ->
      voiceLaunch.confirm(appContext.currentActivity, token)
    }.runOnQueue(Queues.MAIN)
    OnActivityEntersBackground { onMain { BuddyOrganizerDraft.clear();BuddySkillRouter.clear();BuddyScene.clear();leaveSceneCue();voiceLaunch.stop() } }
    OnActivityDestroys { onMain { BuddyOrganizerDraft.clear();BuddySkillRouter.clear();BuddyScene.clear();leaveSceneCue();DeviceIntentReview.cancel();PhoneAgentService.stop(); voiceLaunch.clear() } }
    OnDestroy {
      onMain {
        leaveSceneCue()
        ArrowIslandSessions.removeStopListener(emergencyStopListener)
        revokeMusic()
        LearnedRoutes.cancelRepair()
        DeviceIntentReview.cancel()
        CalendarReminderReview.cancel()
        pairedMic?.let(::releasePairedMic)
        voiceLaunch.destroy()
      }
    }

    AsyncFunction("takeShortcutDestination") Coroutine { ->
      withContext(Dispatchers.Main.immediate){
        val epoch=ArrowIslandSessions.stopEpoch()
        val receipt=ArrowShortcutOverlayService.pendingDestinationVersion(SystemClock.elapsedRealtime(),epoch)
        if(receipt<0L)return@withContext null
        if(!awaitOwnReceiptFocus(epoch)){
          ArrowShortcutOverlayService.discardDestinationIf(receipt)
          return@withContext null
        }
        val activity=appContext.currentActivity
        val focused=activity!=null&&!activity.isFinishing&&!activity.isDestroyed&&
          activity.hasWindowFocus()&&!WakeService.locked(activity)
        val result=ArrowShortcutOverlayService.takeDestinationIf(receipt,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),focused)
        result.takeIf { ArrowIslandSessions.stopEpoch()==epoch }
      }
    }
    AsyncFunction("openAgentMedia") {
      AgentMediaActivity.open(requireLaunchActivity())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("openAgentMediaEntry") { entry:String ->
      AgentMediaActivity.open(requireLaunchActivity(),entry)
      true // An Arrow review Activity was requested; this is not a capture/share receipt.
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("agentStatus") {
      PhoneAgentService.status(checkNotNull(appContext.reactContext))
    }.runOnQueue(Queues.MAIN)
    // Foreground native review only. No screen observation/approval token is exported to JS.
    AsyncFunction("deviceEngineCapabilities") {
      PhoneAgentService.deviceEngineCapabilities(checkNotNull(appContext.reactContext)).map {
        mapOf("name" to it.name,"supported" to it.supported,"reason" to it.reason)
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("pickDeviceApplication") { query:String, promise:expo.modules.kotlin.Promise ->
      DeviceIntentReview.pickApp(requireLaunchActivity(),query){ choice ->
        promise.resolve(choice?.let{mapOf("label" to it.label,"packageName" to it.packageName,"component" to it.component)})
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("reviewCalendarReminder") { title:String,day:String,promise:expo.modules.kotlin.Promise ->
      CalendarReminderReview.review(requireLaunchActivity(),title,day){ status -> promise.resolve(status) }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("cancelCalendarReminder") { CalendarReminderReview.cancel() }.runOnQueue(Queues.MAIN)
    AsyncFunction("reviewPickedContactHandoff") { mode:String,text:String,promise:expo.modules.kotlin.Promise ->
      DeviceIntentReview.reviewContact(requireLaunchActivity(),mode,text){ status -> promise.resolve(status) }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("reviewDeviceIntent") { type:String,pkg:String,args:Map<String,String>,promise:expo.modules.kotlin.Promise ->
      val a=requireLaunchActivity()
      DeviceIntentReview.review(a,type,pkg,args){ result ->
        promise.resolve(mapOf("status" to result.status.name,"executed" to result.executed,"verified" to result.verified,"reason" to result.reason))
      }
    }.runOnQueue(Queues.MAIN)
    OnActivityResult { activity,payload ->
      onMain { DeviceIntentReview.onActivityResult(activity,payload.requestCode,payload.resultCode,payload.data) }
    }

    AsyncFunction("reviewJoyride") { joyride.review(requireLaunchActivity()) }.runOnQueue(Queues.MAIN)
    AsyncFunction("openJoyride") { ticket:String ->
      joyride.open(requireLaunchActivity(),ticket)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("manageBuddyShortcuts") {
      val activity = requireLaunchActivity()
      Build.VERSION.SDK_INT >= 33 && ArrowShortcutOverlayService.available(activity) && BuddyShortcutShelf.manage(activity)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("learnedRoutes") { pkg:String ->
      LearnedRoutes.settings(requireLaunchActivity(),pkg)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("prepareLearnedRouteRepair") { pkg:String,from:String,to:String ->
      LearnedRoutes.prepareRepair(requireLaunchActivity(),pkg,from,to)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("confirmLearnedRouteRepair") { pkg:String,token:String ->
      LearnedRoutes.confirmRepair(requireLaunchActivity(),pkg,token)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("dismissLearnedRouteRepair") { token:String -> LearnedRoutes.dismissRepair(token) }.runOnQueue(Queues.MAIN)
    AsyncFunction("changeLearnedRoutes") { pkg:String, operation:String ->
      LearnedRoutes.change(requireLaunchActivity(),pkg,operation)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startPlannedAgent") { id:String, steps:String, endpoint:String, token:String, provider:String ->
      val activity=requireLaunchActivity()
      val planner=AgentRouteClient(endpoint,token,provider)
      PhoneAgentService.begin(activity,voiceLaunch.takeAgentTarget(activity,id),steps,"assist",planner)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("verifiedAgentShortcut") { pkg:String ->
      PhoneAgentService.verifiedShortcut(requireLaunchActivity(),pkg)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("forgetVerifiedAgentShortcut") { pkg:String ->
      PhoneAgentService.forgetVerifiedShortcut(requireLaunchActivity(),pkg)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("openAgentSettings") {
      val activity=requireLaunchActivity()
      check(PhoneAgentService.available(activity))
      activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).setPackage("com.android.settings"))
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startAgent") { id:String, steps:String ->
      val activity=requireLaunchActivity()
      PhoneAgentService.begin(activity,voiceLaunch.takeAgentTarget(activity,id),steps)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startAgentMode") { id:String, steps:String, mode:String ->
      val activity=requireLaunchActivity()
      PhoneAgentService.begin(activity,voiceLaunch.takeAgentTarget(activity,id),steps,mode)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopAgent") {
      DeviceIntentReview.cancel()
      PhoneAgentService.stop()
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("reviewAppSequence") { rows:List<String> ->
      requireLaunchActivity()
      Build.VERSION.SDK_INT>=33 && WakeService.offerRoute(rows)
    }.runOnQueue(Queues.MAIN)
    // Installed only by an active 3D surface. The token identifies a local scene
    // revision/selection; the module never receives scene contents or transcripts.
    AsyncFunction("stageBuddySceneCue") { stamp:String ->
      val a=appContext.currentActivity
      if(a==null||!stamp.matches(Regex("[a-zA-Z0-9_-]{1,80}"))||!WakeService.visible(a)||WakeService.locked(a))false else {
        leaveSceneCue()
        val observer=a.window.decorView.viewTreeObserver
        if(!observer.isAlive)return@AsyncFunction false
        val focus=ViewTreeObserver.OnWindowFocusChangeListener { focused -> if(!focused)leaveSceneCue(stamp) }
        observer.addOnWindowFocusChangeListener(focus);cueStamp=stamp;cueObserver=observer;cueFocus=focus
        val owner=java.lang.ref.WeakReference(a)
        BuddySceneCue.register(stamp,object:BuddySceneCue.Viewer {
          override fun visible():Boolean {
            val current=owner.get()?:return false
            return current===appContext.currentActivity&&WakeService.visible(current)&&!WakeService.locked(current)
          }
          override fun deliver(scope:String,id:String,cue:BuddySceneCue.Cue) {
            sendEvent("onBuddySceneCue",mapOf("scope" to scope,"id" to id,"cue" to cue.name))
          }
        })
        true
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("leaveBuddySceneCue") { stamp:String -> leaveSceneCue(stamp) }.runOnQueue(Queues.MAIN)
    AsyncFunction("consumeBuddySceneCue") { stamp:String,id:String,code:String ->
      BuddySceneCue.consume(stamp,id,code,SystemClock.elapsedRealtime())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("hasBuddyOrganizerDraft") {
      BuddyOrganizerDraft.available(SystemClock.elapsedRealtime())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("discardBuddyOrganizerDraft") {
      BuddyOrganizerDraft.clear()
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("takeBuddyOrganizerDraft") {
      val a=appContext.currentActivity
      if(a==null||a.isFinishing||a.isDestroyed||!a.hasWindowFocus()||WakeService.locked(a)){
        BuddyOrganizerDraft.clear();null
      }else BuddyOrganizerDraft.take(SystemClock.elapsedRealtime())?.let {
        mapOf("kind" to it.kind,"title" to it.title,"due" to it.due,"time" to it.time)
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("takeBuddySkillDraft") Coroutine { key:String ->
      withContext(Dispatchers.Main.immediate){
        val epoch=ArrowIslandSessions.stopEpoch()
        if(!awaitOwnReceiptFocus(epoch))return@withContext null
        BuddySkillRouter.take(key,SystemClock.elapsedRealtime(),epoch,true)?.let { mapOf("skill" to it.skill.id,"topic" to it.input) }
      }
    }
    AsyncFunction("takeBuddyScene") Coroutine { ->
      withContext(Dispatchers.Main.immediate){
        val epoch=ArrowIslandSessions.stopEpoch()
        val receipt=BuddyScene.pendingVersion(SystemClock.elapsedRealtime())
        if(receipt<0L||!awaitOwnReceiptFocus(epoch))return@withContext null
        BuddyScene.takeIf(receipt,SystemClock.elapsedRealtime())
      }
    }
    // The only long-lived copy is the user's encrypted, opt-in first-party settings.
    // This is a revocable enum, never a permission, transcript, package or address.
    AsyncFunction("beginBuddyMusicPreference") {
      val a=requireLaunchActivity()
      check(a.hasWindowFocus()&&!WakeService.locked(a))
      forgetMusic?.let(launchHandler::removeCallbacks);forgetMusic=null
      BuddyTaskContext.MusicPreference.active.begin(SystemClock.elapsedRealtime()).toDouble()
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("applyBuddyMusicPreference") { token:Double,value:String ->
      applyLocalPreferences(token,value,"","")
    }.runOnQueue(Queues.MAIN)
    // Both applications and response formatting are closed enums, not arbitrary personal facts.
    AsyncFunction("applyBuddyLocalPreferences") { token:Double,music:String,language:String,style:String ->
      applyLocalPreferences(token,music,language,style)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("revokeBuddyMusicPreference") {
      revokeMusic();true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("revokeBuddyPersonalMemory") {
      revokeMusic();WakeService.revokeBuddyPersonalMemory();true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("setBuddyVideoTopics") { enabled:Boolean ->
      WakeService.setVideoTopics(requireLaunchActivity(),enabled)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("setBuddyFollowUp") { enabled:Boolean ->
      WakeService.setFollowUp(requireLaunchActivity(),enabled)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("setManualVoice") { enabled:Boolean ->
      val a=requireLaunchActivity()
      check(!WakeService.buddyActive())
      a.getSharedPreferences("wake-local",0).edit().putBoolean("manualVoice",enabled).apply()
      true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("buddyStatus") {
      val c=checkNotNull(appContext.reactContext)
      val supported=Build.VERSION.SDK_INT>=33 && ArrowShortcutOverlayService.available(c)
      mapOf("manualVoice" to c.getSharedPreferences("wake-local",0).getBoolean("manualVoice",true),"supported" to supported,"running" to WakeService.buddyActive(),"state" to WakeService.state(),"message" to WakeService.buddyMessage(),"followUp" to WakeService.followUpEnabled(),"handsFree" to WakeService.handsFreeEnabled(),
        "videoTopics" to WakeService.videoTopicsEnabled(),"screenReady" to PhoneAgentService.buddyConnected(),
        "accessHint" to (if(supported) WakeService.access(c).message else ""),
        "backgroundRestricted" to (supported && c.getSystemService(android.app.ActivityManager::class.java)?.isBackgroundRestricted==true),
        "canVerify" to (supported && PhoneAgentService.buddyConnected()),
        "systemSpeech" to (supported && BuddySpeechProvider.choices(c).isNotEmpty()),
        "usingSystemSpeech" to WakeService.usingSystemSpeech(),
        "speech" to (supported && android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(c)))
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("openBuddySystemSpeechSetup") { verify:Boolean ->
      val a=requireLaunchActivity()
      if(Build.VERSION.SDK_INT<33 || !ArrowShortcutOverlayService.available(a) || WakeService.buddyActive() ||
          BuddySpeechProvider.choices(a).isEmpty()) "blocked"
      else {
        // User selects the provider and starts it in a private, foreground-only Android screen.
        a.startActivity(Intent(a,WakeSetupActivity::class.java).putExtra("buddy",true)
          .putExtra("verifySearch",verify).putExtra("chooseSpeechProvider",true))
        "setup"
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startBuddy") { verifySearch:Boolean, followUp:Boolean ->
      startBuddySession(verifySearch, followUp, false)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startBuddySession") { verifySearch:Boolean, followUp:Boolean, handsFree:Boolean ->
      startBuddySession(verifySearch, followUp, handsFree)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("assistantWakeStatus") {
      val context = checkNotNull(appContext.reactContext)
      val available = Build.VERSION.SDK_INT >= 33 && ArrowShortcutOverlayService.available(context)
      mapOf("available" to available, "state" to if (available) WakeService.state() else "off")
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("openAssistantWakeSettings") {
      val activity = requireLaunchActivity()
      check(Build.VERSION.SDK_INT >= 33 && ArrowShortcutOverlayService.available(activity)) {
        "Wake word is only available in the supported Overlay build."
      }
      activity.startActivity(Intent(activity, WakeSetupActivity::class.java))
      true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("consumeWakeDetection") {
      val activity = requireLaunchActivity()
      if (Build.VERSION.SDK_INT < 33 || !ArrowShortcutOverlayService.available(activity)) false
      else if (WakeService.locked(activity) || !WakeService.allowed(activity)) {
        WakeService.stop(activity)
        false
      } else WakeService.takeDetection()
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("resumeWakeAfterVoice") {
      val activity = requireLaunchActivity()
      Build.VERSION.SDK_INT >= 33 && ArrowShortcutOverlayService.available(activity) && WakeService.resumeAfterVoice(activity)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopWake") {
      val context = checkNotNull(appContext.reactContext)
      if(WakeService.buddyActive()) WakeService.stopBuddyAndTasks(context) else WakeService.stop(context)
      true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("acquirePairedVoiceMic") {
      val activity = requireLaunchActivity()
      if (pairedMic != null) null
      else UUID.randomUUID().toString().let { token ->
        if (!WakeService.prepareForegroundMic(activity, token)) null
        else token.also { pairedMic = it }
      }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("releasePairedVoiceMic") { token: String ->
      releasePairedMic(token)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("assistantStopEpoch") { ArrowIslandSessions.stopEpoch().toDouble() }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopAssistantParticipants") {
      val context = checkNotNull(appContext.reactContext)
      // Revoke the shared epoch before any owner can invoke cleanup callbacks.
      ArrowIslandSessions.stopAll()
      WakeService.stop(context)
      voiceLaunch.stop()
      clearAppLaunch()
      PhoneAgentService.stop()
      true
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("systemShortcutStatus") {
      val context = checkNotNull(appContext.reactContext)
      mapOf("available" to ArrowShortcutOverlayService.available(context),
        "allowed" to ArrowShortcutOverlayService.allowed(context),
        "running" to ArrowShortcutOverlayService.running())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("openSystemShortcutPermission") {
      ArrowShortcutOverlayService.openPermissionSettings(requireLaunchActivity())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startSystemShortcut") {
      ArrowShortcutOverlayService.start(requireLaunchActivity(), false)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("startArrowIsland") {
      ArrowShortcutOverlayService.start(requireLaunchActivity(), true)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopSystemShortcut") {
      ArrowShortcutOverlayService.stop(appContext.reactContext)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("open") {
      check(Build.VERSION.SDK_INT >= 33) { "Phone Guide needs Android 13 or later." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      activity.startActivity(Intent(activity, MainActivity::class.java))
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("openCooperativeFixture") { mode: String ->
      CooperativeFixtureActivity.open(requireLaunchActivity(),mode)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("getCooperativeFixtureResult") {
      requireLaunchActivity()
      CooperativeFixtureActivity.result()
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("openDeviceFixture") {
      check(Build.VERSION.SDK_INT >= 33) { "Device Engine Lab needs Android 13 or later." }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing) { "Open Arrow to start the lab." }
      activity.startActivity(Intent(activity, DeviceFixtureActivity::class.java))
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("bluetoothInspectorState") { cancelPendingOnReturn: Boolean ->
      val enabled = inspectorEnabled()
      if (!enabled) {
        mapOf("enabled" to false)
      } else {
        val activity = appContext.currentActivity
        val mayShowSnapshot = activity != null && !activity.isFinishing && !activity.isDestroyed &&
          activity.hasWindowFocus()
        // Returning to Arrow ends an incomplete handoff. Preserve a completed
        // sanitized observation, but only expose it while Arrow is focused.
        var inspection = if (mayShowSnapshot || cancelPendingOnReturn) BluetoothSettingsObserver.status() else null
        if (cancelPendingOnReturn && inspection?.get("status") == "pending") {
          BluetoothSettingsObserver.stop()
          inspection = BluetoothSettingsObserver.status()
        }
        mapOf(
          "enabled" to true,
          "connected" to BluetoothSettingsObserver.connected(),
          "overlayBuild" to ArrowShortcutOverlayService.available(appContext.reactContext),
          "outlineAllowed" to (ArrowShortcutOverlayService.allowed(appContext.reactContext) &&
            !ArrowShortcutOverlayService.running()),
          "inspection" to if (mayShowSnapshot) inspection else null
        )
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("openBluetoothInspectorPermissionSettings") {
      val activity = requireInspectorActivity()
      val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).setPackage("com.android.settings")
      val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
      @Suppress("DEPRECATION")
      val handlers = activity.packageManager.queryIntentActivities(intent, flags)
      val components = handlers.mapNotNull { result ->
        val info = result.activityInfo ?: return@mapNotNull null
        val system = info.applicationInfo.flags and
          (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system || info.packageName != "com.android.settings" || !info.exported || !info.enabled ||
          (!info.permission.isNullOrEmpty() && activity.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        ) {
          return@mapNotNull null
        }
        ComponentName(info.packageName, info.name)
      }.distinct()
      val destination = components.singleOrNull()
        ?: throw IllegalStateException("System Accessibility settings are not available.")
      try {
        BluetoothSettingsObserver.stop()
        activity.startActivity(intent.setComponent(destination))
      } catch (_: ActivityNotFoundException) {
        throw IllegalStateException("System Accessibility settings are not available.")
      }
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("startBluetoothInspection") {
      BluetoothSettingsObserver.begin(requireInspectorActivity())
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("startBluetoothHighlight") {
      BluetoothSettingsObserver.begin(requireInspectorActivity(), highlight = true)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("finishPairingCheck") { id: String, verify: Boolean ->
      if (verify) requireInspectorActivity()
      BluetoothSettingsObserver.finishPairingCheck(id, verify)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("stopBluetoothInspection") {
      if (inspectorEnabled()) BluetoothSettingsObserver.stop()
    }.runOnQueue(Queues.MAIN)

    // Foreground-only, read-only Android signals. No broadcast receiver, storage,
    // configuration changes, app-launch side effects, or extra permissions.
    AsyncFunction("readScreenTimeoutMs") {
      val activity = requireLaunchActivity()
      Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, -1)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("readBatterySaverState") {
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed) {
        "Open Arrow to check Battery Saver."
      }
      val power = checkNotNull(activity.getSystemService(PowerManager::class.java)) {
        "Android Battery Saver state is unavailable."
      }
      power.isPowerSaveMode
    }.runOnQueue(Queues.MAIN)

    // Return only an inert package preview plus an ephemeral one-use token, never an Intent.
    AsyncFunction("previewApprovedApp") { target: String ->
      voiceLaunch.stop()
      clearAppLaunch()
      val activity = requireLaunchActivity()
      val component = resolveApprovedApp(activity, target)
      check(requireLaunchActivity() === activity) { "Open Arrow to use app shortcuts." }
      val observer = activity.window.decorView.viewTreeObserver
      check(observer.isAlive) { "Open Arrow to use app shortcuts." }
      val token = UUID.randomUUID().toString()
      val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (!focused && launchTicket?.token == token) clearAppLaunch()
      }
      val timeout = Runnable { if (launchTicket?.token == token) clearAppLaunch() }
      launchTicket = AppLaunchTicket(
        token, target, activity, component, SystemClock.elapsedRealtime() + 15_000, observer, focus, timeout
      )
      observer.addOnWindowFocusChangeListener(focus)
      launchHandler.postDelayed(timeout, 15_000)
      mapOf("token" to token, "packageName" to component.packageName)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("cancelApprovedAppPreview") { token: String ->
      if (launchTicket?.token == token) clearAppLaunch()
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("confirmApprovedApp") { token: String ->
      val preview = checkNotNull(launchTicket?.takeIf { it.token == token }) {
        "This app shortcut preview is no longer available."
      }
      clearAppLaunch() // Consume before attempting any handoff, even if resolution fails.
      val activity = requireLaunchActivity()
      check(activity === preview.activity && SystemClock.elapsedRealtime() < preview.expiresAt) {
        "This app shortcut preview expired."
      }
      val destination = resolveApprovedApp(activity, preview.target)
      check(destination == preview.component && requireLaunchActivity() === activity) {
        "The app shortcut destination changed. Preview again."
      }
      try {
        activity.startActivity(launcherIntent().setComponent(destination))
      } catch (_: ActivityNotFoundException) {
        throw IllegalStateException("The app shortcut is unavailable.")
      } catch (_: SecurityException) {
        throw IllegalStateException("Android didn’t accept the app shortcut.")
      }
      true // Android accepted startActivity; Arrow does not observe the target's screen.
    }.runOnQueue(Queues.MAIN)

    // Only these user-facing system screens can be opened through this bridge.
    // No extras, URI strings, explicit components or arbitrary intent actions.
    AsyncFunction("openApprovedSetting") { target: String ->
      val action = when (target) {
        "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        "display" -> Settings.ACTION_DISPLAY_SETTINGS
        "battery-saver" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
        "wifi" -> Settings.ACTION_WIFI_SETTINGS
        else -> throw IllegalArgumentException("This Android setting is not supported.")
      }
      val activity = checkNotNull(appContext.currentActivity) { "Arrow is not in the foreground." }
      check(activity.hasWindowFocus() && !activity.isFinishing) { "Open the Arrow app to continue." }
      val intent = Intent(action)
      // Do not use an implicit launch or system chooser: a non-system app
      // registering the same action must not become the Settings handoff.
      val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
      @Suppress("DEPRECATION")
      val handlers = activity.packageManager.queryIntentActivities(intent, flags)
      val components = handlers.mapNotNull { result ->
        val info = result.activityInfo ?: return@mapNotNull null
        val system = info.applicationInfo.flags and
          (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!system || !info.exported || !info.enabled) return@mapNotNull null
        ComponentName(info.packageName, info.name)
      }.distinct()
      val destination = components.singleOrNull()
        ?: throw IllegalStateException("A unique system Settings page is not available.")
      try {
        activity.startActivity(intent.setComponent(destination))
      } catch (_: ActivityNotFoundException) {
        throw IllegalStateException("This setting is not available on this Android device.")
      }
    }.runOnQueue(Queues.MAIN)
  }
}
