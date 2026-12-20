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
import org.json.JSONArray
import dev.arrow.apk.AgentScreenPolicy as Policy

/** One visible local session. Screen contents never cross the JS boundary. */
class PhoneAgentService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WindowManager::class.java)!! }
    private var panel:LinearLayout?=null
    private var plan:AgentPlan?=null
    private var pkg=""
    private var deadline=0L
    private var arrived=false
    private var generation=0
    private var count=0
    private var detours=0
    private fun now()=SystemClock.elapsedRealtime()
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun allowed()=ArrowShortcutOverlayService.allowed(this) && !ArrowShortcutOverlayService.running() &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==false &&
        getSystemService(PowerManager::class.java)?.isInteractive==true

    override fun onServiceConnected(){ live=this }
    override fun onAccessibilityEvent(event:AccessibilityEvent?) { /* No event contents collected. */ }
    override fun onInterrupt(){ end("Interrupted") }
    override fun onUnbind(intent:Intent?):Boolean {
        detach()
        return super.onUnbind(intent)
    }
    override fun onDestroy(){ detach();super.onDestroy() }
    private fun detach(){
        end("Service disconnected")
        if(live===this)live=null
    }
    private fun filter(name:String){
        val info=checkNotNull(serviceInfo)
        info.packageNames=arrayOf(name)
        serviceInfo=info
    }
    private fun end(reason:String){
        if(plan==null)return
        report="$reason · $count verified actions."
        plan=null
        generation++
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
            if(AgentScreen.focused(this,pkg)==null){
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
        val header=LinearLayout(this)
        header.addView(TextView(this).apply {text="Arrow • Agent";setTextColor(Color.WHITE)},LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Move"){
            params.gravity=(if(params.gravity and Gravity.TOP == Gravity.TOP)Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            wm.updateViewLayout(root,params)
        })
        header.addView(button("Stop"){end("Stopped")})
        root.addView(header)
        body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(ScrollView(this).apply{addView(body)},-1,minOf(dp(174),resources.displayMetrics.heightPixels/3))
        wm.addView(root,params)
        panel=root
    }
    private fun button(label:String,click:()->Unit)=Button(this).apply {
        text=label;isAllCaps=false;minHeight=dp(48);filterTouchesWhenObscured=true
        setTextColor(if(label=="Stop")0xffffafa8.toInt() else 0xff94e5ff.toInt())
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { guard(click) }
    }
    private fun page(note:String):Int {
        val run=checkNotNull(plan)
        val title=when {
            run.done -> "Complete"
            run.current==null -> "Discover"
            else -> "Step "+(run.index+1)+"/"+run.steps.size
        }
        body.removeAllViews()
        (body.parent as ScrollView).scrollTo(0,0)
        body.addView(TextView(this).apply {
            text="$title · $pkg\n$note";textSize=14f;setTextColor(Color.WHITE)
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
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
    private fun discover(note:String=""){
        val run=plan ?: return
        run.cancelReview()
        if(run.done){page("All $count actions verified. Tap Stop to close.");return}
        val p=AgentScreen.scan(this,pkg)
        if(p==null){
            page("Screen unavailable or protected. Navigate manually or stop.")
        } else {
            val step=run.current
            if(step==null){
                page(note+"Choose a control for review. Search entry needs a plan.")
                p.targets.forEachIndexed { index,t ->
                    for(verb in t.verbs)if(verb!="type"){
                        val command=AgentStep(verb,if(verb=="tap")t.label else "","")
                        option(describe(command)){review(p,index,command)}
                    }
                }
            } else {
                val suggestion=AgentPlanner.propose(step,p,detours)
                if(suggestion!=null){
                    val reason=if(suggestion.advances)"" else "To reach "+describe(step)+", first try this on the current screen. "
                    page(note+reason+describe(suggestion.step))
                    option(if(suggestion.advances)"Review step" else "Review suggested navigation"){
                        review(p,suggestion.index,suggestion.step,suggestion.advances)
                    }
                }else{
                    val choices=p.targets.take(6).joinToString { it.label }
                    page(note+"No unique match for "+describe(step)+". Navigate manually, then rescan. Available: "+choices)
                }
                if(step.verb=="tap" && suggestion?.advances!=true && Build.VERSION.SDK_INT>=34){
                    option("Find text visually"){confirmVision(p,step)}
                }
            }
        }
        option("Rescan"){discover()}
    }

    private fun confirmVision(before:Policy.Page,step:AgentStep){
        val id=page("Read one image of this app window to locate “"+step.label+"”? Check for private content first. Local text recognition only. No save, upload or tap.")
        option("Read this window once"){
            if(Build.VERSION.SDK_INT<34 || !samePage(before)){discover("Screen changed. ");return@option}
            val request=page("Looking for text on this phone…")
            fun finish(note:String){
                if(generation!=request)return
                guard {
                    page(if(samePage(before))note else "Screen changed. Result discarded.")
                    option("Rescan"){discover()}
                }
            }
            option("Cancel visual lookup"){discover()}
            main.postDelayed({finish("Visual lookup timed out.")},10000)
            try {
                takeScreenshotOfWindow(before.window,mainExecutor,object:TakeScreenshotCallback{
                    override fun onFailure(errorCode:Int){finish("Window capture unavailable or protected.")}
                    override fun onSuccess(result:ScreenshotResult){
                        val copy=try {
                            result.hardwareBuffer.use { buffer->
                                if(request!=generation || !allowed() || now()>=deadline ||
                                    buffer.width.toLong()*buffer.height>10000000 || !samePage(before))null
                                else android.graphics.Bitmap.wrapHardwareBuffer(buffer,result.colorSpace)?.let { hw->
                                    try {hw.copy(android.graphics.Bitmap.Config.ARGB_8888,false)}
                                    finally {hw.recycle()}
                                }
                            }
                        } catch(_:RuntimeException){null} catch(_:OutOfMemoryError){null}
                        if(copy==null){finish("Image unavailable or screen changed.");return}
                        dev.arrow.phone.AgentVisualHint.locate(copy,step.label){finish(it)}
                    }
                })
            }catch(_:RuntimeException){finish("Visual lookup unavailable.")}
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard {discover("Visual approval expired. ")}},12000)
    }

    private fun samePage(before:Policy.Page):Boolean {
        val fresh=AgentScreen.scan(this,pkg) ?: return false
        return before.window==fresh.window && before.frame==fresh.frame && before.nodes==fresh.nodes &&
            fresh.time-before.time in 0L..29999L
    }
    private fun review(before:Policy.Page,index:Int,step:AgentStep,advance:Boolean=true){
        val run=plan ?: return
        val at=now()
        val ticket=run.review(at)
        val id=page(describe(step)+"? Check the app behind this panel. Approval expires in 12 seconds.")
        option("Approve once"){
            if(!run.consume(ticket,now())){discover("Expired. ");return@option}
            page("Checking the result…")
            val accepted=AgentScreen.perform({AgentScreen.focused(this,pkg)},before,index,step){
                now()<deadline && now()-at<12000 && allowed() && plan===run && panel?.isShown==true
            }
            if(!accepted){
                run.observe(false)
                page("Screen changed or request rejected. Check the app before trying again.")
                option("Rescan"){discover()}
            }else verify(before,index,step,0,advance)
        }
        option("Cancel"){discover()}
        main.postDelayed({if(id==generation)guard {discover("Approval expired. ")}},12000)
    }
    private fun verify(before:Policy.Page,index:Int,step:AgentStep,attempt:Int,advance:Boolean){
        val run=plan ?: return
        main.postDelayed({guard {
            if(plan!==run)return@guard
            val after=AgentScreen.scan(this,pkg)
            if(after!=null && (if(!advance && step.verb=="tap") AgentPlanner.openedSearch(before,after,index,run.current)
                else Policy.verified(before,after,index,step.verb,step.text))){
                run.observe(true,advance)
                detours=if(advance)0 else detours+1
                count++
                discover("Screen change verified. ")
            }else if(attempt<3) verify(before,index,step,attempt+1,advance)
            else {
                run.observe(false)
                page("Result uncertain. The action may have happened. Check the app. Nothing will repeat automatically.")
                option("Rescan current step"){discover()}
            }
        }},500)
    }

    companion object {
        private var live:PhoneAgentService?=null
        private var report=""
        fun available(c:Context)=Build.VERSION.SDK_INT>=33 && ArrowShortcutOverlayService.available(c)
        fun status(c:Context)=mapOf<String,Any>("available" to available(c),"connected" to (live!=null),
            "running" to (live?.plan!=null),"message" to report)
        fun stop(){live?.end("Stopped")}
        fun begin(activity:Activity,intent:Intent,json:String):Boolean {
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
                service.plan=plan
                service.pkg=pkg
                service.count=0
                service.detours=0
                service.deadline=service.now()+180000
                service.arrived=false
                service.filter(pkg)
                report="Waiting for the selected app."
                activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                service.main.postDelayed(service::watch,350)
                true
            }catch(_:Exception){service.end("Launch failed");false}
        }
    }
}
