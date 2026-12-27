package dev.arrow.apk

import android.content.Context
import android.os.Handler
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

/** A short offline hint. A fresh instance owns one prompt and can never stop a later one. */
internal class AgentTutorVoice(private val main:Handler) {
    private var engine:TextToSpeech?=null
    private var closed=false
    private val expiry=Runnable { close() }
    fun close(){
        if(closed)return
        closed=true
        main.removeCallbacks(expiry)
        val old=engine
        engine=null
        runCatching { old?.stop() }
        runCatching { old?.shutdown() }
        WakeMic.releaseExternal(this)
    }
    fun speak(context:Context,hint:String,language:String="en",current:()->Boolean,onUnavailable:()->Unit){
        fun fail(){
            if(closed)return
            close()
            if(current())onUnavailable()
        }
        if(language !in setOf("en","hi") || !WakeMic.claimExternal(this)){fail();return}
        main.postDelayed(expiry,if(hint.length>100)100_000L else 10_000L)
        try{
            engine=TextToSpeech(context.applicationContext){status->
                main.post {
                    if(closed)return@post
                    if(!current()){close();return@post}
                    val tts=engine
                    if(status!=TextToSpeech.SUCCESS || tts==null){fail();return@post}
                    try{
                        val voice=tts.voices.orEmpty().filter {
                            it.locale.language==language && !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.maxByOrNull { it.quality }
                        if(voice==null || tts.setVoice(voice)!=TextToSpeech.SUCCESS ||
                            tts.voice?.name!=voice.name || tts.voice?.isNetworkConnectionRequired!=false){
                            fail();return@post
                        }
                        tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                            override fun onStart(id:String?)=Unit
                            override fun onDone(id:String?){main.post {close()}}
                            @Deprecated("Required by Android")
                            override fun onError(id:String?){main.post {fail()}}
                        })
                        if(!current()){close();return@post}
                        if(tts.speak(hint,TextToSpeech.QUEUE_FLUSH,null,"arrow-tutor")!=TextToSpeech.SUCCESS)fail()
                    }catch(_:RuntimeException){fail()}
                }
            }
        }catch(_:RuntimeException){fail()}
    }
}
