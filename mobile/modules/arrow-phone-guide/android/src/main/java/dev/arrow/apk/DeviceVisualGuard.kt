package dev.arrow.apk

/** A bounded mapping between a reviewed screen crop (physical, rotated screen pixels) and a
 * private inference bitmap. This type and its results convey no permission to send input. */
internal object DeviceVisualGuard {
    const val MAX_AGE = 12_000L
    private fun contains(a:DeviceBounds,b:DeviceBounds) = a.valid && b.valid &&
        a.left<=b.left && a.top<=b.top && a.right>=b.right && a.bottom>=b.bottom
    data class Frame(val region:DeviceBounds,val width:Int,val height:Int) {
        private val w=region.right-region.left
        private val h=region.bottom-region.top
        private fun floor(i:Int,n:Int,d:Int)=(i.toLong()*n/d).toInt()
        private fun ceil(i:Int,n:Int,d:Int)=((i.toLong()*n+d-1)/d).toInt()
        fun local(b:DeviceBounds):DeviceBounds? {
            if(!contains(region,b))return null
            return DeviceBounds(floor(b.left-region.left,width,w),floor(b.top-region.top,height,h),
                ceil(b.right-region.left,width,w),ceil(b.bottom-region.top,height,h))
        }
        fun screen(b:DeviceBounds):DeviceBounds? {
            if(!contains(DeviceBounds(0,0,width,height),b))return null
            return DeviceBounds(region.left+floor(b.left,w,width),region.top+floor(b.top,h,height),
                region.left+ceil(b.right,w,width),region.top+ceil(b.bottom,h,height))
        }
    }
    fun frame(r:DeviceVisualRequest,o:DeviceObservation,now:Long):Frame? {
        if(r.sessionId.isBlank() || r.sessionId.length>256 || r.observationId.isBlank() || r.observationId.length>128 || r.observationId!=o.id ||
            r.packageName!=o.packageName || !AgentScreenPolicy.allowedPackage(o.packageName) || o.windowId<0 ||
            o.localTabWords!=null || o.localTabShape!=null || o.protected || o.keyboardVisible || o.multiWindow || o.rotation !in 0..3 ||
            o.createdAtMs<0 || now<o.createdAtMs || now-o.createdAtMs>MAX_AGE || o.fingerprint.isBlank() ||
            o.elements.any { it.sensitive || (it.editable && (it.role!="search_field" || !contains(o.bounds,it.bounds))) || it.packageName!=o.packageName || it.windowId!=o.windowId } ||
            o.elements.isEmpty() || r.maximumSide !in 64..1024)return null
        val b=o.bounds
        if(o.widthPx !in 1..16384 || o.heightPx !in 1..16384 || !contains(DeviceBounds(0,0,o.widthPx,o.heightPx),b) ||
            (b.right-b.left).toLong()*(b.bottom-b.top)>10_000_000L)return null
        val crop=r.crop ?: b
        if(!contains(b,crop))return null
        val w=crop.right-crop.left; val h=crop.bottom-crop.top
        if(w<8 || h<8)return null
        val d=maxOf(w,h); val n=minOf(d,r.maximumSide)
        return Frame(crop,maxOf(1,(w*n+d/2)/d),maxOf(1,(h*n+d/2)/d))
    }
    /** The existing semantic reader admits editable nodes only for recognized search fields.
     * Blank these rectangles before resampling; pad edges to avoid bilinear color leakage. */
    fun masks(o:DeviceObservation):List<DeviceBounds> = o.elements.filter { it.editable }.map {
        val b=it.bounds; val f=o.bounds
        DeviceBounds(maxOf(f.left,b.left-4),maxOf(f.top,b.top-4),minOf(f.right,b.right+4),minOf(f.bottom,b.bottom+4))
    }
    /** A window screenshot omits overlying windows. A match behind a dialog, keyboard
     * or the assistant's bubble is not an on-screen guide. Always recheck the session after
     * querying native geometry, without reading the overlying window's identity or contents. */
    fun visibleCandidate(e:DeviceElement?,current:()->Boolean,clear:(DeviceBounds)->Boolean):DeviceElement? {
        if(e==null || e.source!="local_visual_guide" || e.enabled || e.actions.isNotEmpty() ||
            !e.bounds.valid || !current() || !clear(e.bounds) || !current())return null
        return e
    }
    fun candidate(o:DeviceObservation,frame:Frame,b:DeviceBounds):DeviceElement? {
        val box=frame.screen(b) ?: return null
        if(o.localTabWords!=null || o.localTabShape!=null || masks(o).any(box::overlaps))return null
        return DeviceElement("${o.id}:guide:1",o.packageName,o.windowId,"visual_hint",box,
            label="Visual guide 1",enabled=false,source="local_visual_guide",
            // A shape/OCR hypothesis, not a calibrated detector probability.
            confidence=0.0)
    }
}
