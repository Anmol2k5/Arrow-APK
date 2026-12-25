package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo as Info
import dev.arrow.apk.AgentScreenPolicy as Policy

/** A user-supplied public-origin route-preview goal. No current position, location
 * permission, navigation start, arbitrary URL, geocoding or inferred destination. */
internal object AgentMapsRoute {
    const val pkg="com.google.android.apps.maps"
    const val PLACE_TTL=30_000L
    data class Request(val origin:String?,val destination:String?){
        override fun toString()="Public Maps route request"
    }
    class Route private constructor(val origin:String,val destination:String){
        override fun toString()="Reviewed public route preview"
        companion object{
            fun create(origin:String,destination:String):Route?=
                if(DeviceAppMatch.routeUrl(origin,destination)!=null)Route(origin,destination) else null
        }
    }
    /** A verified public detail mints this local one-use continuation. It is not
     * a tap handle and cannot accept another destination or auto-select an origin. */
    class PlaceLease(private val destination:String,private val witnessed:Long){
        private var spent=false
        fun unexpired(now:Long)=witnessed>=0&&now-witnessed in 0L until PLACE_TTL
        fun active(now:Long)=!spent&&unexpired(now)&&DeviceAppMatch.publicRoutePlace(destination)
        fun claim(origin:String,explicitDestination:String?,now:Long):Route?{
            if(!active(now))return null
            spent=true
            if(explicitDestination!=null&&!explicitDestination.equals(destination,true))return null
            return Route.create(origin,destination)
        }
    }
    private fun clean(raw:String):String?=raw.takeIf{it.length in 5..160 &&
        it.none{c->c.isISOControl()||c.category==CharCategory.FORMAT}}?.trim()?.trimEnd('?','!','.','।')?.trim()
    private val prefix=Regex("""(?:show (?:me )?directions|show (?:me )?(?:the )?route(?: preview)?|directions|route(?: preview)?|rasta dikhao|रास्ता दिखाओ)""",RegexOption.IGNORE_CASE)
    private val from=Regex("""(?:show (?:me )?directions|show (?:me )?(?:the )?route(?: preview)?|directions|route(?: preview)?) from (.+?)(?: to (.+))?""",RegexOption.IGNORE_CASE)
    private val hindi=Regex("""(.+?) (?:se|से) (?:rasta dikhao|route dikhao|directions dikhao|रास्ता दिखाओ|रूट दिखाओ)""",RegexOption.IGNORE_CASE)
    @JvmStatic fun requested(raw:String):Boolean {
        val s=clean(raw) ?: return false
        val l=s.lowercase(java.util.Locale.ROOT)
        return prefix.matches(s) || l.startsWith("directions ") || l.startsWith("show directions ") ||
            l.startsWith("show me directions ") || l.startsWith("route from ") || l.startsWith("show route ") ||
            from.matches(s) || hindi.matches(s)
    }
    @JvmStatic fun interpret(raw:String):Request? {
        val s=clean(raw) ?: return null
        if(prefix.matches(s))return Request(null,null)
        val m=from.matchEntire(s) ?: hindi.matchEntire(s) ?: return null
        val origin=m.groupValues[1].takeIf(DeviceAppMatch::publicRoutePlace) ?: return null
        val destination=m.groupValues.getOrNull(2)?.takeIf{it.isNotEmpty()}
        if(destination!=null && !DeviceAppMatch.publicRoutePlace(destination))return null
        return Request(origin,destination)
    }
    /** Before a handoff, require the exact previously verified public place, not
     * just an accessible screen with a similarly named arbitrary string. */
    data class Meta(val owner:String?,val win:Int,val resource:String,val klass:String,val box:Policy.Box,
        val visible:Boolean=true,val enabled:Boolean=true,val editable:Boolean=false,val clickable:Boolean=false,
        val forbidden:Boolean=false,val covered:Boolean=false)
    interface Tree<N:Any>{
        fun meta(n:N):Meta
        fun count(n:N):Int
        fun child(n:N,i:Int):N?
        fun text(n:N):CharSequence?
    }
    data class Part(val id:String,val path:String,val box:Policy.Box)
    data class Key(val window:Int,val frame:Policy.Box,val context:Policy.WindowContext,val parts:List<Part>)
    data class Observation(val key:Key,val at:Long)
    private val titles=setOf("place_name","place_title","placepage_title")
    private val placeMarkers=setOf("place_sheet","placepage_sheet","place_actions","place_overview")
    private val origins=setOf("directions_origin","route_origin","origin_input","origin_text","starting_point","origin")
    private val destinations=setOf("directions_destination","route_destination","destination_input","destination_text","destination")
    private val routeContainers=setOf("directions_results","directions_bottom_sheet","route_preview","route_overview","routes_list","route_options_panel")
    private val routeEvidence=setOf("route_option","route_duration","route_summary","route_option_list","route_details","route_options")
    private val forbiddenIds=Regex("turn_by_turn|turn_instruction|navigation_guidance|navigation_view|navigation_ui|end_navigation|exit_navigation|active_navigation|payment|checkout|signin|sign_in|account_picker|location_permission|saved_address|suggestion|autocomplete",RegexOption.IGNORE_CASE)
    private fun inside(outer:Policy.Box,inner:Policy.Box)=inner.left>=outer.left && inner.top>=outer.top&&
        inner.right<=outer.right&&inner.bottom<=outer.bottom&&inner.right>inner.left&&inner.bottom>inner.top
    private fun matches(value:CharSequence?,wanted:String)=value!=null && value.length==wanted.length &&
        wanted.indices.all{value[it].equals(wanted[it],ignoreCase=true)}
    private fun owned(id:String)=id.removePrefix("$pkg:id/").takeIf{id.startsWith("$pkg:id/")}.orEmpty()

