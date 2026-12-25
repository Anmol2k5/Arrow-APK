package dev.arrow.apk

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import java.util.UUID

/** Separate local foreground handoff, NOT an accessibility grant. The model may only propose.
 * Never grants a screen/gesture session, even for Android role holders such as the default dialer.
 * No contacts/installed-app list/preview text are exposed to React or stored in logs.
 */
internal object DeviceIntentReview {
    // Distinct never-reused request codes stop late results from crossing native review sessions.
    private var nextPhoneRequestCode = 0x5100
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private class Pending(val activity:Activity,val id:String,val pkg:String,val until:Long,val epoch:Long,
                          val done:(DeviceActionResult)->Unit) {
        lateinit var tools:DeviceAppTools
        lateinit var request:DeviceActionRequest
        var prompt:AlertDialog?=null
        var callback:Application.ActivityLifecycleCallbacks?=null
        var picking=false
        var returning=false
        var pickerCode=0
        var timeout:Runnable?=null
    }
    @Volatile private var pending:Pending?=null
    private class Chooser(val activity:Activity,val returnGate:NativePickerReturn<DeviceInstalledApp>,
                          val done:(DeviceInstalledApp?)->Unit) {
        var dialog:AlertDialog?=null
        var callback:Application.ActivityLifecycleCallbacks?=null
        var expire:Runnable?=null
        var deliver:Runnable?=null
    }
    @Volatile private var chooser:Chooser?=null
    private fun locked(activity:Activity)=activity.getSystemService(KeyguardManager::class.java)?.isDeviceLocked!=false
    private fun current(p:Pending)=pending === p && p.epoch==ArrowIslandSessions.stopEpoch() && SystemClock.elapsedRealtime()<p.until &&
        !p.activity.isDestroyed && !p.activity.isFinishing && !locked(p.activity)
    private fun end(p:Pending,s:DeviceStatus,reason:String,result:DeviceActionResult?=null) {
        if(pending !== p) return
        pending=null
        p.timeout?.let { main.removeCallbacks(it) }
        p.callback?.let { p.activity.application.unregisterActivityLifecycleCallbacks(it) }
        p.prompt?.dismiss();p.tools.cancel()
        p.done(result ?: DeviceActionResult(p.id,p.request.actionId,s,reason=reason))
    }
    fun cancel() {
        val oldChooser=chooser
        val oldPending=pending
        val endOwned=Runnable {
            oldChooser?.let{endChooser(it,null)}
            oldPending?.let{end(it,DeviceStatus.CANCELLED,"Review cancelled")}
        }
        // If ever called off-main, queue cancellation of the captured owners,
        // never whichever unrelated review happens to be newer at delivery.
        if(Looper.myLooper()!=Looper.getMainLooper())main.post(endOwned) else endOwned.run()
    }
    fun pickingFor(activity:Activity)=pending?.let{it.activity===activity && it.picking && current(it)}==true
    fun cancelFor(activity:Activity){
        val oldChooser=chooser?.takeIf{it.activity===activity}
        val oldPending=pending?.takeIf{it.activity===activity}
        oldChooser?.let{endChooser(it,null)}
        oldPending?.let{end(it,DeviceStatus.CANCELLED,"Private review closed")}
    }
    private fun lifecycle(p:Pending) = object:Application.ActivityLifecycleCallbacks{
        override fun onActivityCreated(a:Activity,b:Bundle?){}
        override fun onActivityStarted(a:Activity){}
        override fun onActivityResumed(a:Activity){}
        override fun onActivityPaused(a:Activity){if(a===p.activity && !p.picking)end(p,DeviceStatus.CANCELLED,"Arrow left foreground")}
        override fun onActivityStopped(a:Activity){if(a===p.activity && !p.picking)end(p,DeviceStatus.CANCELLED,"Arrow left foreground")}
        override fun onActivitySaveInstanceState(a:Activity,b:Bundle){}
        override fun onActivityDestroyed(a:Activity){if(a===p.activity)end(p,DeviceStatus.CANCELLED,"Review activity closed")}
    }
    private val kinds=setOf(DeviceActionType.OPEN_APP,DeviceActionType.PREPARE_DIAL,DeviceActionType.PREPARE_SMS,
        DeviceActionType.PREPARE_SHARE,DeviceActionType.PREPARE_WHATSAPP_DRAFT,DeviceActionType.OPEN_MAPS,DeviceActionType.OPEN_CAMERA,DeviceActionType.OPEN_SETTINGS)
    /** Product communication handoff. There is no arbitrary package, phone number, contact
     * identifier, SEND_SMS or CALL_PHONE on this interface. Android chooses the role holder;
     * the person selects one contact and reviews the exact number and draft natively. */
    fun reviewContact(activity:Activity,mode:String,text:String,spokenHint:String?=null,done:(String)->Unit){
        if(Looper.myLooper()!=Looper.getMainLooper() || !activity.hasWindowFocus()){
            done(DeviceStatus.BLOCKED.name);return
        }
        val type=when{
            mode=="dial" && text.isEmpty() -> DeviceActionType.PREPARE_DIAL
            mode=="whatsapp" && DeviceAppMatch.draft(text) -> DeviceActionType.PREPARE_WHATSAPP_DRAFT
            mode=="sms" && DeviceAppMatch.draft(text) -> DeviceActionType.PREPARE_SMS
            else->{done(DeviceStatus.BLOCKED.name);return}
        }
        val target=runCatching { if(type==DeviceActionType.PREPARE_WHATSAPP_DRAFT) "com.whatsapp"
            else if(type==DeviceActionType.PREPARE_SMS)
            android.provider.Telephony.Sms.getDefaultSmsPackage(activity)
            else activity.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage
        }.getOrNull()
        if(target.isNullOrBlank()){done(DeviceStatus.UNSUPPORTED.name);return}
        val args=if(type!=DeviceActionType.PREPARE_DIAL) mapOf("pickContact" to "true","text" to text)
            else mapOf("pickContact" to "true")
        reviewInternal(activity,type.name,target,args,spokenHint){ done(it.status.name) }
    }

