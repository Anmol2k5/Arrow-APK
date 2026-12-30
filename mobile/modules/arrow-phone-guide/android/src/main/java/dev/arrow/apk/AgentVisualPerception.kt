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
        "profile","प्रोफाइल","प्रोफ़ाइल" -> IconPerception.Glyph.PROFILE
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

    fun locate(bitmap: Bitmap, query:String, page:AgentScreenPolicy.Page, mapping:DeviceVisualGuard.Frame, current:()->Boolean, done:(AgentVisualHint.Evidence)->Unit) {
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
        val colour=query.equals("Blue button",ignoreCase=true)
        if (!colour && wanted == null) {
            readText(null)
            return
        }
        val main = Handler(Looper.getMainLooper())
        try {
            Thread({
                val hint = try { if(colour)colorHint(bitmap,page,mapping) else pixelHint(bitmap,page,mapping,checkNotNull(wanted)) }
                catch (_: RuntimeException) { null }
                catch (_: OutOfMemoryError) { null }
                if (!main.post {
                    if(colour && hint==null){
                        release()
                        if(current())done(AgentVisualHint.Evidence("No single blue button can be distinguished. Nothing marked.",null,0,0))
                    } else readText(hint)
                }) release()
            }, "ArrowLocalIcon").start()
        } catch (_: RuntimeException) {
            release()
            if (current()) done(AgentVisualHint.Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0))
        } catch (_: OutOfMemoryError) {
            release()
            if (current()) done(AgentVisualHint.Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0))
        }
    }

    private fun colorHint(bmp:Bitmap,page:AgentScreenPolicy.Page,mapping:DeviceVisualGuard.Frame):AgentVisualHint.Evidence? {
        var match:AgentVisualHint.Evidence?=null
        for(n in AgentBuddyScreen.colorButtons(page)){
            val b=mapping.sample(n.box,bmp.width,bmp.height) ?: return null
            val x=b.left;val y=b.top;val w=b.right-b.left;val h=b.bottom-b.top
            if(w !in 12..512 || h !in 12..256 || x<2 || y<2 || x+w+2>bmp.width || y+h+2>bmp.height)return null
            val patch=IntArray((w+4)*(h+4))
            val score=try{bmp.getPixels(patch,0,w+4,x-2,y-2,w+4,h+4);IconPerception.blueButtonFace(patch,w+4,h+4)}
                finally{patch.fill(0)}
            if(score<0)return null // competing partly blue surface: do not silently drop it
            if(score==0)continue
            if(match!=null)return null
            match=AgentVisualHint.Evidence("One visible button has a blue fill. Check its function yourself. No input sent.",
                AgentVisualHint.Bounds(x,y,x+w,y+h),bmp.width,bmp.height,AgentVisualHint.Basis.COLOR,score)
        }
        return match
    }

    private fun pixelHint(bmp:Bitmap,page:AgentScreenPolicy.Page,mapping:DeviceVisualGuard.Frame,want:IconPerception.Glyph):AgentVisualHint.Evidence? {
        val frame=page.frame
        val nodes=AgentBuddyScreen.iconNodes(page)
        if(nodes.isEmpty())return null
        var match:AgentVisualHint.Evidence?=null
        for(n in nodes){
            val b=mapping.sample(n.box,bmp.width,bmp.height) ?: return null
            val x=b.left;val y=b.top
            val w=b.right-b.left;val h=b.bottom-b.top
            if(w !in 10..256||h !in 10..256||x<0||y<0||x+w>bmp.width||y+h>bmp.height)return null
            val pixels=IntArray(w*h)
            val classification=try{bmp.getPixels(pixels,0,w,x,y,w,h);IconPerception.classify(pixels,w,h)}
                finally{pixels.fill(0)}
            if(classification.glyph!=want)continue
            if(match!=null)return AgentVisualHint.Evidence("Several icons match. No mark shown.",null,0,0)
            val row=arrayOf("upper","middle","lower")[((n.box.top-frame.top)+(n.box.bottom-frame.top))*3/(2*(frame.bottom-frame.top))]
            val col=arrayOf("left","center","right")[((n.box.left-frame.left)+(n.box.right-frame.left))*3/(2*(frame.right-frame.left))]
            match=AgentVisualHint.Evidence(
                "Possible "+(if(want==IconPerception.Glyph.MORE)"three-dot (overflow-style)" else if(want==IconPerception.Glyph.PROFILE)"profile-style person" else want.name.lowercase(Locale.ROOT).replace('_',' '))+
                    " icon in the "+row+" "+col+" of this window. Its function is not verified. No tap was sent.",
                AgentVisualHint.Bounds(x,y,x+w,y+h),bmp.width,bmp.height,
                AgentVisualHint.Basis.SHAPE,classification.similarity)
        }
        return match
    }
}
