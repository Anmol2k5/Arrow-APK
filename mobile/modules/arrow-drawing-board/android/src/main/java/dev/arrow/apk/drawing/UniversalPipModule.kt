package dev.arrow.apk.drawing

import dev.arrow.apk.BuddyScenePip
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/** This bridge is preparation, never authority to launch a window from the background. */
class UniversalPipModule : Module() {
  // Old Expo contexts must not revoke a new context’s independently staged ticket.
  @Volatile private var mine:BuddyScenePip.Presenter?=null
  override fun definition() = ModuleDefinition {
    Name("ArrowUniversalPip")
    AsyncFunction("available") { BuddyScenePip.available(appContext.currentActivity) }.runOnQueue(Queues.MAIN)
    AsyncFunction("interactiveAvailable") { BuddyScenePip.availableInteractive(appContext.currentActivity) }.runOnQueue(Queues.MAIN)
    AsyncFunction("openInteractive") { json:String ->
      val activity=appContext.currentActivity ?: return@AsyncFunction false
      if(json.length !in 2..512000)return@AsyncFunction false
      val request=UniversalFloatingCard(json)
      BuddyScenePip.stage(activity,request).also { staged -> if(staged)mine=request }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("open") { json:String ->
      val activity=appContext.currentActivity ?: return@AsyncFunction false
      if(json.length !in 2..512000)return@AsyncFunction false
      val request=UniversalPipActivity.Request(json)
      BuddyScenePip.stage(activity,request).also { staged -> if(staged)mine=request }
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stop") { BuddyScenePip.cancel(mine);mine=null;true }.runOnQueue(Queues.MAIN)
    OnDestroy {
      val last=mine;mine=null
      android.os.Handler(android.os.Looper.getMainLooper()).post { BuddyScenePip.cancel(last) }
    }
  }
}
