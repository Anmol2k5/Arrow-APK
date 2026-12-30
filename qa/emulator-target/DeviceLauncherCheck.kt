package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Compiled only into the disposable x86 test app. A Java instrumentation runner invokes this
 * one Android-typed method. R8 can rename every production Kotlin callback/class normally.
 * Only UI tests act on the synthetic calculator. No production test bridge or service is added.
 */
object DeviceLauncherCheck {
    private const val fixture = "dev.arrow.practice.calculator"
    private const val session = "synthetic-native-review"

    private fun requireStep(ok: Boolean, code: String) {
        if (!ok) throw AssertionError("DEVICE_LAUNCHER_" + code)
    }

    private fun waitUntil(ms: Long, check: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        do {
            if (check()) return true
            SystemClock.sleep(60)
        } while (SystemClock.elapsedRealtime() < end)
        return false
    }

    private fun <T> main(inst: Instrumentation, fn: () -> T): T {
        val op = FutureTask(Callable { fn() })
        inst.runOnMainSync(op)
        return op.get(2, TimeUnit.SECONDS)
    }

    private fun foreground(ui: UiAutomation, pkg: String): Boolean =
        ui.rootInActiveWindow?.packageName?.toString() == pkg

    private fun confirmButton(n: AccessibilityNodeInfo?, pkg: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (n == null || depth > 16 || n.packageName?.toString() != pkg) return null
        // Android's allCaps style can also expose uppercase text on the accessibility node.
        if (n.isVisibleToUser && n.isEnabled && n.isClickable &&
            n.text?.toString()?.equals("Continue", ignoreCase = true) == true &&
            n.className?.toString() == "android.widget.Button") return n
        for (i in 0 until n.childCount) {
            confirmButton(n.getChild(i), pkg, depth + 1)?.let { return it }
        }
        return null
    }

