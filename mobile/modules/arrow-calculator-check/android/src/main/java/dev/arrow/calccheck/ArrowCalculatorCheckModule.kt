package dev.arrow.calccheck

import android.content.Intent
import android.os.SystemClock
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.util.UUID

class ArrowCalculatorCheckModule : Module() {
    private fun foreground() = checkNotNull(appContext.currentActivity).also {
        check(it.hasWindowFocus() && !it.isFinishing && !it.isDestroyed)
    }
    override fun definition() = ModuleDefinition {
        Name("ArrowCalculatorCheck")
        AsyncFunction("openReview") { ->
            val activity = foreground()
            CalculatorHandoffActivity.partner(activity)
            val ticket = UUID.randomUUID().toString()
            CalculatorHandoffActivity.RECEIPT.start(ticket, SystemClock.elapsedRealtime())
            try {
                activity.startActivity(Intent(activity, CalculatorHandoffActivity::class.java)
                    .putExtra("ticket", ticket))
            } catch (e: RuntimeException) {
                CalculatorHandoffActivity.RECEIPT.cancel(ticket)
                throw e
            }
            ticket
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("readResult") { ticket: String ->
            foreground()
            CalculatorHandoffActivity.RECEIPT.read(ticket, SystemClock.elapsedRealtime())
        }.runOnQueue(Queues.MAIN)
        AsyncFunction("stop") { ticket: String ->
            CalculatorHandoffActivity.RECEIPT.cancel(ticket)
        }.runOnQueue(Queues.MAIN)
    }
}