    /** Metadata-only full preflight first. Exactly one public title (source) or
     * two explicit endpoint fields (preview) may be compared. Never read another
     * node's text, route duration/distance, locations, descriptions, or account data. */
    fun <N:Any> read(root:N,tree:Tree<N>,window:Int,frame:Policy.Box,context:Policy.WindowContext,
                     destination:String,origin:String?,still:()->Boolean):Key? {
        if(window<0||context.multiWindow||context.keyboardVisible||!DeviceAppMatch.publicRoutePlace(destination)||
            origin!=null&&DeviceAppMatch.routeUrl(origin,destination)==null||!still())return null
        data class Node<N>(val n:N,val m:Meta,val path:String,val id:String)
        val nodes=mutableListOf<Node<N>>()
        var modal=false
        fun gate(m:Meta):AgentSafeTraversal.Gate {
            val id=owned(m.resource)
            return when{
                m.owner!=pkg || m.win!=window || m.forbidden || !AgentVideoTitleReader.knownResourceOwner(m.resource,pkg) ||
                    Policy.sensitive(m.resource)||WindowInput.privateIdentifier(id)||m.klass.endsWith("WebView")||
                    (m.visible&&(forbiddenIds.containsMatchIn(id)||m.klass.endsWith("ProgressBar") ||
                        id in setOf("loading","loading_indicator","route_loading"))) ||
                    (m.editable && !(origin!=null && id in origins+destinations)) -> AgentSafeTraversal.Gate.PRIVATE
                m.visible&&Policy.opaqueSurface(m.klass,m.resource)->AgentSafeTraversal.Gate.OPAQUE_DIALOG
                else -> AgentSafeTraversal.Gate.ALLOW
            }
        }
        val safe=AgentSafeTraversal.scan(root,still,{gate(tree.meta(it))},tree::count,tree::child,{modal=true}){n,path->
            val m=tree.meta(n)
            if(gate(m)!=AgentSafeTraversal.Gate.ALLOW)return@scan false
            nodes+=Node(n,m,path,owned(m.resource));true
        }
        if(!safe||modal||!still())return null
        fun present(n:Node<N>)=n.m.visible&&n.m.enabled&&n.m.box.overlaps(frame)
        fun good(n:Node<N>)=present(n)&&!n.m.covered&&inside(frame,n.m.box)
        fun exact(n:Node<N>,wanted:String)=still()&&tree.meta(n.n)==n.m&&
            matches(tree.text(n.n),wanted)&&still()
        fun unique(ids:Set<String>):Node<N>?=nodes.filter{it.id in ids&&it.m.visible}.singleOrNull()?.takeIf(::good)
        fun marker(ids:Set<String>):Node<N>?{
            val candidates=nodes.filter{it.id in ids&&it.m.visible}
            if(candidates.groupingBy{it.id}.eachCount().values.any{it>1})return null
            return candidates.filter(::present).minByOrNull{it.path.length}
        }
        fun asPart(n:Node<N>)=Part(n.id,n.path,n.m.box)
        if(origin==null){
            if(nodes.any{it.m.visible && it.id in origins+destinations+routeContainers+routeEvidence})return null
            val title=unique(titles)?.takeIf{!it.m.editable&&!it.m.clickable} ?: return null
            val mark=marker(placeMarkers) ?: return null
            if(mark.path==title.path || !exact(title,destination))return null
            return Key(window,frame,context,listOf(asPart(title),asPart(mark)))
        }
        val inputA=unique(origins) ?: return null
        val inputB=unique(destinations) ?: return null
        val panel=marker(routeContainers) ?: return null
        val evidence=nodes.filter{it.id in routeEvidence&&good(it)&&it.path!=panel.path&&
            it.path.startsWith(panel.path+"/")}.firstOrNull() ?: return null
        if(inputA.path==inputB.path || inputA.m.box.overlaps(inputB.m.box) ||
            !exact(inputA,origin) || !exact(inputB,destination))return null
        return Key(window,frame,context,listOf(asPart(inputA),asPart(inputB),asPart(panel),asPart(evidence)))
    }
    /** Independent result evidence. One observed preview is never enough and no
     * poll can repeat the handoff. This proves an exact visible route-preview UI,
     * not geocoded identity, directions accuracy, distance or actual navigation. */
    class Proof(private val dispatchAt:Long,private val context:Policy.WindowContext){
        private var count=0;private var last=dispatchAt
        private var seen:Observation?=null;private var finished=false
        fun active(now:Long)=!finished && now-dispatchAt in 1L..4_000L && count<8
        fun sample(o:Observation?,now:Long):Boolean{
            if(finished)return false
            if(now-dispatchAt !in 1L..4_000L || ++count>8){finished=true;seen=null;return false}
            if(o==null){if(seen!=null)finished=true;seen=null;return false}
            val c=o.key.context
            if(c.multiWindow||c.keyboardVisible||c.rotation!=context.rotation||
                c.screenWidth!=context.screenWidth||c.screenHeight!=context.screenHeight||
                o.at<=last||o.at>now||now-o.at>450L){finished=true;seen=null;return false}
            last=o.at
            val old=seen
            if(old!=null&&old.key.window!=o.key.window){finished=true;seen=null;return false}
            if(old==null||old.key!=o.key){seen=o;return false}
            if(o.at-old.at<250L)return false
            finished=true;seen=null;return true
        }
    }
}

