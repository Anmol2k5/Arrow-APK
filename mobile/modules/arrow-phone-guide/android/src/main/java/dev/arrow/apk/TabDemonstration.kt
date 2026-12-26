package dev.arrow.apk

/**
 * A user starts this in one visible Assist session, changes tabs themselves, and presses
 * Record for EACH change. No accessibility-event stream is subscribed to. A pair of
 * fresh native reads proves the selected tab, not what happened between checkpoints.
 * Raw snapshots never enter the lesson. Only a reviewed, closed-vocabulary route
 * can leave it. This type has no executor, model, IO or Android Context.
 */
internal class TabDemonstration private constructor(
    private val session:String, private val enrollment:String, private val epoch:Long,
    private val started:Long, private var previous:Frame
) {
    data class Control(val name:String,val resource:String,val bounds:DeviceBounds,val structural:Boolean=false)
    class Frame internal constructor(val receipt:String,val at:Long,val pkg:String,val window:Int,
        val rotation:Int,val screen:DeviceBounds,val controls:Set<Control>,val selected:String)
    enum class Result { RECORDED, NO_CHANGE, AMBIGUOUS, EXPIRED }
    private val steps=mutableListOf<String>()
    val recorded get()=steps.toList()
    private val used=mutableSetOf(previous.receipt)
    private var closed=false
    fun cancel(){closed=true;steps.clear();used.clear()}
    fun active(owner:String,grant:String?,revision:Long,now:Long)= !closed && owner==session &&
        grant==enrollment && revision==epoch && now-started in 0L until 90_000L
    private fun sameSurface(a:Frame,b:Frame)=a.pkg==b.pkg && a.window==b.window &&
        a.rotation==b.rotation && a.screen==b.screen && a.controls==b.controls
    /** Some native tab strips reallocate width to the newly selected tab. Learn the
     * semantic change only when the complete structural strip has the same envelope,
     * order and resource/name identities. The TWO new observations still must match
     * pixel-for-pixel; loose geometry never proves a selection or a future tap. */
    private fun sameBeforeSelection(a:Frame,b:Frame):Boolean {
        if(sameSurface(a,b))return true
        if(a.pkg!=b.pkg || a.window!=b.window || a.rotation!=b.rotation || a.screen!=b.screen ||
            a.selected==b.selected || a.controls.size!=b.controls.size || a.controls.any{!it.structural} ||
            b.controls.any{!it.structural})return false
        fun strip(f:Frame):Pair<DeviceBounds,List<Pair<String,String>>>?{
            val items=f.controls
            val row=items.maxOf{it.bounds.top}<items.minOf{it.bounds.bottom}
            val column=items.maxOf{it.bounds.left}<items.minOf{it.bounds.right}
            if(row==column)return null
            val order=if(row)items.sortedBy{it.bounds.left} else items.sortedBy{it.bounds.top}
            val envelope=DeviceBounds(items.minOf{it.bounds.left},items.minOf{it.bounds.top},
                items.maxOf{it.bounds.right},items.maxOf{it.bounds.bottom})
            return envelope to order.map{it.name to it.resource}
        }
        val x=strip(a)?:return false
        return x==strip(b) && (a.controls.maxOf{it.bounds.top}<a.controls.minOf{it.bounds.bottom})==
            (b.controls.maxOf{it.bounds.top}<b.controls.minOf{it.bounds.bottom})
    }
    fun record(first:Frame?,second:Frame?,owner:String,grant:String?,revision:Long,now:Long):Result {
        if(!active(owner,grant,revision,now) || used.size>=32 || steps.size>=6){cancel();return Result.EXPIRED}
        if(first==null || second==null || !sameBeforeSelection(previous,first) || !sameSurface(first,second) ||
            first.receipt==second.receipt || !used.add(first.receipt) || !used.add(second.receipt) ||
            first.at<=previous.at || second.at<=first.at || now-second.at !in 0L..1_500L ||
            second.at-first.at !in 1L..1_500L || first.selected!=second.selected){
            cancel();return Result.AMBIGUOUS
        }
        val changed=previous.selected!=second.selected
        previous=second
        if(!changed)return Result.NO_CHANGE
        steps+=second.selected
        return Result.RECORDED
    }
    /** Single-use save, not a signal that the store actually committed. */
    fun consume(owner:String,grant:String?,revision:Long,now:Long):String? {
        val shape=if(active(owner,grant,revision,now) && steps.size in 2..6)
            VerifiedRoute.shape(steps.map { AgentStep("tap",it,"") },true) else null
        cancel()
        return shape
    }
    companion object {
        // Keep only public semantic controls, geometry and opaque receipt; no screen text,
        // element handles, IME values, provider context, coordinates for later execution or screenshot.
        fun read(o:DeviceObservation,expectedPkg:String):Frame? {
            if(!AgentScreenPolicy.allowedPackage(expectedPkg) || o.packageName!=expectedPkg || o.windowId<0 ||
                o.protected || o.keyboardVisible || o.multiWindow || !o.bounds.valid || o.rotation !in 0..3 ||
                o.createdAtMs<0 || o.id.length !in 1..100 || o.elements.size !in 2..220 ||
                o.elements.any{it.packageName!=expectedPkg || it.windowId!=o.windowId || it.sensitive || it.editable ||
                    it.role in setOf("dialog","web_content","other_field","search_field") ||
                    it.role=="progress" && (it.description=="Loading" || it.label=="Loading")})return null
            val public=o.elements.mapNotNull { e ->
                val name=DevicePublicNavigation.goal(e.label) ?: return@mapNotNull null
                if(name=="Search" || !e.visible || !e.enabled || e.role!="button" || e.checked!=null ||
                    e.scrollable || e.source!="accessibility" || e.id.isBlank() || !e.id.startsWith(o.id+":") ||
                    (!e.selected && (!e.clickable || "TAP" !in e.actions)) || !e.bounds.valid ||
                    e.bounds.left<o.bounds.left || e.bounds.top<o.bounds.top ||
                    e.bounds.right>o.bounds.right || e.bounds.bottom>o.bounds.bottom) return@mapNotNull null
                Control(name,e.resourceId,e.bounds,e.publicTabMember) to e.selected
            }
            if(public.size !in 2..8 || public.map { it.first.name }.distinct().size!=public.size ||
                public.indices.any { a -> (a+1 until public.size).any { b -> public[a].first.bounds.overlaps(public[b].first.bounds) } })
                return null
            // Do not silently omit a disabled, unnamed or unrecognized structural tab.
            if(o.elements.count{it.publicTabMember}!=public.count{it.first.structural})return null
            val selected=public.singleOrNull { it.second }?.first?.name ?: return null
            return Frame(o.id,o.createdAtMs,expectedPkg,o.windowId,o.rotation,o.bounds,public.map {it.first}.toSet(),selected)
        }
        fun start(owner:String,grant:String?,revision:Long,now:Long,first:Frame?):TabDemonstration? {
            if(owner.isBlank() || grant.isNullOrBlank() || first==null || revision<0 || now-first.at !in 0L..1_500L)return null
            return TabDemonstration(owner,grant,revision,now,first)
        }
    }
}
