package dev.arrow.apk

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Adapted from Ollie's SpotlightView. See assets/licenses/voice-ollie.txt.
 * The window already encloses the target, so pulse inwards to avoid clipping. */
internal class AgentSpotlight(context:Context):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
    override fun onDraw(canvas:Canvas){
        val scale=resources.displayMetrics.density
        val animate=ValueAnimator.areAnimatorsEnabled()
        val pulse=if(animate)(2+2*sin(SystemClock.uptimeMillis()/220.0)).toFloat() else 2f
        val inset=minOf((5+pulse)*scale,minOf(width,height)/4f)
        paint.color=0x6638BDF8
        paint.strokeWidth=minOf(9*scale,2*inset)
        canvas.drawRoundRect(inset,inset,width-inset,height-inset,12*scale,12*scale,paint)
        paint.color=0xFF38BDF8.toInt()
        paint.strokeWidth=minOf(3*scale,inset)
        canvas.drawRoundRect(inset,inset,width-inset,height-inset,12*scale,12*scale,paint)
        if(animate)postInvalidateOnAnimation()
    }
}

/** Only fixed guidance phrases are spoken. Never voice an observed label. */
internal class AgentGuideSpeech(private val main:Handler){
    private var player:MediaPlayer?=null
    private var offline:AgentTutorVoice?=null
    private val expire=Runnable{close()}
    fun close(){
        main.removeCallbacks(expire)
        offline?.close()
        offline=null
        val old=player
        player=null
        runCatching{old?.release()}
        WakeMic.releaseExternal(this)
    }
    fun speak(context:Context,cue:AgentRuntime.Cue,clip:ByteArray?,current:()->Boolean){
        close()
        if(!current())return
        if(clip==null){
            offline=AgentTutorVoice(main).also{it.speak(context,cue.words,cue.language,current,{})}
            return
        }
        if(!WakeMic.claimExternal(this))return
        try{
            val audio=MediaPlayer()
            player=audio
            audio.setDataSource(object:MediaDataSource(){
                override fun getSize()=clip.size.toLong()
                override fun close()=Unit
                override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
                    if(position !in 0L until clip.size.toLong())return -1
                    val length=minOf(size,clip.size-position.toInt())
                    clip.copyInto(buffer,offset,position.toInt(),position.toInt()+length)
                    return length
                }
            })
            audio.setOnPreparedListener{
                if(player===it && (!current() || runCatching{it.start()}.isFailure))close()
            }
            audio.setOnCompletionListener{if(player===it)close()}
            audio.setOnErrorListener{p,_,_->if(player===p)close();true}
            main.postDelayed(expire,8000)
            audio.prepareAsync()
        }catch(_:Exception){close()}
    }
}