/** Android adapter: scoped synchronous native metadata, exact endpoint
 * comparisons only. No screen tree, input or text escapes the scanner. */
internal object AgentMapsAndroid {
    fun observe(service:AccessibilityService,window:Int,destination:String,origin:String?,
                still:()->Boolean,readAllowed:()->Boolean):AgentMapsRoute.Observation?=runCatching {
        val pkg=AgentMapsRoute.pkg
        if(Build.VERSION.SDK_INT<33||!still()||!readAllowed())return null
        val start=SystemClock.elapsedRealtime()
        val context=AgentScreen.windowContext(service,pkg)?.takeUnless{it.multiWindow||it.keyboardVisible} ?: return null
        val root=AgentScreen.focused(service,pkg)?.takeIf{it.windowId==window} ?: return null
        val selected=root.window ?: return null
        fun box(rect:Rect)=Policy.Box(rect.left,rect.top,rect.right,rect.bottom)
        val frame=box(Rect().also(selected::getBoundsInScreen))
        if(frame.right<=frame.left||frame.bottom<=frame.top)return null
        val others=service.windows.takeIf{it.size in 1..40}?.filter{
            it.displayId==Display.DEFAULT_DISPLAY&&it.id!=selected.id&&it.layer>=selected.layer
        }?.map{box(Rect().also(it::getBoundsInScreen))} ?: return null
        fun live()=still()&&SystemClock.elapsedRealtime()-start in 0L..450L
        val tree=object:AgentMapsRoute.Tree<Info>{
            override fun meta(n:Info):AgentMapsRoute.Meta {
                val bounds=box(Rect().also(n::getBoundsInScreen))
                return AgentMapsRoute.Meta(n.packageName?.toString(),n.windowId,n.viewIdResourceName.orEmpty(),
                    n.className?.toString().orEmpty(),bounds,n.isVisibleToUser,n.isEnabled,n.isEditable,n.isClickable,
                    n.isPassword || (Build.VERSION.SDK_INT>=34&&n.isAccessibilityDataSensitive) ||
                        WindowInput.privateVariation(n.inputType),others.any{it.overlaps(bounds)})
            }
            override fun count(n:Info)=n.childCount
            override fun child(n:Info,i:Int)=n.getChild(i,0)
            override fun text(n:Info)=if(!live() || !readAllowed() || n.isShowingHintText)null else n.text
        }
        val key=AgentMapsRoute.read(root,tree,window,frame,context,destination,origin,::live) ?: return null
        val fresh=AgentScreen.focused(service,pkg)?.window?.takeIf{it.id==window} ?: return null
        if(!live()||!readAllowed()||box(Rect().also(fresh::getBoundsInScreen))!=frame||AgentScreen.windowContext(service,pkg)!=context)
            return null
        AgentMapsRoute.Observation(key,SystemClock.elapsedRealtime())
    }.getOrNull()
}
