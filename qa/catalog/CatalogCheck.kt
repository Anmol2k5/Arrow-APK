package dev.arrow.apk

import android.app.UiAutomation
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Injected only into the disposable emulator build. No service permission is changed. */
object CatalogCheck {
    @JvmStatic fun run(context:Context, ui:UiAutomation) {
        val pkg="dev.arrow.catalog"
        val info=ui.serviceInfo
        val previous=info.flags
        info.flags=previous or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo=info
        try {
            context.startActivity(Intent().setClassName(pkg,"$pkg.LibraryActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            val source:()->AccessibilityNodeInfo?={
                ui.rootInActiveWindow?.takeIf { it.packageName?.toString()==pkg }
            }
            val plan=AgentPlan(listOf(AgentStep("tap","Browse books",""),
                AgentStep("type","Search","Moon"),AgentStep("forward","","")))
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
                val before=checkNotNull(ready){"Could not verify discovery "+step.verb}
                val ticket=plan.review(SystemClock.elapsedRealtime())
                check(AgentScreen.perform(source,before,index,step){plan.consume(ticket,SystemClock.elapsedRealtime())}){
                    "Could not verify dispatch "+step.verb
                }
                var verified=false
                for(i in 1..10){
                    SystemClock.sleep(400)
                    val after=AgentScreen.scan(source,pkg) ?: continue
                    if(AgentScreenPolicy.verified(before,after,index,step.verb,step.text)){
                        verified=true
                        break
                    }
                }
                check(verified){"Could not verify result "+step.verb}
                plan.observe(true)
            }
        } finally {
            info.flags=previous
            ui.serviceInfo=info
        }
    }
}
