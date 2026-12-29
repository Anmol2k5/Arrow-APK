package dev.arrow.apk

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Keep the existing ChatGPT registration and an explicit, temporary Gemini grant separate. */
internal object BuddyPlanning {
    class Selection(val model:String,val chat:PhonePlanning.NavigationSelection?=null) {
        val provider=if(chat==null)"Google Gemini" else "OpenAI"
    }
    private val main=Handler(Looper.getMainLooper())
    private var google:Selection?=null
    private var chat:Selection?=null
    private var key:String?=null
    private var until=0L
    private val calls=mutableSetOf<BuddyGemini.Call>()

    @JvmStatic @Synchronized fun enable(value:String,model:String):Boolean {
        if(!value.matches(Regex("[A-Za-z0-9_-]{20,160}")) || !BuddyGemini.validModel(model)) return false
        clear()
        val grant=Selection(model)
        google=grant
        key=value
        until=SystemClock.elapsedRealtime()+600000
        main.postDelayed({ synchronized(this){ if(google===grant)clear() } },600000)
        return true
    }
    @JvmStatic @Synchronized fun clear(){
        key=null
        google=null
        calls.forEach { it.cancel() }
        calls.clear()
    }
    @Synchronized fun selection():Selection? {
        google?.let { if(SystemClock.elapsedRealtime()<until)return it else clear() }
        val registered=PhonePlanning.selection() ?: return null
        return chat?.takeIf { it.chat===registered } ?: Selection(registered.model,registered).also { chat=it }
    }
    @Synchronized fun brain(device:AgentBrain.Device,approved:Selection):AgentBrain? {
        if(selection()!==approved)return null
        approved.chat?.let { return PhonePlanning.brain(device,it) }
        calls.removeAll { !it.active() }
        val call=BuddyGemini.Call(approved.model) {
            synchronized(this){ key?.takeIf { google===approved && SystemClock.elapsedRealtime()<until } }
        }
        calls.add(call)
        return AgentBrain(device,call)
    }
}
