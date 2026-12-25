package dev.arrow.apk

import android.app.Activity
import android.os.Build
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/** Only the reviewed local organizer can enqueue an inexact notification. */
class OrganizerReminderModule : Module() {
  private fun context() = checkNotNull(appContext.reactContext) { "Arrow is not available." }
  private fun foreground(): Activity {
    val activity = checkNotNull(appContext.currentActivity) { "Open Arrow to schedule a reminder." }
    check(activity.hasWindowFocus() && !activity.isFinishing && !activity.isDestroyed) { "Review the reminder in Arrow first." }
    return activity
  }
  override fun definition() = ModuleDefinition {
    Name("ArrowOrganizerReminder")
    AsyncFunction("stopEpoch") { ArrowIslandSessions.stopEpoch().toDouble() }.runOnQueue(Queues.MAIN)
    AsyncFunction("notificationsEnabled") { Build.VERSION.SDK_INT >= 26 && OrganizerAlarmReceiver.notificationsEnabled(context()) }.runOnQueue(Queues.MAIN)
    AsyncFunction("status") { id: String -> OrganizerAlarmReceiver.status(context(), id) }.runOnQueue(Queues.MAIN)
    AsyncFunction("schedule") { id: String, time: Double, zone: String, repeat: String, expectedToken: String, expectedEpoch: Double ->
      check(expectedEpoch==ArrowIslandSessions.stopEpoch().toDouble()) { "Arrow review was stopped." }
      check(time.isFinite() && time == time.toLong().toDouble()) { "Invalid reminder time." }
      OrganizerAlarmReceiver.schedule(foreground(),id,time.toLong(),zone,repeat,expectedToken)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("scheduleTimer") { seconds:Int, expectedToken:String, expectedEpoch:Double ->
      check(expectedEpoch==ArrowIslandSessions.stopEpoch().toDouble()) { "Arrow review was stopped." }
      OrganizerAlarmReceiver.scheduleTimer(foreground(),seconds,expectedToken)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("cancel") { id: String, expectedToken: String?, expectedEpoch: Double? ->
      if(expectedEpoch!=null)check(expectedEpoch==ArrowIslandSessions.stopEpoch().toDouble()) { "Arrow review was stopped." }
      OrganizerAlarmReceiver.cancel(context(),id,expectedToken)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("cancelAll") { OrganizerAlarmReceiver.cancelAll(context()) }.runOnQueue(Queues.MAIN)
  }
}
