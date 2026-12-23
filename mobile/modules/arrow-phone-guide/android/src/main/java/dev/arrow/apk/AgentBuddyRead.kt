package dev.arrow.apk

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import java.util.concurrent.Executors
import java.util.function.BooleanSupplier
import java.util.function.Consumer

/** A single approval binds one question to one focused window. No event subscription,
 * screenshots, gesture authority, saved nodes or network transport. */
internal class AgentBuddyRead(
    private val owner:PhoneAgentService,
    val pkg:String,
    private val window:Int,
    private val question:AgentBuddyScreen.Question,
    private val eligible:()->Boolean
):AutoCloseable {
    private val ui=Handler(Looper.getMainLooper())
    private val marker=PairingOutline(ui)
    private val worker=Executors.newSingleThreadExecutor()
    private val offered=SystemClock.elapsedRealtime()
    @Volatile private var closed=false
    private var until=0L
    private var previous:AgentBuddyScreen.Answer?=null

    private fun current()=runCatching {
        !closed && eligible() && AgentScreen.focused(owner,pkg)?.windowId==window
    }.getOrDefault(false)

    fun start(display:Display,visible:BooleanSupplier,update:Consumer<String>,finish:Consumer<String>){
        val now=SystemClock.elapsedRealtime()
        if(until!=0L || now-offered !in 350L..12000L || !current() || !visible.asBoolean){
            finish.accept("Window changed or permission expired")
            return
        }
        until=now+10000
        fun active()=!closed && SystemClock.elapsedRealtime()<until
        fun permitted()=active() && visible.asBoolean && current()
        fun end(reason:String){
            if(closed)return
            close()
            finish.accept(reason)
        }
        fun checkFocus(){
            if(!permitted())end("Screen help ended")
            else ui.postDelayed({checkFocus()},350)
        }
        fun refresh(){
            if(!permitted()){end("Screen help ended");return}
            worker.execute {
                val answer=runCatching {
                    if(!active())return@execute
                    owner.clearCache()
                    val page=AgentScreen.scan(
                        { AgentScreen.focused(owner,pkg)?.takeIf { it.windowId==window } },pkg,
                        { AgentScreen.windowContext(owner,pkg)?.takeUnless { it.multiWindow || it.keyboardVisible } },
                        guideActive={active()})
                    page?.let { AgentBuddyScreen.answer(it,question) }
                }.getOrNull()
                ui.post {
                    if(closed)return@post
                    if(!permitted()){end("Screen help ended");return@post}
                    if(answer==null){end("Can't read this screen safely");return@post}
                    if(answer!=previous){
                        marker.clear()
                        previous=answer
                        update.accept(answer.text)
                        answer.box?.let { b->
                            marker.show(owner,display,BluetoothObservationPolicy.Pixels(b.left,b.top,b.right,b.bottom),
                                shape=question.shape) { permitted() && previous==answer }
                        }
                    }
                    ui.postDelayed({refresh()},900)
                }
            }
        }
        ui.postDelayed({end("Screen help ended")},10000)
        checkFocus()
        refresh()
    }

    override fun close(){
        closed=true
        ui.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        marker.clear()
        previous=null
    }
}