    fun review(activity:Activity,type:String,targetPackage:String,args:Map<String,String>,done:(DeviceActionResult)->Unit)=
        reviewInternal(activity,type,targetPackage,args,null,done)
    private fun reviewInternal(activity:Activity,type:String,targetPackage:String,args:Map<String,String>,spokenHint:String?,done:(DeviceActionResult)->Unit) {
        val fixed=args.toMap()
        // Every production bridge and Activity calls this on Main. An off-main
        // request must not appear later after Stop as an unsolicited native review.
        if(Looper.myLooper()!=Looper.getMainLooper()){
            done(DeviceActionResult(UUID.randomUUID().toString(),UUID.randomUUID().toString(),DeviceStatus.BLOCKED,
                reason="Foreground native review unavailable"));return
        }
        val kind=DeviceActionType.values().firstOrNull{it.name==type && it in kinds}
        val id=UUID.randomUUID().toString()
        val action=UUID.randomUUID().toString()
        if(kind==null || !Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+").matches(targetPackage) ||
            targetPackage.length>255 || pending!=null || chooser!=null || activity.isDestroyed || activity.isFinishing ||
            !activity.hasWindowFocus() || locked(activity) || fixed.size>4 || fixed.any{it.key.length>32 || it.value.length>500} ||
            fixed.containsKey("contactId")){
            done(DeviceActionResult(id,action,DeviceStatus.BLOCKED,reason="Unsupported request or foreground native review unavailable"));return
        }
        val viaPicker=fixed.containsKey("pickContact")
        if(viaPicker && (fixed["pickContact"]!="true" || "number" in fixed ||
                kind !in setOf(DeviceActionType.PREPARE_DIAL,DeviceActionType.PREPARE_SMS,DeviceActionType.PREPARE_WHATSAPP_DRAFT))){
            done(DeviceActionResult(id,action,DeviceStatus.BLOCKED,reason="Invalid contact selection"));return
        }
        if(kind==DeviceActionType.PREPARE_WHATSAPP_DRAFT && (!viaPicker || targetPackage!="com.whatsapp" || !DeviceAppMatch.draft(fixed["text"].orEmpty()))){
            done(DeviceActionResult(id,action,DeviceStatus.BLOCKED,reason="User-selected contact and valid draft required"));return
        }
        val p=Pending(activity,id,targetPackage,SystemClock.elapsedRealtime()+120_000,ArrowIslandSessions.stopEpoch(),done)
        p.request=DeviceActionRequest(sessionId=id,actionId=action,observationId=null,targetPackage=targetPackage,
            type=kind,arguments=fixed-"pickContact")
        p.tools=DeviceAppTools(activity,{if(current(p))setOf(targetPackage) else emptySet()},{it==id && current(p)})
        if(viaPicker)p.tools.setSpokenRecipientHint(spokenHint)
        pending=p
        p.callback=lifecycle(p).also{activity.application.registerActivityLifecycleCallbacks(it)}
        p.timeout=Runnable { end(p,DeviceStatus.TIMEOUT,"Native review expired") }.also{ main.postDelayed(it,120_000) }
        if(kind==DeviceActionType.PREPARE_WHATSAPP_DRAFT && !p.tools.hasVerifiedWhatsAppEditor()){
            end(p,DeviceStatus.UNSUPPORTED,"Verified WhatsApp editor unavailable");return
        }
        if(viaPicker) beginPicker(p) else present(p)
    }
    private fun present(p:Pending){
        if(!current(p)){end(p,DeviceStatus.CANCELLED,"Review expired");return}
        p.tools.reviewAndLaunch(p.request){r->end(p,r.status,r.reason,r)}
    }
    private fun beginPicker(p:Pending){
        val a=p.activity
        try{
            val intent=p.tools.contactPickerIntent()
            // Only a visible installed system contact picker; never a caller-supplied URI or picker app.
            val trusted=a.packageManager.queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY).mapNotNull{
                val i=it.activityInfo
                if(i!=null && i.exported && i.enabled && i.applicationInfo.enabled &&
                    (i.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)
                    ComponentName(i.packageName,i.name) else null
            }.distinct()
            val comp=trusted.singleOrNull() ?: run{
                end(p,DeviceStatus.UNSUPPORTED,"No unique system phone contact picker");return
            }
            intent.component=comp
            val dialog=AlertDialog.Builder(a).setTitle("Choose one phone contact")
                .setMessage("Android will let you select a number. Arrow will show the exact number and destination before opening the draft or dialer. Nothing is sent.")
                .setNegativeButton("Cancel"){_,_->end(p,DeviceStatus.CANCELLED,"Contact selection cancelled")}
                .setPositiveButton("Choose contact"){d,_->
                    if(!current(p) || (d as AlertDialog).window?.decorView?.hasWindowFocus()!=true) {
                        end(p,DeviceStatus.CANCELLED,"Contact selection expired")
                    } else {
                        if(nextPhoneRequestCode > 0x55ff){end(p,DeviceStatus.BLOCKED,"Contact picker budget exhausted");return@setPositiveButton}
                        p.pickerCode=nextPhoneRequestCode++
                        p.picking=true
                        try{a.startActivityForResult(intent,p.pickerCode)}
                        catch (_:RuntimeException){p.picking=false;end(p,DeviceStatus.FAILED,"Contact picker unavailable")}
                    }
                }.create()
            p.prompt=dialog
            dialog.setOnCancelListener{end(p,DeviceStatus.CANCELLED,"Contact selection cancelled")}
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured=true
        }catch(_:RuntimeException){end(p,DeviceStatus.FAILED,"Contact picker unavailable")}
    }
    /** Host calls only from the actual Android Activity result callback, not from JS. */
    fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?):Boolean {
        if(Looper.myLooper()!=Looper.getMainLooper())return false
        val p=pending ?: return false
        if(requestCode!=p.pickerCode || p.activity!==activity || !current(p) || !p.picking || p.returning)return false
        p.returning=true
        val uri=data?.data
        if(resultCode!=Activity.RESULT_OK || uri==null){end(p,DeviceStatus.CANCELLED,"No contact selected");return true}
        val contact=p.tools.readPickedContact(p.id,uri)
        if(contact==null){end(p,DeviceStatus.BLOCKED,"Selected number was unavailable");return true}
        p.request=p.request.copy(arguments=p.request.arguments+("contactId" to contact.id))
        val returnedAt=SystemClock.elapsedRealtime()
        fun waitForForeground(){
            // The same deadline check as the application chooser: even if the
            // Handler runs late, observed focus cannot revive a cancelled owner.
            when(NativePickerReturn.focusReturn(returnedAt,SystemClock.elapsedRealtime(),2_000L,current(p),activity.hasWindowFocus())){
                NativePickerReturn.Focus.CANCEL->end(p,DeviceStatus.CANCELLED,"Contact review changed or expired")
                NativePickerReturn.Focus.READY->{p.picking=false;p.returning=false;present(p)}
                NativePickerReturn.Focus.WAIT->if(!main.postDelayed({waitForForeground()},50))
                    end(p,DeviceStatus.CANCELLED,"Contact review unavailable") else Unit
            }
        }
        if(!main.post { waitForForeground() })end(p,DeviceStatus.CANCELLED,"Contact review unavailable")
        return true
    }
    private fun endChooser(owner:Chooser,selected:DeviceInstalledApp?){
        if(chooser!==owner)return
        // Fence the exact owner before unregister, dismiss, or callback reentry.
        chooser=null
        owner.returnGate.cancel()
        owner.expire?.let(main::removeCallbacks)
        owner.deliver?.let(main::removeCallbacks)
        owner.callback?.let{runCatching{owner.activity.application.unregisterActivityLifecycleCallbacks(it)}}
        owner.dialog?.let{runCatching{it.setOnDismissListener(null);it.dismiss()}}
        owner.done(selected)
    }

    /** Native-only selector. No inventory crosses this boundary; success returns only a user-picked component. */
    fun pickApp(activity:Activity,query:String,onPicked:(DeviceInstalledApp?)->Unit){
        if(Looper.myLooper()!=Looper.getMainLooper() || pending!=null || chooser!=null || activity.isDestroyed ||
            activity.isFinishing || !activity.hasWindowFocus() || locked(activity)){onPicked(null);return}
        val epoch=ArrowIslandSessions.stopEpoch()
        val launch=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val rows=runCatching {
            val visible=activity.packageManager.queryIntentActivities(launch,0).mapNotNull{it.activityInfo?.packageName}
                .filter{AgentScreenPolicy.allowedPackage(it)}.toSet()
            DeviceAppTools(activity,{visible},{false}).discover(query)
        }.getOrDefault(emptyList())
        if(rows.isEmpty()||chooser!=null||pending!=null||epoch!=ArrowIslandSessions.stopEpoch()||
            !activity.hasWindowFocus()||activity.isDestroyed||activity.isFinishing||locked(activity)){onPicked(null);return}
        val owner=Chooser(activity,NativePickerReturn(SystemClock.elapsedRealtime(),epoch),onPicked)
        chooser=owner
        try{
            val dialog=AlertDialog.Builder(activity).setTitle("Choose the exact application")
                .setItems(rows.map{"${it.label}\n${it.component}"}.toTypedArray()){_,i->
                    val row=rows.getOrNull(i)
                    if(chooser===owner&&row!=null)owner.returnGate.select(row,SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch())
                }
                .setNegativeButton("Cancel"){_,_->endChooser(owner,null)}.create()
            owner.dialog=dialog
            val lifecycle=object:Application.ActivityLifecycleCallbacks{
                override fun onActivityCreated(a:Activity,b:Bundle?){}
                override fun onActivityStarted(a:Activity){}
                override fun onActivityResumed(a:Activity){}
                override fun onActivityPaused(a:Activity){if(a===activity)endChooser(owner,null)}
                override fun onActivityStopped(a:Activity){if(a===activity)endChooser(owner,null)}
                override fun onActivitySaveInstanceState(a:Activity,b:Bundle){}
                override fun onActivityDestroyed(a:Activity){if(a===activity)endChooser(owner,null)}
            }
            val expire=Runnable { endChooser(owner,null) }
            owner.expire=expire
            dialog.setOnDismissListener{
                if(chooser!==owner)return@setOnDismissListener
                main.removeCallbacks(expire)
                if(!owner.returnGate.dismiss(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch())){
                    endChooser(owner,null);return@setOnDismissListener
                }
                // Keep chooser ownership and lifecycle watcher until delivery.
                // No newer native review can start while this handoff is waiting.
                val deliver=object:Runnable {
                    override fun run(){
                        if(chooser!==owner)return
                        when(val result=owner.returnGate.poll(SystemClock.elapsedRealtime(),ArrowIslandSessions.stopEpoch(),
                            !activity.isFinishing&&!activity.isDestroyed&&!locked(activity),activity.hasWindowFocus())){
                            NativePickerReturn.Poll.Waiting->if(!main.postDelayed(this,40))endChooser(owner,null) else Unit
                            is NativePickerReturn.Poll.Done->endChooser(owner,result.value)
                        }
                    }
                }
                owner.deliver=deliver
                if(!main.post(deliver))endChooser(owner,null)
            }
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            activity.application.registerActivityLifecycleCallbacks(lifecycle)
            owner.callback=lifecycle
            dialog.show();dialog.listView.filterTouchesWhenObscured=true
            if(!main.postDelayed(expire,30_000))endChooser(owner,null)
        }catch(_:RuntimeException){endChooser(owner,null)}
    }
}
