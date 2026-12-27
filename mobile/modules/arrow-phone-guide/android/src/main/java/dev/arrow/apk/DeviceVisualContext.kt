package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native read-once route. Only call from a visible native approval click, never directly from JS,
 * a model or a background job. stillCurrent binds that click to the session, event generation,
 * observation and Stop state. No screenshot is returned, cached, persisted or uploaded.
 */
internal object DeviceVisualContext {
    // Main thread only. Duplicate callbacks/clicks cannot consume an already used approval.
    private val spent=mutableMapOf<Pair<String,String>,Long>()
    private var busy=false
    fun readApproved(service:AccessibilityService,request:DeviceVisualRequest,before:DeviceObservation,
                     query:String,stillCurrent:()->Boolean,done:(DeviceVisualResult)->Unit) {
        fun result(s:DeviceStatus,reason:String,items:List<DeviceElement> = emptyList())=
            DeviceVisualResult(s,request.observationId,reason,items)
        if(Looper.myLooper()!=Looper.getMainLooper() || Build.VERSION.SDK_INT<34){
            done(result(DeviceStatus.UNSUPPORTED,"Requires visible native review and Android 14+ window capture."));return
        }
        val now=SystemClock.elapsedRealtime()
        if(!AgentScreenPolicy.permittedQuery(query) || !AgentScreenPolicy.permittedLabel(query)){
            done(result(DeviceStatus.BLOCKED,"Choose a short, non-sensitive control name."));return
        }
        // Permission or the focused window can disappear between binder calls.
        fun permitted():Boolean=try{stillCurrent()}catch(_:RuntimeException){false}
        val mapping=DeviceVisualGuard.frame(request,before,now)
        if(mapping==null || !permitted()){
            done(result(DeviceStatus.BLOCKED,"No fresh, private, scoped window available."));return
        }
        fun scan():AgentScreenPolicy.Page? {
            if(!permitted())return null
            // Use the guide scanner: even before masking, do not read actual search-field
            // values. Revalidate the full lease at scan boundaries, not per node (the
            // caller may itself prove freshness by rereading the whole hierarchy).
            val p=try{AgentScreen.scan({AgentScreen.focused(service,before.packageName)},
                before.packageName,{AgentScreen.windowContext(service,before.packageName)},guideActive={true})}catch(_:RuntimeException){null} ?: return null
            val f=p.frame; val b=before.bounds
            if(!permitted() || p.pkg!=before.packageName || p.window!=before.windowId ||
                f.left!=b.left || f.top!=b.top || f.right!=b.right || f.bottom!=b.bottom ||
                p.context.rotation!=before.rotation || p.context.screenWidth!=before.widthPx ||
                p.context.screenHeight!=before.heightPx || p.context.multiWindow || p.context.keyboardVisible ||
                p.dialogVisible || p.loading || p.nodes.isEmpty() || p.nodes.any {it.unsafe ||
                    it.kind==AgentScreenPolicy.Role.WEB_CONTENT || (it.edit && it.kind!=AgentScreenPolicy.Role.SEARCH_FIELD)})return null
            val fields=p.nodes.filter {it.edit}.map {it.box.let{b->DeviceBounds(b.left,b.top,b.right,b.bottom)}}.sortedBy { it.toString() }
            if(fields!=before.elements.filter { it.editable }.map { it.bounds }.sortedBy {it.toString()})return null
            return p
        }
        val first=scan()
        if(first==null){done(result(DeviceStatus.STALE_OBSERVATION,"Window changed or is private."));return}
        if(query.equals("Blue button",ignoreCase=true) &&
            ((request.crop!=null && request.crop!=before.bounds) ||
            AgentBuddyScreen.colorButtons(first).isEmpty())){
            done(result(DeviceStatus.BLOCKED,"Full reviewed window with comparable public buttons required. No image read."));return
        }
        val key=request.sessionId to request.observationId
        spent.entries.removeAll{now-it.value>DeviceVisualGuard.MAX_AGE}
        if(busy || spent.containsKey(key) || spent.size>=32){
            done(result(DeviceStatus.BLOCKED,"Lookup active or already used. Review a fresh observation."));return
        }
        spent[key]=now;busy=true
        val main=Handler(Looper.getMainLooper())
        val finished=AtomicBoolean(false)
        lateinit var timeout:Runnable
        fun finish(r:DeviceVisualResult) {
            if(finished.compareAndSet(false,true)){
                main.removeCallbacks(timeout); busy=false; done(r)
            }
        }
        timeout=Runnable{finish(result(DeviceStatus.TIMEOUT,"Lookup expired; no guide returned."))}
        main.postDelayed(timeout,8_000L)
        fun fresh():Boolean {
            if(finished.get() || SystemClock.elapsedRealtime()-before.createdAtMs !in 0..DeviceVisualGuard.MAX_AGE ||
                SystemClock.elapsedRealtime()-now !in 0..8000L)return false
            val p=scan() ?: return false
            return p.nodes==first.nodes && p.frame==first.frame && p.context==first.context
        }
        val masks=DeviceVisualGuard.masks(before)
        val crop=mapping.region
        // Keep the complete original hierarchy and original physical coordinates.
        // Removing controls outside a crop can turn two possible matches into one;
        // projecting a rounded snapshot early loses ownership/geometry evidence.
        val captureStart=SystemClock.uptimeMillis()
        try {
            service.takeScreenshotOfWindow(first.window,service.mainExecutor,object:AccessibilityService.TakeScreenshotCallback {
                override fun onFailure(errorCode:Int){
                    finish(when(errorCode){
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
                            result(DeviceStatus.PERMISSION_REQUIRED,"Window capture permission is unavailable.")
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
                            result(DeviceStatus.BLOCKED,"Android protects this window; no image was used.")
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW,
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY ->
                            result(DeviceStatus.STALE_OBSERVATION,"The selected window is no longer available.")
                        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                            result(DeviceStatus.BLOCKED,"Android limited this read; no automatic retry.")
                        else -> result(DeviceStatus.FAILED,"Window capture unavailable.")
                    })
                }
                override fun onSuccess(r:AccessibilityService.ScreenshotResult){
                    val capturedAt=r.timestamp // do not retain the hardware buffer across model/OCR callbacks
                    var pixels:Bitmap?=null
                    try{
                        r.hardwareBuffer.use { buffer->
                            val b=before.bounds
                            if(!fresh() || !DeviceVisualGuard.captureFresh(captureStart,capturedAt,SystemClock.uptimeMillis()) || buffer.width!=b.right-b.left || buffer.height!=b.bottom-b.top)return@use
                            val hw=Bitmap.wrapHardwareBuffer(buffer,r.colorSpace) ?: return@use
                            try {
                                // Software canvas cannot read a hardware bitmap. Use a temporary bounded
                                // software copy; destroy it synchronously before passing only the crop to OCR.
                                val software=hw.copy(Bitmap.Config.ARGB_8888,masks.isNotEmpty()) ?: return@use
                                try{
                                    if(masks.isNotEmpty()){
                                        val opaque=Paint().apply{color=android.graphics.Color.BLACK}
                                        val canvas=Canvas(software)
                                        for(m in masks)canvas.drawRect(Rect(m.left-b.left,m.top-b.top,m.right-b.left,m.bottom-b.top),opaque)
                                    }
                                    pixels=Bitmap.createBitmap(mapping.width,mapping.height,Bitmap.Config.ARGB_8888)
                                    Canvas(pixels!!).drawBitmap(software,Rect(crop.left-b.left,crop.top-b.top,crop.right-b.left,crop.bottom-b.top),
                                        Rect(0,0,mapping.width,mapping.height),Paint(Paint.FILTER_BITMAP_FLAG))
                                }finally{software.recycle()}
                            }finally{hw.recycle()}
                        }
                        val image=pixels
                        if(image==null || !fresh()){
                            finish(result(DeviceStatus.STALE_OBSERVATION,"Window changed; discarded image."));return
                        }
                        // AgentVisualPerception owns bitmap release even on stale evidence or busy recognizer.
                        AgentVisualPerception.locate(image,query,first,mapping,::fresh){e->
                            fun pixelsCurrent()=permitted() &&
                                DeviceVisualGuard.captureFresh(captureStart,capturedAt,SystemClock.uptimeMillis())
                            if(!fresh() || !pixelsCurrent()){finish(result(DeviceStatus.STALE_OBSERVATION,"Screen changed or capture expired; discarded result."));return@locate}
                            val hit=e.box()
                            val item=if(hit!=null && e.supported() && e.width()==mapping.width && e.height()==mapping.height)
                                DeviceVisualGuard.candidate(before,mapping,DeviceBounds(hit.left(),hit.top(),hit.right(),hit.bottom())) else null
                            val visible=DeviceVisualGuard.visibleCandidate(item,::pixelsCurrent){ bounds->
                                DeviceScreenObservation.hintIsUncovered(service,before.windowId,bounds)
                            }
                            if(visible==null)finish(result(DeviceStatus.TARGET_NOT_FOUND,"No unique, privacy-checked guide target."))
                            else finish(result(DeviceStatus.VERIFIED,e.basisNote()+" Inspect it yourself. No input sent.",listOf(visible)))
                        }
                        pixels=null
                    }catch(_:RuntimeException){finish(result(DeviceStatus.FAILED,"Visual lookup unavailable."))}
                    catch(_:OutOfMemoryError){finish(result(DeviceStatus.FAILED,"Not enough memory for a safe lookup."))}
                    finally{pixels?.takeUnless{it.isRecycled}?.recycle()}
                }
            })
        }catch(_:RuntimeException){finish(result(DeviceStatus.BLOCKED,"No authorized window capture available."))}
    }
}
