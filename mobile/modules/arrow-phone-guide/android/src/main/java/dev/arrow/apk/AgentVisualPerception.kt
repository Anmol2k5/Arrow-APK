package dev.arrow.apk

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import dev.arrow.phone.AgentVisualHint
import dev.arrow.phone.IconPerception
import java.util.Locale

/**
 * Isolated, explicitly approved read of one selected window. Only unlabelled,
 * non-sensitive semantic affordances get matched. A visual hypothesis is never
 * converted into a Target or passed to AgentScreen.perform().
 */
internal object AgentVisualPerception {
    private val matching=java.util.concurrent.atomic.AtomicBoolean(false)
    private fun requested(name:String):IconPerception.Glyph? = when(name.trim().lowercase(Locale.ROOT)) {
        "search","magnifier","magnifying glass","search icon","khojne wala","khojne wala button","खोज","खोजें","सर्च","खोजने वाला" -> IconPerception.Glyph.SEARCH
        "back","वापस" -> IconPerception.Glyph.BACK
        "close","बंद" -> IconPerception.Glyph.CLOSE
        "add","जोड़ें" -> IconPerception.Glyph.ADD
        "pause","रोकें" -> IconPerception.Glyph.PAUSE
        "play","चलाएँ" -> IconPerception.Glyph.PLAY
        "menu","मेनू" -> IconPerception.Glyph.MENU
        "more","more options","overflow","और विकल्प" -> IconPerception.Glyph.MORE
        "check mark","checkmark","टिक" -> IconPerception.Glyph.CHECK
        "microphone","mic","माइक्रोफ़ोन","माइक" -> IconPerception.Glyph.MICROPHONE
        "home","होम" -> IconPerception.Glyph.HOME
        "camera","कैमरा" -> IconPerception.Glyph.CAMERA
        "shutter","camera shutter","aperture","शटर" -> IconPerception.Glyph.SHUTTER
        "switch camera","flip camera","कैमरा बदलें" -> IconPerception.Glyph.SWITCH_CAMERA
        "skip next","next","अगला" -> IconPerception.Glyph.NEXT
        "skip previous","previous","पिछला" -> IconPerception.Glyph.PREVIOUS
        "settings","सेटिंग्स" -> IconPerception.Glyph.SETTINGS
        "attachment","attach","paperclip","अटैचमेंट" -> IconPerception.Glyph.ATTACHMENT
        "gallery","photos","गैलरी" -> IconPerception.Glyph.GALLERY
        "share","शेयर" -> IconPerception.Glyph.SHARE
        "send","भेजें" -> IconPerception.Glyph.SEND
        "delete","trash","हटाएं" -> IconPerception.Glyph.DELETE
        "edit","pencil","संपादित करें" -> IconPerception.Glyph.EDIT
        "save","सेव" -> IconPerception.Glyph.SAVE
        "download","डाउनलोड" -> IconPerception.Glyph.DOWNLOAD
        "refresh","reload","रीफ़्रेश" -> IconPerception.Glyph.REFRESH
        "tab","टैब" -> IconPerception.Glyph.TAB
        "fullscreen","full screen","expand","फुल स्क्रीन" -> IconPerception.Glyph.FULLSCREEN
        "exit fullscreen","exit full screen","collapse" -> IconPerception.Glyph.EXIT_FULLSCREEN
        else -> null
    }

    fun locate(bitmap: Bitmap, query:String, page:AgentScreenPolicy.Page, current:()->Boolean, done:(AgentVisualHint.Evidence)->Unit) {
        if (!current()) {bitmap.recycle(); return}
        // Keep the lease through OCR as well as icon inference. Cancelling discards
        // the result, but ML Kit may still be reading the bitmap asynchronously.
        if (!matching.compareAndSet(false, true)) {
            bitmap.recycle()
            done(AgentVisualHint.Evidence("A visual lookup is already running. Try again.",null,0,0))
            return
        }
        fun release() {
            bitmap.recycle()
            matching.set(false)
        }
        fun readText(shapeHint: AgentVisualHint.Evidence?) {
            if (!current()) {
                release()
                return
            }
            AgentVisualHint.locate(bitmap, query, shapeHint) { hint ->
                matching.set(false)
                if (current()) done(hint)
            }
        }
        val wanted = requested(query)
        if (wanted == null) {
            readText(null)
            return
        }
        val main = Handler(Looper.getMainLooper())
        try {
            Thread({
                val hint = try { pixelHint(bitmap, page, wanted) }
                catch (_: RuntimeException) { null }
                catch (_: OutOfMemoryError) { null }
                if (!main.post { readText(hint) }) release()
            }, "ArrowLocalIcon").start()
        } catch (_: RuntimeException) {
            release()
            if (current()) done(AgentVisualHint.Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0))
        } catch (_: OutOfMemoryError) {
            release()
            if (current()) done(AgentVisualHint.Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0))
        }
    }

    private fun pixelHint(bmp:Bitmap,page:AgentScreenPolicy.Page,want:IconPerception.Glyph):AgentVisualHint.Evidence? {
        val frame=page.frame
        if(bmp.width!=frame.right-frame.left||bmp.height!=frame.bottom-frame.top)return null
        val nodes=page.nodes.filter{n -> n.tap && !n.edit && !n.unsafe && n.labels.isEmpty() &&
            page.nodes.none{it.path.startsWith(n.path+"/") && (it.unsafe||it.edit||it.tap||it.labels.isNotEmpty())}}
        // Refuse rather than pick only the first few. Duplicate hypotheses must abstain.
        if(nodes.size !in 1..12)return null
        var match:AgentVisualHint.Evidence?=null
        for(n in nodes){
            val b=n.box;val x=b.left-frame.left;val y=b.top-frame.top
            val w=b.right-b.left;val h=b.bottom-b.top
            if(w !in 10..256||h !in 10..256||x<0||y<0||x+w>bmp.width||y+h>bmp.height)return null
            val pixels=IntArray(w*h)
            val glyph=try{bmp.getPixels(pixels,0,w,x,y,w,h);IconPerception.classify(pixels,w,h).glyph}
                finally{pixels.fill(0)}
            if(glyph!=want)continue
            if(match!=null)return AgentVisualHint.Evidence("Several icons match. No mark shown.",null,0,0)
            val row=arrayOf("upper","middle","lower")[(y*2+h)*3/(2*bmp.height)]
            val col=arrayOf("left","center","right")[(x*2+w)*3/(2*bmp.width)]
            match=AgentVisualHint.Evidence(
                "Possible "+want.name.lowercase(Locale.ROOT).replace('_',' ')+" icon in the "+row+" "+col+" of this window. Check manually; no tap was sent.",
                AgentVisualHint.Bounds(x,y,x+w,y+h),bmp.width,bmp.height)
        }
        return match
    }
}
