package dev.arrow.apk

import android.app.UiAutomation
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Injected only into the disposable emulator build. No service permission is changed. */
object CatalogCheck {
    // Only fixture constants and enum names reach CI annotations. The original exception
    // stays in the bounded instrumentation trace for local debugging.
    @Volatile private var stepCode = "INIT"
    @JvmStatic fun run(context:Context, ui:UiAutomation) {
        stepCode = "INIT"
        try {
            runChecks(context, ui)
        } catch (failure: Throwable) {
            if (stepCode == "INIT") throw failure
            throw AssertionError("CATALOG_BRAIN_$stepCode", failure)
        }
    }

    private fun runChecks(context:Context, ui:UiAutomation) {
        // Exercise the release-minified production parser on ART before the UI work.
        try {
            check(AgentBrain.parse("{\"choice\":1}",2)==1 && AgentBrain.parse("{\"choice\":3}",2)==null &&
                AgentBrain.parse("{\"choice\":1,\"extra\":2}",2)==null) { "CATALOG_BRAIN_PARSE" }
        } catch (failure: ExceptionInInitializerError) {
            throw AssertionError("CATALOG_BRAIN_INIT_" + (failure.cause?.javaClass?.simpleName ?: "Unknown"), failure)
        }
        stepCode = "BUDDY"
        val buddyCheck = java.util.concurrent.FutureTask<Intent> { checkBuddy(context) }
        android.os.Handler(android.os.Looper.getMainLooper()).post(buddyCheck)
        val trustedSettings=buddyCheck.get(10, java.util.concurrent.TimeUnit.SECONDS)
        // Exact service tests below use a controlled transcript, not an acoustic microphone.
        // Verify a real, read-only Android Settings handoff in the disposable AVD.
        stepCode = "SETTINGS"
        val settingsPkg=checkNotNull(trustedSettings.component).packageName
        context.startActivity(trustedSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val settingsDeadline=SystemClock.elapsedRealtime()+10000
        while(ui.rootInActiveWindow?.packageName?.toString()!=settingsPkg && SystemClock.elapsedRealtime()<settingsDeadline)
            SystemClock.sleep(120)
        check(ui.rootInActiveWindow?.packageName?.toString()==settingsPkg){"Real Settings handoff did not become foreground"}
        val pkg="dev.arrow.catalog"
        val info=ui.serviceInfo
        val previous=info.flags
        info.flags=previous or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        ui.serviceInfo=info
        try {
            stepCode = "REVIEWED_PLACE"
            checkPublicPlace(context,ui,pkg)
            stepCode = "V3_SCOPED_VISIBLE_GOAL"
            checkScopedVisibleGoal(context,ui,pkg)
            stepCode = "DEMONSTRATED_TAB_JOURNEY"
            checkDemonstratedTabJourney(context,ui,pkg)
            stepCode = "VISION_GUIDE"
            checkVisionGuide(context,ui,pkg)
            stepCode = "FIRST_MENU"
            checkBrainRoute(context,ui,pkg)
            val source:()->AccessibilityNodeInfo?={
                ui.rootInActiveWindow?.takeIf { it.packageName?.toString()==pkg }
            }
            stepCode = "ROTATION"
            val beforeRotation=awaitPage(source,pkg){page -> page.targets.any {it.label=="Browse books"}}
            checkRotation(ui,source,pkg,beforeRotation)
            stepCode = "TOUR"
            val first=awaitPage(source,pkg){page -> page.targets.any {it.label=="Browse books"}}
            val where=checkNotNull(AgentBuddyScreen.parse("Circle Browse books"))
            val initialRead=checkNotNull(AgentScreen.scan(source,pkg,guideActive={true}))
            check(AgentBuddyScreen.answer(initialRead,where)?.box!=null)
            check(AgentScreen.scan(source,pkg,guideActive={false})==null)
            val tour=AgentControlTour(first,first.time)
            val descriptions=checkNotNull(tour.read(first,first.time))
            val browse=descriptions.controls.single { it.label=="Browse books" }
            check(browse.role==AgentScreenPolicy.Role.BUTTON && browse.box.left<browse.box.right)
            check(tour.explanation(browse,"hi").contains("टैप"))
            val reviewed=first.targets.indexOfFirst{it.label=="Browse books"}
            check(reviewed>=0)
            // Exercise the new native engine review policy against the real synthetic catalog tree.
            stepCode = "STALE"
            val policy=DeviceActionPolicy(SystemClock::elapsedRealtime)
            check(policy.startFromNativeUser("catalog-stale",pkg))
            // Re-read after the native session starts (observations cannot predate their scope).
            val reviewedPage=awaitPage(source,pkg){it.targets.any {t->t.label=="Browse books"}}
            val snapshot=checkNotNull(DeviceScreenProjection.snapshot(reviewedPage))
            val nativeIndex=reviewedPage.targets.single{it.label=="Browse books"}.index
            val target=checkNotNull(DeviceScreenProjection.elementIdForIndex(snapshot,nativeIndex))
            val request=DeviceActionRequest(sessionId="catalog-stale",actionId="browse-stale",
                observationId=snapshot.id,targetPackage=pkg,type=DeviceActionType.TAP,targetElementId=target)
            val approval=checkNotNull(policy.stage(request,snapshot).ticket){"Catalog target unavailable to Device Engine"}
            stepCode = "SWITCH"
            clickFixtureControl(source,"Switch layout")
            val ambiguous=awaitPage(source,pkg){page ->
                page.nodes.count {it.labels.contains("Browse books")} >= 2
            }
            check(ambiguous.targets.none {it.label=="Browse books"}){"Duplicate became actionable"}
            val ambiguousSnapshot=checkNotNull(DeviceScreenProjection.snapshot(ambiguous))
            check(!policy.approveFromNativeUser(approval,request,ambiguousSnapshot)){"Device Engine accepted stale native approval"}
            policy.stop();check(!policy.isActive("catalog-stale"))
            check(AgentBuddyScreen.answer(ambiguous,where)?.box==null)
            val changed=checkNotNull(tour.read(ambiguous,ambiguous.time))
            check(browse !in changed.controls && changed.controls.none { it.label=="Browse books" })
            tour.stop()
            check(tour.read(ambiguous,ambiguous.time)==null)
            var consumed=false
            check(!AgentScreen.perform(source,first,reviewed,AgentStep("tap","Browse books","")){
                consumed=true
                true
            } && !consumed){"Stale approval reached the executor"}
            clickFixtureControl(source,"Switch layout")
            awaitPage(source,pkg){page -> page.targets.any{it.label=="Browse books"}}
            stepCode = "DOWNLOAD"
            val downloadRead=checkNotNull(AgentScreen.scan(source,pkg,guideActive={true}))
            val download=checkNotNull(AgentBuddyScreen.parse("Is screen par download button kahan hai?"))
            val marked=checkNotNull(AgentBuddyScreen.answer(downloadRead,download)?.box)
            check(downloadRead.nodes.single { it.guideOnlyName=="Download" }.box==marked)
            check(downloadRead.resolveLabel("tap","Download")==null && downloadRead.targets.none { it.label=="Download" })
            clickFixtureControl(source,"Show account screen")
            val accountDeadline=SystemClock.elapsedRealtime()+7000
            while(!contains(source(),"Fixture account screen") && SystemClock.elapsedRealtime()<accountDeadline)
                SystemClock.sleep(100)
            check(contains(source(),"Fixture account screen")){"Synthetic account dialog did not open"}
            stepCode = "ACCOUNT"
            val account=AgentScreen.scan(source,pkg)
            check(account==null || (account.nodes.none{it.edit || it.labels.any { label -> label.contains("password",true) }} &&
                account.targets.none{it.verbs.contains("type")})){"Account UI was not filtered"}
            clickFixtureControl(source,"Dismiss","android:id/button2")
            val recovered=awaitPage(source,pkg){page -> page.targets.any{it.label=="Browse books"}}
            check(recovered.time>=first.time && recovered.pkg==first.pkg){"Did not recover the original fixture window"}
            val plan=AgentPlan(listOf(AgentStep("tap","Browse books",""),
                AgentStep("type","Search","Moon"),AgentStep("forward","","")))
            val automation=AgentAutomation(pkg,plan)
            while(!plan.done){
                val step=checkNotNull(plan.current)
                var ready:AgentScreenPolicy.Page?=null
                var index=-1
                val deadline=SystemClock.elapsedRealtime()+12000
                while(ready==null && SystemClock.elapsedRealtime()<deadline){
                    SystemClock.sleep(300)
                    val page=AgentScreen.scan(source,pkg) ?: continue
                    index=page.targets.indices.singleOrNull{step.matches(page.targets[it].label,page.targets[it].verbs)} ?: continue
                    ready=page
                }
                stepCode = "DISCOVERY"
                val before=checkNotNull(ready){"Could not verify discovery "+step.verb}
                if(plan.index==0){
                    // The read-only waiter sees the real fixture twice; it cannot navigate
                    // away, advance the plan or authorize the following semantic action.
                    val waiter=AgentReadWait(before,step,SystemClock.elapsedRealtime())
                    var observed=AgentReadWait.Result.WAITING
                    repeat(6){
                        if(observed==AgentReadWait.Result.WAITING){
                            SystemClock.sleep(320)
                            val next=AgentScreen.scan(source,pkg)
                            observed=waiter.next(next,SystemClock.elapsedRealtime())
                        }
                    }
                    check(observed==AgentReadWait.Result.FOUND && plan.index==0){"Read-only result evidence unavailable"}
                }
                if(plan.index==0){
                    check(AgentAutomation(pkg,plan).candidate(before,0)==null){"Unreviewed navigation tap"}
                }else{
                    val proposed=checkNotNull(automation.candidate(before,0)){"Auto did not resolve "+step.verb}
                    check(proposed.step==step && proposed.index==index && plan.select(before,proposed,0))
                }
                val ticket=plan.review(SystemClock.elapsedRealtime())
                if(plan.index==0) {
                    val gate=DeviceActionPolicy(SystemClock::elapsedRealtime)
                    check(gate.startFromNativeUser("catalog-review",pkg))
                    // Use the production planner adapter, Android accessibility tree and executor.
                    // Only ChatGPT and the physical approval are simulated in this disposable app.
                    var dispatched=false
                    lateinit var initial:AgentScreenPolicy.Page
                    lateinit var observed:DeviceObservation
                    val adapter=DeviceBrain("catalog-review",pkg,"Search",read={
                        initial=awaitPage(source,pkg){p->p.targets.any{t->t.label==if(dispatched)"Search" else "Browse books"}}
                        observed=checkNotNull(DeviceScreenProjection.snapshot(initial))
                        "catalog-review" to observed
                    }, review={ req ->
                        val targetIndex=initial.targets.indexOfFirst{it.label=="Browse books"}
                        val element=checkNotNull(DeviceScreenProjection.elementIdForIndex(observed,initial.targets[targetIndex].index))
                        check(req.targetElementId==element && req.type==DeviceActionType.TAP)
                        val started = SystemClock.elapsedRealtime()
                        val approval=checkNotNull(gate.stage(req,observed).ticket)
                        val fresh=checkNotNull(DeviceScreenProjection.snapshot(awaitPage(source,pkg){it.targets.any{t->t.label=="Browse books"}}))
                        check(gate.approveFromNativeUser(approval,req,fresh))
                        val lease=checkNotNull(gate.consume(approval,req,fresh))
                        val result=DeviceActionExecutor.checked(req,observed,SystemClock::elapsedRealtime,{gate.isCurrent(lease)}) { _,consume ->
                            consume(DeviceActionExecutor.NativeOperation(send={
                                AgentScreen.perform(source,initial,targetIndex,step){gate.isCurrent(lease) && plan.consume(ticket,SystemClock.elapsedRealtime())}
                            }))
                        }
                        gate.finish(lease)
                        check(result.executed && !result.verified && result.status==DeviceStatus.EXECUTED_UNVERIFIED){"Device Engine dispatch not acknowledged"}
                        check(gate.consume(approval,req,fresh)==null){"Device Engine allowed duplicate approval"}
                        dispatched=true
                        val after=awaitPage(source,pkg){it.targets.any { t->t.label=="Search" && "type" in t.verbs }}
                        DeviceActionVerifier.verify(req,observed,DeviceScreenProjection.snapshot(after),true,
                            started,SystemClock.elapsedRealtime()){false}
                    })
                    val model=object:AgentBrain.Model {
                        override fun choose(prompt:String):String {
                            check(!dispatched && "Browse books" in prompt && pkg !in prompt && "Show account screen" !in prompt)
                            return """{"choice":1}"""
                        }
                        override fun cancel() {}
                    }
                    stepCode = "SEARCH"
                    val outcome=AgentBrain(adapter,model).turn(adapter.goal)
                    check(dispatched && outcome==AgentBrain.Result.COMPLETE){"Brain to Device Engine failed: $outcome"}
                    gate.stop()
                } else check(AgentScreen.perform(source,before,index,step){plan.consume(ticket,SystemClock.elapsedRealtime())}){
                    "Could not verify dispatch "+step.verb
                }
                stepCode = "ACTION_PROOF"
                val proof=AgentActionProof(before,index,step,SystemClock.elapsedRealtime())
                var outcome=AgentActionProof.Result.WAIT
                for(i in 1..8){
                    SystemClock.sleep(400)
                    val after=AgentScreen.scan(source,pkg) ?: continue
                    // A loading animation or transient dialog is not the Search destination.
                    if(plan.index==0 && after.targets.none{it.label=="Search" && it.verbs.contains("type")}) continue
                    outcome=proof.sample(after,SystemClock.elapsedRealtime())
                    if(outcome!=AgentActionProof.Result.WAIT)break
                }
                check(if(plan.index==0) outcome==AgentActionProof.Result.NAVIGATION_CHANGE
                    else outcome==AgentActionProof.Result.VERIFIED){"Could not verify result "+step.verb}
                plan.observe(true)
            }
        } finally {
            info.flags=previous
            ui.serviceInfo=info
        }
    }

    /** Real platform-backed read of synthetic class, selection, progress state and a
     * scroll action. Does not use taps, microphone, screenshots or assert live app support. */
    /** Offline AVD-only scenario. Production policy rejects the fixture package. A
     * test-only detached projection exercises the same matcher with the expected public
     * app ID. That projection is NEVER passed to the Android executor. Actual dispatch is
     * separately bound to two current fixture-pkg scans, by a synthetic review decision. */
    private fun checkPublicPlace(context:Context,ui:UiAutomation,pkg:String) {
        val query="Example Venue";val k=PublicResultStep.Kind.PLACE
        fun launch(duplicate:Boolean)=context.startActivity(Intent().setClassName(pkg,"$pkg.LibraryActivity")
            .putExtra("detail_fixture",true).putExtra("duplicate_results",duplicate)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val source:()->AccessibilityNodeInfo?={ui.rootInActiveWindow?.takeIf{it.packageName?.toString()==pkg}}
        fun project(p:AgentScreenPolicy.Page)=AgentScreenPolicy.Page(k.pkg,p.window,p.frame,p.nodes,p.time,p.context)
        fun results(duplicate:Boolean):AgentScreenPolicy.Page {
            launch(duplicate)
            return awaitPage(source,pkg){p->p.nodes.count{it.id=="result_title" && it.visibleText==query}==(if(duplicate)2 else 1) &&
                    p.nodes.any{it.edit && it.value==query} && p.nodes.count{it.row!=null}==2}
        }
        val ambiguous=results(true)
        check(PublicResultStep.resolve(project(ambiguous),k,query)==null)
        results(false)
        val before=checkNotNull(AgentScreen.scan(source,pkg,strictResourceOwner=true))
        check(PublicResultStep.resolve(before,k,query)==null)
        val choice=checkNotNull(PublicResultStep.resolve(project(before),k,query))
        val index=checkNotNull(before.resolveLabel("tap",query))
        check(index==choice.index && before.targets[index].label==query)
        SystemClock.sleep(680)
        check(choice.claim(SystemClock.elapsedRealtime()) && !choice.claim(SystemClock.elapsedRealtime()))
        check(AgentScreen.perform(source,before,index,AgentStep("tap",query,""),strictResourceOwner=true){
            source()?.windowId==before.window
        })
        var verified=false
        val stop=SystemClock.elapsedRealtime()+3500
        while(SystemClock.elapsedRealtime()<stop){
            val p=AgentScreen.scan(source,pkg,strictResourceOwner=true)
            if(p!=null && choice.verified(project(p),SystemClock.elapsedRealtime())){verified=true;break}
            SystemClock.sleep(180)
        }
        check(verified){"Typed place detail not verified after fixture tap"}
    }

    /** V3 brain receives real Android accessibility snapshots from a controlled activity.
     * Seeing an already-visible public tab twice is proof of presence, not permission to tap it.
     * Changing the selected tab between samples must restart stabilization. There is no
     * arbitrary gesture, account, microphone, provider call or real third-party app here. */
    private fun checkScopedVisibleGoal(context:Context,ui:UiAutomation,pkg:String){
        context.startActivity(Intent().setClassName(pkg,"$pkg.TabPracticeActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val src:()->AccessibilityNodeInfo?={ui.rootInActiveWindow?.takeIf {it.packageName?.toString()==pkg}}
        fun observation(selected:String):DeviceObservation{
            val p=awaitPage(src,pkg){page->page.nodes.count { it.selected && selected in it.labels }==1}
            return checkNotNull(DeviceScreenProjection.snapshot(p))
        }
        val owner="controlled-v3-visible-tab"
        val g=checkNotNull(DeviceScrollSearch.spoken("scroll down until you see Library"))
        val a=observation("Music")
        val task=checkNotNull(DeviceScrollSearch.start(owner,a,g,SystemClock.elapsedRealtime()))
        check(task.observe(owner,a,SystemClock.elapsedRealtime())==DeviceScrollSearch.Step.Stabilize)
        // Test driver simulates manual navigation. It never clicks the requested Library target.
        clickFixtureControl(src,"Albums");SystemClock.sleep(300)
        val b=observation("Albums")
        check(a.windowId==b.windowId && a.fingerprint!=b.fingerprint)
        check(task.observe(owner,b,SystemClock.elapsedRealtime())==DeviceScrollSearch.Step.Stabilize)
        SystemClock.sleep(320)
        val c=observation("Albums")
        check(task.observe(owner,c,SystemClock.elapsedRealtime())==DeviceScrollSearch.Step.Found)
        check(task.confirmedScrolls==0 && c.elements.single { it.label=="Library" }.selected!=true)
        val stopped=checkNotNull(DeviceScrollSearch.start(owner,c,g,SystemClock.elapsedRealtime()))
        stopped.cancel()
        check(stopped.observe(owner,observation("Albums"),SystemClock.elapsedRealtime()) is DeviceScrollSearch.Step.Stop)
    }

    /** Real platform views, two independently read snapshots per manual selection, then a
     * full replay through DeviceBrain, real Android performAction and postcondition sampling.
     * The explicit tap and approval actor is the test driver, not a real user microphone.
     * No personal apps, network, provider, or permission setup. */
    private fun checkDemonstratedTabJourney(context:Context,ui:UiAutomation,pkg:String){
        context.startActivity(Intent().setClassName(pkg,"$pkg.TabPracticeActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val source:()->AccessibilityNodeInfo?={ui.rootInActiveWindow?.takeIf {it.packageName?.toString()==pkg}}
        fun now()=SystemClock.elapsedRealtime()
        val sid="isolated-tab-demo";val grant="fixture-tab-grant"
        fun observed(selected:String):TabDemonstration.Frame {
            val first=awaitPage(source,pkg){p->
                p.nodes.count { it.selected && selected in it.labels }==1 &&
                    p.nodes.any {"Albums" in it.labels} && p.nodes.any {"Music" in it.labels}
            }
            return checkNotNull(TabDemonstration.read(checkNotNull(DeviceScreenProjection.snapshot(first)),pkg))
        }
        val baseline=observed("Music");val demo=checkNotNull(TabDemonstration.start(sid,grant,1,now(),baseline))
        for(tab in listOf("Albums","Library")){
            clickFixtureControl(source,tab)
            val first=observed(tab);SystemClock.sleep(250)
            val second=observed(tab)
            check(demo.record(first,second,sid,grant,1,now())==TabDemonstration.Result.RECORDED)
        }
        val shape=checkNotNull(demo.consume(sid,grant,1,now()));check(shape=="AL")
        check(demo.consume(sid,grant,1,now())==null)
        val order=checkNotNull(VerifiedRoute.tabOrder(shape))
        val scope=NavigationJourney.Scope(sid,pkg,baseline.window,1)
        val journey=checkNotNull(NavigationJourney.start(order,scope,now()))
        val gate=DeviceActionPolicy(::now);check(gate.startFromNativeUser(sid,pkg))
        try{
            lateinit var page:AgentScreenPolicy.Page;lateinit var obs:DeviceObservation
            fun scan():Pair<String,DeviceObservation>? {
                if(!gate.isActive(sid))return null
                page=AgentScreen.scan(source,pkg) ?: return null
                obs=DeviceScreenProjection.snapshot(page) ?: return null
                return if(obs.windowId==scope.window)sid to obs else null
            }
            for(expected in order){
                val leg=checkNotNull(journey.issue(scope,now()));check(leg.label==expected)
                var approvals=0
                val adapter=DeviceBrain(sid,pkg,leg.label,::scan){req->
                    val before=obs;val original=page
                    val target=before.elements.single { it.id==req.targetElementId }
                    check(target.label==expected && req.type==DeviceActionType.TAP)
                    val index=original.targets.indexOfFirst { it.label==expected &&
                        DeviceScreenProjection.elementIdForIndex(before,it.index)==target.id }
                    check(index>=0)
                    val ticket=checkNotNull(gate.stage(req,before).ticket)
                    val fresh=checkNotNull(scan()).second;check(gate.approveFromNativeUser(ticket,req,fresh))
                    approvals++;val lease=checkNotNull(gate.consume(ticket,req,fresh));val started=now()
                    try {
                        val sent=DeviceActionExecutor.checked(req,before,::now,{gate.isCurrent(lease)}){_,accept ->
                            accept(DeviceActionExecutor.NativeOperation(send={
                                AgentScreen.perform(source,original,index,AgentStep("tap",expected,"")){gate.isCurrent(lease)}
                            }))
                        }
                        check(sent.executed && !sent.verified)
                        val verifier=DeviceActionVerifier.Poll(req,before,true,started,{!gate.isCurrent(lease)})
                        var result:DeviceActionResult?=null
                        repeat(8){if(result==null){SystemClock.sleep(300);result=verifier.sample(scan()?.second,now())}}
                        checkNotNull(result).also { check(it.status==DeviceStatus.VERIFIED && "selection_changed" in it.evidence) }
                    } finally {gate.finish(lease)}
                }
                val brain=AgentBrain.onDevice(adapter,::now)
                check(brain.turn(adapter.goal)==AgentBrain.Result.COMPLETE && approvals==1)
                check(journey.verified(leg,expected,adapter.verifiedWindow(),scope,now()))
            }
            check(journey.status==NavigationJourney.Status.COMPLETE)
        }finally{gate.stop()}
    }

    private fun checkVisionGuide(context:Context,ui:UiAutomation,pkg:String) {
        context.startActivity(Intent().setClassName(pkg,"$pkg.LibraryActivity").putExtra("vision_fixture",true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val source:()->AccessibilityNodeInfo?={ui.rootInActiveWindow?.takeIf{it.packageName?.toString()==pkg}}
        val end=SystemClock.elapsedRealtime()+10_000L
        do{
            val page=AgentScreen.scan(source,pkg,guideActive={true})
            if(page!=null && page.nodes.any{it.announcesLoading} && page.nodes.any{it.selected} &&
                page.nodes.any{it.scrollable}){
                val loading=checkNotNull(AgentBuddyScreen.parse("Is this screen loading?"))
                val selected=checkNotNull(AgentBuddyScreen.parse("कौन सा टैब खुला है?"))
                val scroll=checkNotNull(AgentBuddyScreen.parse("Where can I scroll?"))
                check(AgentBuddyScreen.answer(page,loading)?.text?.contains("as loading")==true)
                check(AgentBuddyScreen.answer(page,selected)?.let{it.text=="चयनित टैब: वीडियो।" && it.box!=null}==true)
                check(AgentBuddyScreen.answer(page,scroll)?.let{it.text.contains("scroll area") && it.box!=null}==true)
                check(page.targets.none{it.label=="Videos"})
                return
            }
            SystemClock.sleep(175)
        }while(SystemClock.elapsedRealtime()<end)
        error("Vision fixture missing stable platform metadata")
    }

    /** Real separate Android activity, projection, policy, action dispatch, two samples of the
     * resulting UI, and repeated final observations. Model and native user decisions are fixtures.
     * No backend account, platform accessibility grant, or physical speech is simulated as passed. */
    private fun checkBrainRoute(context:Context,ui:UiAutomation,pkg:String) {
        context.startActivity(Intent().setClassName(pkg,"$pkg.LibraryActivity")
            .putExtra("brain_fixture",true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val source:()->AccessibilityNodeInfo?={ui.rootInActiveWindow?.takeIf {it.packageName?.toString()==pkg}}
        fun uniqueMenu()=awaitPage(source,pkg){p->p.targets.count{it.label=="Menu"}==1}
        fun duplicates()=awaitPage(source,pkg){p->p.nodes.count{n->"Menu" in n.labels}==2}
        uniqueMenu()
        // Case 1 changes a real view while the model is thinking. Case 2 stops AT native review.
        // Case 3 requires two distinct approvals and after-state proofs on the ordinary menu.
        for(mode in listOf("changed","stop","complete")){
            stepCode = "${mode}_START"
            val session="catalog-route-$mode"
            val gate=DeviceActionPolicy(SystemClock::elapsedRealtime)
            check(gate.startFromNativeUser(session,pkg))
            var prompts=0
            var reviews=0
            var dispatches=0
            val proofs=mutableListOf<String>()
            lateinit var page:AgentScreenPolicy.Page
            lateinit var current:DeviceObservation
            lateinit var brain:AgentBrain
            fun read():Pair<String,DeviceObservation>? {
                if(!gate.isActive(session))return null
                page=AgentScreen.scan(source,pkg) ?: return null
                current=DeviceScreenProjection.snapshot(page) ?: return null
                return session to current
            }
            val adapter=DeviceBrain(session,pkg,"Videos",::read) review@{req->
                stepCode = "${mode}_REVIEW_$reviews"
                reviews++
                val before=current
                val beforePage=page
                val node=before.elements.single{it.id==req.targetElementId}
                check(node.label==if(reviews==1)"Menu" else "Videos")
                check(req.targetPackage==pkg && req.type==DeviceActionType.TAP)
                val targetIndex=beforePage.targets.indexOfFirst {t->
                    t.label==node.label && DeviceScreenProjection.elementIdForIndex(before,t.index)==node.id
                }
                check(targetIndex>=0)
                stepCode = "${mode}_STAGE_$reviews"
                val ticket=checkNotNull(gate.stage(req,before).ticket){"Fixture failed to stage reviewed route"}
                val refreshed=checkNotNull(DeviceScreenProjection.snapshot(checkNotNull(AgentScreen.scan(source,pkg))))
                if(mode=="stop"){
                    gate.stop();brain.cancel()
                    check(!gate.approveFromNativeUser(ticket,req,refreshed) && gate.consume(ticket,req,refreshed)==null)
                    return@review DeviceActionResult(session,req.actionId,DeviceStatus.CANCELLED)
                }
                check(gate.approveFromNativeUser(ticket,req,refreshed))
                val lease=checkNotNull(gate.consume(ticket,req,refreshed))
                val start=SystemClock.elapsedRealtime()
                try {
                    stepCode = "${mode}_SEND_$reviews"
                    val sent=DeviceActionExecutor.checked(req,before,SystemClock::elapsedRealtime,{gate.isCurrent(lease)}) { _,accept->
                        accept(DeviceActionExecutor.NativeOperation(send={
                            AgentScreen.perform(source,beforePage,targetIndex,AgentStep("tap",node.label,"")){
                                if(!gate.isCurrent(lease)) false else {dispatches++;true}
                            }
                        }))
                    }
                    check(sent.executed && !sent.verified && sent.status==DeviceStatus.EXECUTED_UNVERIFIED)
                    stepCode = "${mode}_VERIFY_$reviews"
                    val verifier=DeviceActionVerifier.Poll(req,before,true,start,{!gate.isCurrent(lease)})
                    var result:DeviceActionResult?=null
                    repeat(8){
                        if(result==null){
                            SystemClock.sleep(300)
                            val after=AgentScreen.scan(source,pkg)?.let{DeviceScreenProjection.snapshot(it)}
                            result=verifier.sample(after,SystemClock.elapsedRealtime())
                        }
                    }
                    val proof=checkNotNull(result){"Device Engine did not finish verification"}
                    check(proof.verified && proof.status==DeviceStatus.VERIFIED &&
                        "confirmed_on_second_sample" in proof.evidence){"No two-sample proof for ${node.label}: ${proof.status}"}
                    check(gate.consume(ticket,req,refreshed)==null){"Native approval was reusable"}
                    proofs+=node.label
                    proof
                } finally {gate.finish(lease)}
            }
            val model=object:AgentBrain.Model{
                override fun choose(prompt:String):String {
                    prompts++
                    stepCode = "${mode}_PROMPT_$prompts"
                    val options=org.json.JSONObject(prompt.substringAfter("Data:\n")).getJSONArray("choices")
                    check(options.length()==1 && pkg !in prompt && "Switch layout" !in prompt)
                    val choice=options.getJSONObject(0)
                    check(choice.getString("label")==if(prompts==1)"Menu" else "Videos")
                    if(mode=="changed" && prompts==1){
                        clickFixtureControl(source,"Switch layout")
                        check(duplicates().targets.none {it.label=="Menu"})
                    }
                    return """{"choice":${choice.getInt("choice")}}"""
                }
                override fun cancel(){}
            }
            try {
                brain=AgentBrain(adapter,model)
                val outcome=brain.turn(adapter.goal)
                stepCode += "_$outcome"
                when(mode){
                    "changed" -> {
                        check(outcome!=AgentBrain.Result.COMPLETE && reviews==0 && dispatches==0 && proofs.isEmpty())
                        check(duplicates().targets.none{it.label=="Menu"} && !contains(source(),"Wrong fixture destination"))
                        clickFixtureControl(source,"Switch layout")
                        uniqueMenu()
                    }
                    "stop" -> {
                        check(outcome==AgentBrain.Result.CANCELLED && prompts==1 && reviews==1 && dispatches==0)
                        uniqueMenu()
                    }
                    else -> {
                        check(outcome==AgentBrain.Result.COMPLETE && prompts==1 && reviews==2 && dispatches==2 &&
                            proofs==listOf("Menu","Videos")){"Reviewed two-step route failed: $outcome"}
                        stepCode = "FINAL_PAGE"
                        val finalPage=awaitPage(source,pkg){it.nodes.singleOrNull{n->"Videos" in n.labels}?.selected==true}
                        check(finalPage.targets.none{it.label=="Menu"})
                        // Continue into the original catalog battery via a real offline test control.
                        clickFixtureControl(source,"Open sample catalog")
                    }
                }
            } finally {gate.stop()}
        }
    }

    // Rotate only the independent synthetic catalog; restore before the remaining checks.
    private fun checkRotation(ui:UiAutomation, source:()->AccessibilityNodeInfo?,pkg:String,
                              before:AgentScreenPolicy.Page){
        val oldIndex=before.targets.indexOfFirst{it.label=="Browse books"}
        check(oldIndex>=0)
        val wasPortrait=before.orientation==AgentScreenPolicy.Orientation.PORTRAIT
        try {
            check(ui.setRotation(if(wasPortrait)UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0))
            awaitPage(source,pkg){it.orientation!=before.orientation && it.targets.any{t->t.label=="Browse books"}}
            var used=false
            check(!AgentScreen.perform(source,before,oldIndex,AgentStep("tap","Browse books","")){used=true;true} && !used){
                "Rotated target consumed an obsolete approval"
            }
        } finally {
            check(ui.setRotation(if(wasPortrait)UiAutomation.ROTATION_FREEZE_0 else UiAutomation.ROTATION_FREEZE_90))
            try { awaitPage(source,pkg){it.orientation==before.orientation} }
            finally { check(ui.setRotation(UiAutomation.ROTATION_UNFREEZE)) }
        }
    }

    private fun awaitPage(source:()->AccessibilityNodeInfo?,pkg:String,
        predicate:(AgentScreenPolicy.Page)->Boolean):AgentScreenPolicy.Page {
        val deadline=SystemClock.elapsedRealtime()+10000
        while(SystemClock.elapsedRealtime()<deadline){
            val page=AgentScreen.scan(source,pkg)
            if(page!=null && predicate(page))return page
            SystemClock.sleep(160)
        }
        error("Could not verify expected catalog fixture state")
    }

    private fun contains(node:AccessibilityNodeInfo?,label:String)=find(node,label,0)!=null

    private fun find(node:AccessibilityNodeInfo?,label:String,depth:Int,id:String?=null):AccessibilityNodeInfo? {
        if(node==null || depth>16)return null
        if(node.isVisibleToUser && (label.equals(node.text?.toString(),true) ||
            label.equals(node.contentDescription?.toString(),true) || (id!=null && node.viewIdResourceName==id)))return node
        for(i in 0 until node.childCount)find(node.getChild(i),label,depth+1,id)?.let{return it}
        return null
    }

    // Simulate the user's explicit clicks only inside this ephemeral fixture.
    private fun clickFixtureControl(source:()->AccessibilityNodeInfo?,label:String,id:String?=null){
        val deadline=SystemClock.elapsedRealtime()+7000
        while(SystemClock.elapsedRealtime()<deadline){
            val root=source()
            var node=find(root,label,0,id)
            // Android themes can expose transformed button labels or a label child.
            repeat(3){
                val candidate=node ?: return@repeat
                if(root==null || candidate.windowId!=root.windowId || candidate.packageName!=root.packageName)
                    return@repeat
                if(candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable &&
                    candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK))return
                node=candidate.parent
            }
            SystemClock.sleep(120)
        }
        // label is a hardcoded synthetic fixture identifier, never screen data.
        error("Could not activate known fixture control: "+label)
    }


    // Render real Android views in memory. This never requests a microphone
    // or overlay grant and never reads any pixels from other applications.
    private fun checkBuddy(context: Context):Intent {
        val display=context.getSystemService(android.hardware.display.DisplayManager::class.java)!!
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)!!
        val overlay=context.createWindowContext(display,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null)
        val ink=GuideInk(overlay)
        val area=android.graphics.Rect(0,0,1600,1600)
        val target=android.graphics.Rect(600,600,1000,850)
        for(shape in InkShape.entries){
            check(ink.drawMark(shape,target,area))
            ink.clear()
            check(!ink.drawMark(shape,area,target))
        }
        val face=WakeFace(overlay)
        face.layout(0,0,104,104)
        val image=android.graphics.Bitmap.createBitmap(104,104,android.graphics.Bitmap.Config.ARGB_8888)
        val canvas=android.graphics.Canvas(image)
        val pixels=IntArray(104*104)
        val frames=listOf(WakeFace.Phase.IDLE,WakeFace.Phase.LISTENING,
            WakeFace.Phase.THINKING,WakeFace.Phase.COUNTDOWN,WakeFace.Phase.PAUSED).map {
            image.eraseColor(0)
            face.phase(it)
            face.amplitude(8f)
            face.draw(canvas)
            image.getPixels(pixels,0,104,0,0,104,104)
            check(pixels.count { pixel -> pixel!=0 } > 1000)
            pixels.contentHashCode()
        }
        check(frames.distinct().size==frames.size)
        image.recycle()
        val dock=WakeDock(overlay.getSystemService(android.view.WindowManager::class.java)!!,
            android.view.WindowManager.LayoutParams(),android.widget.LinearLayout(overlay),
            face,android.widget.TextView(overlay),android.widget.TextView(overlay))
        var taps=0
        var rev=4L
        var turn:WakeSpeechTurn?=null
        face.setOnClickListener { taps++; turn=WakeSpeechTurn(++rev) }
        val now=SystemClock.uptimeMillis()
        fun touch(action:Int,x:Float){
            val e=android.view.MotionEvent.obtain(now,now,action,x,24f,0)
            try { face.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        touch(android.view.MotionEvent.ACTION_DOWN,20f)
        touch(android.view.MotionEvent.ACTION_MOVE,500f)
        touch(android.view.MotionEvent.ACTION_UP,20f)
        touch(android.view.MotionEvent.ACTION_DOWN,20f)
        touch(android.view.MotionEvent.ACTION_CANCEL,20f)
        check(taps==0)
        touch(android.view.MotionEvent.ACTION_DOWN,20f)
        touch(android.view.MotionEvent.ACTION_UP,20f)
        check(taps==1)
        val cancelled=checkNotNull(turn)
        check(cancelled.waiting(rev) && !cancelled.result(rev))
        rev++ // Stop cancels this generation. No late ready/final may launch.
        check(!cancelled.ready(rev) && !cancelled.result(rev))
        face.performClick()
        val failed=checkNotNull(turn)
        check(failed.fail(rev) && !failed.ready(rev) && !failed.result(rev))
        face.performClick()
        val heard=checkNotNull(turn)
        check(heard.ready(rev) && heard.end(rev) && heard.result(rev))
        check(!heard.result(rev))
        val scene=checkNotNull(BuddyScene.parse("Hey Arrow, make a 3D aeroplane"))
        check(scene=="make|airplane")
        BuddyScene.offer(scene,SystemClock.elapsedRealtime())
        check(BuddyScene.take(SystemClock.elapsedRealtime())==scene)
        check(BuddyScene.take(SystemClock.elapsedRealtime())==null)
        check(BuddyScene.parse("Explain me in 3D")=="context")
        check(PhoneAgentService.buddyVideoTopic()==null)
        val syntheticTranscript="Settings kholo"
        val command=checkNotNull(WakeCommand.resolve(syntheticTranscript,null,false))
        check(command.target==WakeCommand.Target.SETTINGS && command.query.isEmpty())
        val intent=checkNotNull(VoiceLaunchController.buddyIntent(context,command))
        check(intent.action==android.provider.Settings.ACTION_SETTINGS && intent.component!=null)
        dock.close()
        return intent
    }
}
