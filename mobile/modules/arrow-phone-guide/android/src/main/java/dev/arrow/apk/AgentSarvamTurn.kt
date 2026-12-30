package dev.arrow.apk

import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.function.Consumer
import kotlin.concurrent.thread

/** A single tap-authorized command. No audio file, screen tree or conversation history. */
internal class AgentSarvamTurn(private val service:WakeService,private val selection:PhonePlanning.NavigationSelection) {
    private val main=Handler(Looper.getMainLooper())
    private val epoch=ArrowIslandSessions.stopEpoch()
    @Volatile private var closed=false
    @Volatile private var mic:WakeMic?=null
    private var started=false
    private var recording:ByteArray?=null
    private val http=object:PlanningHttp(){
        override fun requestCurrent()=super.requestCurrent() && valid()
    }
    fun valid()=!closed && epoch==ArrowIslandSessions.stopEpoch() && PhonePlanning.apiSelection()===selection
    // A local preflight, not a reservation or a paid request. Transport rechecks its
    // atomic budget at send time; exhaustion must never prompt for needless recording.
    fun canTranscribe()=valid() && (PhonePlanning.speechUsage(selection)?.available ?: 0)>0
    fun close(){
        closed=true
        http.cancel()
        main.removeCallbacksAndMessages(null)
        recording?.fill(0)
        recording=null
        runCatching{mic?.close()}
    }
    fun record(ready:Runnable,finished:Consumer<Boolean>){
        if(!canTranscribe() || started)return finished.accept(false)
        started=true
        thread(name="Arrow single voice turn",isDaemon=true){
            val clip=runCatching{capture(ready)}.getOrNull()
            main.post{
                if(!valid())clip?.fill(0)
                if(!closed){
                    recording=clip.takeIf{valid()}
                    finished.accept(recording!=null)
                }else clip?.fill(0)
            }
        }
    }
    private fun capture(ready:Runnable):ByteArray?{
        if(!canTranscribe())return null
        val samples=ShortArray(WakeAcoustic.RATE/10)
        val pcm=ByteBuffer.allocate(44+7*WakeAcoustic.RATE*2).order(ByteOrder.LITTLE_ENDIAN)
        try{
            WakeMic.open(service).use{input->
                mic=input
                if(!valid())return null
                main.post{if(valid())ready.run()}
                pcm.position(44)
                var heard=0
                var silent=0
                for(i in 0 until 70){
                    if(!valid() || WakeService.muted(service) || !input.block(samples) || input.silenced())return null
                    var energy=0L
                    for(sample in samples){pcm.putShort(sample);energy+=sample.toLong()*sample}
                    if(energy/samples.size>180L*180){heard++;silent=0}else silent++
                    if(heard>=2 && silent>=10)break
                }
                if(heard<2 || !valid())return null
            }
            val length=pcm.position()
            pcm.rewind()
            pcm.put("RIFF".toByteArray()).putInt(length-8).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(WakeAcoustic.RATE).putInt(WakeAcoustic.RATE*2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(length-44)
            return pcm.array().copyOf(length)
        }finally{mic=null;samples.fill(0);pcm.array().fill(0)}
    }
    fun send(reply:Consumer<String>){
        val wav=recording ?: return reply.accept("")
        recording=null
        thread(name="Arrow Sarvam transcription",isDaemon=true){
            val words=try{
                if(valid())PhonePlanning.transcribeTurn(selection,http,wav) else ""
            }catch(_:Exception){""}finally{wav.fill(0)}
            main.post{if(!closed)reply.accept(if(valid())words else "")}
        }
    }
}