    @JvmStatic fun run(inst: Instrumentation, arrow: Activity) {
        val ui = inst.uiAutomation
        val pkg = arrow.packageName
        requireStep(pkg == "com.arrowcompanion.apk", "TARGET_PACKAGE")
        requireStep(waitUntil(5000) { main(inst) { arrow.hasWindowFocus() } }, "INITIAL_FOCUS")
        val tools = DeviceAppTools(arrow, { setOf(fixture) }, { it == session })
        val app = tools.discover("Arrow Practice Calculator").singleOrNull()
        requireStep(app?.packageName == fixture, "DISCOVERY")
        val spoken = "Open Arrow Practice Calculator"
        val voiceTarget = checkNotNull(DeviceVoiceLaunch.resolve(arrow, spoken))
        requireStep(voiceTarget.app == app, "VOICE_DISCOVERY")
        // Use PackageManager for the actual installed controlled target. A changed install
        // identity must not inherit a previous run's launch or Guide proof.
        requireStep(DeviceVoiceLaunch.installedIdentity(arrow,voiceTarget,false)==voiceTarget,"CURRENT_INSTALL")
        requireStep(DeviceVoiceLaunch.installedIdentity(arrow,voiceTarget.copy(updated=voiceTarget.updated+1),false)==null,"CHANGED_INSTALL")
        requireStep(DeviceVoiceLaunch.installedIdentity(arrow,voiceTarget.copy(uid=voiceTarget.uid+1),false)==null,"CHANGED_UID")
        requireStep(DeviceVoiceLaunch.installedIdentity(arrow,voiceTarget.copy(app=voiceTarget.app.copy(component="wrong.example/.Other")),false)==null,"CHANGED_LAUNCHER")
        val review = DeviceVoiceLaunch.Review(voiceTarget)
        val intent = checkNotNull(review.consume(DeviceVoiceLaunch.resolve(arrow, spoken)))
        requireStep(intent.component?.flattenToString() == voiceTarget.app.component &&
            intent.action == android.content.Intent.ACTION_MAIN &&
            intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER) && intent.data == null &&
            intent.extras == null, "VOICE_INTENT")
        requireStep(review.consume(voiceTarget) == null && waitUntil(2000) { foreground(ui, pkg) }, "VOICE_SINGLE_USE")
        val args = mapOf("component" to checkNotNull(app).component)
        val req = DeviceActionRequest(sessionId = session, actionId = "real-launch",
            targetPackage = fixture, type = DeviceActionType.OPEN_APP, observationId = null, arguments = args)
        requireStep(tools.prepare(req)?.component == app.component, "PREVIEW")
        requireStep(tools.prepare(req.copy(sessionId = "expired")) == null, "REJECT_EXPIRED")
        requireStep(tools.prepare(req.copy(arguments = mapOf("component" to "$fixture/bad.Target"))) == null, "REJECT_COMPONENT")
        requireStep(tools.prepare(req.copy(targetPackage = "com.android.settings", arguments = emptyMap())) == null, "REJECT_PACKAGE")
        val receipt = AtomicReference<DeviceActionResult?>()
        main(inst) { tools.reviewAndLaunch(req, receipt::set) }
        requireStep(receipt.get() == null && !foreground(ui, fixture), "NO_EARLY_LAUNCH")
        main(inst) { tools.cancel() }
        requireStep(waitUntil(3500) { receipt.get()?.status == DeviceStatus.CANCELLED }, "CANCEL_RECEIPT")
        requireStep(!foreground(ui, fixture), "CANCEL_LAUNCHED")
        requireStep(waitUntil(5000) { main(inst) { arrow.hasWindowFocus() } }, "RETURN_FOCUS")
        receipt.set(null)
        main(inst) { DeviceIntentReview.review(arrow, "OPEN_APP", fixture, args, receipt::set) }
        // Inspect only the intended Arrow review, never click a positive button in an unrelated app.
        var target: AccessibilityNodeInfo? = null
        requireStep(waitUntil(6000) {
            val root = ui.rootInActiveWindow
            val title = root?.findAccessibilityNodeInfosByText("Open application").orEmpty()
                .any { it.isVisibleToUser && it.text?.toString() == "Open application" }
            val destination = root?.findAccessibilityNodeInfosByText(fixture).orEmpty()
                .any { it.isVisibleToUser && it.text?.contains(app.component) == true }
            if (title && destination) target = confirmButton(root, pkg)
            target != null
        }, "CONFIRMATION_SURFACE")
        requireStep(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true, "CONFIRMATION_CLICK")
        // Separate a rejected/expired review from an accepted intent that never reached the fixture.
        // Report only enum values, never the activity title, destination or user data.
        requireStep(waitUntil(2500) { receipt.get() != null }, "HANDOFF_RECEIPT")
        val result = checkNotNull(receipt.get())
        requireStep(result.status == DeviceStatus.EXECUTED_UNVERIFIED && result.executed,
            "HANDOFF_" + result.status.name)
        requireStep(waitUntil(6000) { foreground(ui, fixture) }, "LAUNCHED_PACKAGE")
        requireStep(ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK), "BACK_DISPATCH")
        requireStep(waitUntil(5000) { foreground(ui, pkg) }, "BACK_FOREGROUND")
        inst.waitForIdleSync()
    }
    /**
     * Only in disposable x86 instrumentation target. UIAutomation supplies actual accessibility
     * nodes from one separately installed permissionless test fixture. The test models final ASR
     * and human approval, not microphone accuracy, OS AccessibilityService lifecycle or user taps.
     * Never accepts arbitrary packages, labels, URIs or free-form test commands.
     */
    @JvmStatic fun runLive(inst:Instrumentation, arrow:Activity):android.os.Bundle {
        val pkg="org.arrowqa.holdout.f539"
        val session="fixture-live-v5"
        val ui=inst.uiAutomation
        requireStep(arrow.packageName=="com.arrowcompanion.apk" &&
            android.os.Build.SUPPORTED_ABIS.any{it=="x86_64"},"V5_FIXTURE_X86")
        // Start only the known fixture with the same disposable signer, never any personal app.
        val pm=arrow.packageManager
        requireStep(pm.checkSignatures(arrow.packageName,pkg)==android.content.pm.PackageManager.SIGNATURE_MATCH,"V5_SIGNER")
        val intent=android.content.Intent("dev.arrow.qa.holdout.LIVE_TABS")
            .setClassName(pkg,"dev.arrow.qa.holdout.BoardActivity").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val start=SystemClock.elapsedRealtimeNanos()
        val battery=arrow.getSystemService(android.os.BatteryManager::class.java)
        fun energy():Long?=runCatching{battery?.getLongProperty(android.os.BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)}
            .getOrNull()?.takeIf{it>0}
        val initialEnergy=energy()
        val info=ui.serviceInfo
        val originalFlags=info.flags
        info.flags=info.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo=info
        try {
        main(inst){arrow.startActivity(intent)}
        requireStep(waitUntil(6000){foreground(ui,pkg)},"V5_FIXTURE_FOREGROUND")
        val active=java.util.concurrent.atomic.AtomicBoolean(true)
        val source={if(active.get())ui.rootInActiveWindow?.takeIf{it.packageName?.toString()==pkg} else null}
        val window=checkNotNull(source()).windowId
        fun raw():AgentScreenPolicy.Page?=AgentScreen.scan(source,pkg,guideActive={active.get()&&foreground(ui,pkg)})
            ?.takeIf{it.window==window}
        fun observe()=raw()?.let{DeviceScreenProjection.snapshot(it)}
        val scope=VoiceChoiceCohort.Scope(session,pkg,window,1,1,0)
        val policy=DeviceActionPolicy(SystemClock::elapsedRealtime)
        requireStep(policy.startFromNativeUser(session,pkg),"V5_SESSION")
        try{
            val baseline=checkNotNull(observe())
            val cohort=checkNotNull(VoiceChoiceCohort.Binding.create(session,pkg,baseline))
            val pos=checkNotNull(DeviceBrain.relativeTab("second tab"))
            val goal=checkNotNull(cohort.relative(pos,baseline))
            requireStep(goal !in cohort.selectedLabels,"V5_DISTINCT_INITIAL")
            val turn=LiveNavigation(scope,SystemClock.elapsedRealtime())
            val sent=AtomicReference<DeviceObservation?>()
            var dispatches=0
            val engine=DeviceBrain(session,pkg,goal,cohort,{observe()?.also(sent::set)?.let{session to it}}){request->
                val before=checkNotNull(sent.get())
                val ticket=checkNotNull(policy.stage(request,before).ticket)
                val fresh=checkNotNull(observe())
                check(policy.approveFromNativeUser(ticket,request,fresh))
                val lease=checkNotNull(policy.consume(ticket,request,fresh))
                check(policy.consume(ticket,request,fresh)==null)
                val at=SystemClock.elapsedRealtime()
                val dispatch=DeviceActionExecutor.checked(request,before,SystemClock::elapsedRealtime,{policy.isCurrent(lease) && active.get()}){element,perform->
                    var handled=false
                    AgentScreen.scan(source,pkg,guideActive={active.get() && foreground(ui,pkg)}){frame,refs->
                        val idx=DeviceScreenProjection.indexForId(before,element.id)
                        val projected=DeviceScreenProjection.snapshot(frame,receipt=before.id)
                        if(frame.window==window && idx!=null && projected!=null &&
                            DeviceScreenProjection.matches(before,projected,SystemClock.elapsedRealtime())){
                            val n=refs.getOrNull(idx)
                            if(n!=null && n.packageName?.toString()==pkg && n.windowId==window &&
                                n.className=="android.widget.Button" && n.isEnabled && n.isVisibleToUser &&
                                n.isClickable && !n.isEditable && !n.isPassword && n.text?.toString()==goal)
                                handled=perform(DeviceActionExecutor.NativeOperation(send={
                                    check(++dispatches==1);n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                }))
                        }
                    }
                    handled
                }
                check(dispatch.executed && !dispatch.verified)
                var result:DeviceActionResult?=null
                waitUntil(2000){
                    val after=observe()
                    if(after!=null) result=DeviceActionVerifier.verify(request,before,after,true,at,SystemClock.elapsedRealtime()){!policy.isCurrent(lease)}
                    result?.verified==true
                }
                policy.finish(lease);checkNotNull(result)
            }
            check(engine.requireVoiceNomination(cohort))
            val beginPlan=SystemClock.elapsedRealtimeNanos()
            val brain=AgentBrain.onDevice(engine,SystemClock::elapsedRealtime)
            check(brain.turn(engine.goal)==AgentBrain.Result.COMPLETE)
            val latency=SystemClock.elapsedRealtimeNanos()-beginPlan
            // Independently verify Android widget and fixture-owned visible effect counter, not an engine receipt.
            val tree=checkNotNull(source())
            val widget=tree.findAccessibilityNodeInfosByText(goal).singleOrNull{it.isSelected && it.text?.toString()==goal}
            requireStep(widget!=null && widget.windowId==window && dispatches==1,"V5_SELECTED")
            requireStep(tree.findAccessibilityNodeInfosByText("Fixture settled: 1 / "+goal).any{
                it.isVisibleToUser && it.text?.toString()=="Fixture settled: 1 / "+goal
            },"V5_ORACLE_COUNT")
            val next=scope.copy(generation=2)
            check(turn.finish(true,next,SystemClock.elapsedRealtime()) && turn.consume(next,SystemClock.elapsedRealtime()) &&
                !turn.consume(next,SystemClock.elapsedRealtime()))
            return android.os.Bundle().apply{
                putInt("arrow_v5_os_inputs",dispatches);putLong("arrow_v5_plan_to_verify_ns",latency)
                putLong("arrow_v5_trial_total_ns",SystemClock.elapsedRealtimeNanos()-start)
                val end=energy()
                if(initialEnergy!=null && end!=null){
                    putLong("arrow_v5_start_energy_nwh",initialEnergy);putLong("arrow_v5_end_energy_nwh",end)
                }
            }
        } finally { active.set(false);policy.stop() }
        } finally {info.flags=originalFlags;ui.serviceInfo=info}
    }

    /** Disposable x86 probe. Uses real fixture nodes and Android input, not microphone or bound service evidence. */
    @JvmStatic fun runRuntimeV12(inst:Instrumentation, arrow:Activity):android.os.Bundle {
        val pkg="org.arrowqa.holdout.f539"; val ui=inst.uiAutomation
        check(arrow.packageName=="com.arrowcompanion.apk" && android.os.Build.SUPPORTED_ABIS.any{it=="x86_64"})
        check(arrow.packageManager.checkSignatures(arrow.packageName,pkg)==android.content.pm.PackageManager.SIGNATURE_MATCH)
        var total=0
        for(mode in 0..2){
            val intent=android.content.Intent("dev.arrow.qa.holdout.RUNTIME_V12").setClassName(pkg,"dev.arrow.qa.holdout.BoardActivity")
                .putExtra("variation",mode).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
            main(inst){arrow.startActivity(intent)}
            fun root()=ui.rootInActiveWindow?.takeIf{it.packageName?.toString()==pkg}
            fun visible(label:String)=root()?.findAccessibilityNodeInfosByText(label)?.count{it.isVisibleToUser && it.text?.toString()==label} ?: 0
            check(waitUntil(5000){visible("Rock collection")==1 && visible("Basalt")==if(mode==1)2 else 1})
            val window=checkNotNull(root()).windowId
            var active=true
            val ref={root()?.takeIf{active && it.windowId==window}}
            val uid=checkNotNull(AgentRuntime.Goal.parse("go to Basalt"))
            val callbacks=java.util.PriorityQueue<Pair<Long,()->Unit>>(compareBy{it.first})
            var dispatches=0;var end:String?=null
            val port=object:AgentRuntime.Port {
                override fun active()=active && foreground(ui,pkg)
                override fun now()=SystemClock.elapsedRealtime()
                override fun read()=AgentScreen.scan(ref,pkg,guideActive={active()})
                override fun later(ms:Long,run:()->Unit){callbacks.add(now()+ms to run)}
                override fun review(label:String,accept:()->Unit){if(label=="Basalt" && active())accept()}
                override fun share(labels:List<String>,accept:()->Unit)=error("external processing not authorized")
                override fun locate(page:AgentScreenPolicy.Page,label:String,reply:(Boolean)->Unit){reply(false)}
                override fun editor(input:VoiceAppSearch):AgentRuntime.Editor?=null
                override fun reviewSearch(prompt:String,accept:()->Unit)=error("unexpected edit")
                override fun plan(work:()->Int,reply:(Int)->Unit)=error("offline test")
                override fun perform(page:AgentScreenPolicy.Page,index:Int,step:AgentStep):Boolean {
                    var dispatched=false
                    AgentScreen.scan(ref,pkg,guideActive={active()}){fresh,refs->
                        if(active() && fresh.window==window && step.verb=="tap" && step.label=="Basalt"
                            && AgentScreenPolicy.authorized(page,fresh,index,step.verb,step.text)){
                            val target=fresh.targets.getOrNull(index)
                            val n=target?.let{refs.getOrNull(it.index)}
                            if(n!=null && n.packageName?.toString()==pkg && n.windowId==window && n.className=="android.widget.Button"
                                && n.isVisibleToUser && n.isEnabled && n.isClickable && !n.isEditable && !n.isPassword && n.text?.toString()=="Basalt"){
                                check(++dispatches==1);dispatched=n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                            }
                        }
                    }
                    return dispatched
                }
                override fun clear(){callbacks.clear()}
                override fun finish(message:String){check(end==null);end=message}
            }
            val runtime=AgentRuntime(uid,port); val deadline=SystemClock.elapsedRealtime()+12_000L
            try{
                runtime.start()
                while(end==null && SystemClock.elapsedRealtime()<deadline){
                    val event=callbacks.peek() ?: break
                    if(event.first<=SystemClock.elapsedRealtime())callbacks.remove().second()
                    else SystemClock.sleep(minOf(40L,event.first-SystemClock.elapsedRealtime()).coerceAtLeast(1))
                }
                check(end!=null && runtime.completed(uid)==(mode==0))
                when(mode){
                    0->check(visible("Record 0 / activations 1")==1 && dispatches==1)
                    1->check(visible("Rock collection")==1 && dispatches==0)
                    2->check(visible("Rock collection")==1 && dispatches==1)
                }
                total+=dispatches
            }finally{active=false;runtime.cancel();callbacks.clear()}
        }
        return android.os.Bundle().apply{putInt("v12_fixture_variations",3);putInt("v12_os_inputs",total)}
    }
}
