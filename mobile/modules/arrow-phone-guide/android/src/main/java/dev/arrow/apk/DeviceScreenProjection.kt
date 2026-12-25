package dev.arrow.apk

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.UUID
import dev.arrow.apk.AgentScreenPolicy as P

/** Converts a bounded, ephemeral, package-owned policy Page to local, redacted value objects.
 * Raw editable values, unclassified visible strings, and app-defined class names never leave here.
 * Recognition does not grant permission to act. No window or node objects are cached. */
internal object DeviceScreenProjection {
    const val MAX_AGE_MS = 12_000L // maximum native card dwell; not permission to reuse its node
    private const val FRESH_READ_MS = 750L
    fun currentRead(at:Long,now:Long) = at>=0L && now>=at && now-at<=FRESH_READ_MS
    private val salt = ByteArray(32).also(SecureRandom()::nextBytes)
    private val labels = ("Search|Search box|Search field|Search bar|Search button|Search results|Results|Home|Back|"+
        "Navigate up|Menu|Open menu|More options|Next|Previous|Play|Pause|Library|Gallery|Albums|"+
        "Photos|Videos|Camera|Switch camera|Filters|Browse|Browse books|Explore|History|List|Scroll|"+
        "Settings|Profile|Books|Catalog|Details|Overview|Downloads|Trending|Music|Playing|Paused|Loading|Playback|"+
        "खोज|खोजें|सर्च|होम|वापस|मेन्यू|आगे|पीछे|लाइब्रेरी|वीडियो|एल्बम|फ़ोटो|फोटो|संगीत|एक्सप्लोर|ट्रेंडिंग|प्ले|पॉज़").split('|').associateBy { it.lowercase(Locale.ROOT) }
    private val idParts=("search src edit text box field bar input query action btn button home back up menu more options next previous play pause library "+
        "gallery albums photos videos camera switch filters browse books explore history list scroll settings profile tab toolbar "+
        "icon item result results container recycler view dropdown checkbox toggle title header details overview catalog music playback media player state status seek progress control").split(' ').toSet()
    private val camelBoundary=Regex("([a-z])([A-Z])")
    private fun safeId(s:String):String {
        if(s.isEmpty() || s.length>64 || P.resourceId(s)!=s)return ""
        val words=s.replace(camelBoundary,"$1_$2").lowercase(Locale.ROOT).split('_')
        return s.takeIf { words.size in 1..5 && words.all(idParts::contains) }.orEmpty()
    }
    private fun label(s:String?):String? = s?.trim()?.lowercase(Locale.ROOT)?.let(labels::get)
    private fun P.Box.bounds() = DeviceBounds(left,top,right,bottom)
    data class Extra(val focused:Boolean=false,val longClickable:Boolean=false,val longAction:Boolean=false,
                     val left:Boolean=false,val right:Boolean=false,val imeEnter:Boolean=false,val hint:String?=null,val state:String?=null,val ownedSetText:Boolean=false)
    fun elementIdForIndex(o:DeviceObservation,i:Int):String? = "${o.id}:$i".takeIf { id -> o.elements.any { it.id==id } }
    fun indexForId(o:DeviceObservation,id:String):Int? {
        if(id.length>100 || !id.startsWith("${o.id}:"))return null
        val i=id.substringAfterLast(':').toIntOrNull() ?: return null
        return i.takeIf { it in 0 until 220 && elementIdForIndex(o,it)==id }
    }
    fun snapshot(page:P.Page, extra:Map<Int,Extra> = emptyMap(), detailed:Boolean=false,
                 receipt:String=(if(detailed)"n-" else "p-")+UUID.randomUUID()):DeviceObservation? {
        val frame=page.frame.bounds()
        if(!P.allowedPackage(page.pkg) || page.window<0 || page.time<0 || !frame.valid ||
            page.context.multiWindow || page.nodes.size !in 1..220 ||
            page.nodes.any { it.kind in setOf(P.Role.WEB_CONTENT,P.Role.DIALOG,P.Role.OTHER_FIELD) ||
                isGuideField(it.role,it.id,0) && (!it.edit || it.kind!=P.Role.SEARCH_FIELD) })return null
        val indices=page.nodes.indices.filter { i->
            val n=page.nodes[i]; page.readable(n) && n.box.bounds().valid && n.box.overlaps(page.frame)
        }
        val retained=BooleanArray(page.nodes.size).also { bits->indices.forEach { bits[it]=true } }
        val projectedIds=page.nodes.map { safeId(it.id) }
        val byPath=indices.associateBy { page.nodes[it].path }
        fun id(i:Int)="$receipt:$i"
        val parent=indices.associateWith { i -> byPath[page.nodes[i].path.substringBeforeLast('/',"")] }
        val children=indices.groupBy { parent[it] }
        val targets=page.targets.associateBy {it.index}
        val fields=indices.filter { page.nodes[it].kind==P.Role.SEARCH_FIELD }
        val nodes=indices.map { i->
            val n=page.nodes[i];val x=extra[i] ?: Extra();val t=targets[i]
            val name=if(n.kind==P.Role.SEARCH_FIELD)"Search" else label(t?.label)
                ?: n.labels.mapNotNull(::label).distinct().singleOrNull().orEmpty()
            val caps=mutableSetOf<String>()
            if(n.enabled && page.context.keyboard?.overlaps(n.box)!=true) {
                if(t!=null && !n.edit && n.checked==null && name.isNotEmpty() && "tap" in t.verbs && label(t.label)!=null) {
                    caps+=DeviceActionType.TAP.name
                    if(name=="Play" || name=="प्ले")caps+=DeviceActionType.PLAY_MEDIA.name
                    if(name=="Pause" || name=="पॉज़")caps+=DeviceActionType.PAUSE_MEDIA.name
                }
                if(t!=null && ("forward" in t.verbs || "backward" in t.verbs)){
                    if("forward" in t.verbs)caps+=DeviceActionType.SCROLL_FORWARD.name
                    if("backward" in t.verbs)caps+=DeviceActionType.SCROLL_BACKWARD.name
                    if(x.left)caps+=DeviceActionType.SCROLL_LEFT.name
                    if(x.right)caps+=DeviceActionType.SCROLL_RIGHT.name
                }
                if(!page.loading && detailed && fields.singleOrNull()==i && n.edit && !n.unsafe && x.ownedSetText && DeviceOwnedSearch.eligibleId(page.pkg,n.id)){
                    caps+=DeviceActionType.REPLACE_TEXT.name;caps+=DeviceActionType.CLEAR_TEXT.name
                    // Still inert until exact native owned-query receipt and user review.
                    if(page.context.keyboardVisible && n.appOwnedId && x.focused && x.imeEnter && projectedIds[i]==n.id)
                        caps+=DeviceActionType.SUBMIT_SEARCH.name
                }
                if(fields.singleOrNull()==i && t!=null && "type" in t.verbs){
                    caps+=DeviceActionType.TYPE_TEXT.name

                }
            }
            val klass=n.role.takeIf { it.substringBeforeLast('.',"") in setOf("android.widget","android.view") ||
                    it=="androidx.recyclerview.widget.RecyclerView" || it=="androidx.compose.ui.platform.AndroidComposeView" }.orEmpty()
                .takeIf { it.substringAfterLast('.') in setOf("Button","ImageButton","TextView","ImageView","EditText","ScrollView",
                    "HorizontalScrollView","LinearLayout","FrameLayout","RelativeLayout","View","ViewGroup","Switch","CheckBox",
                    "RadioButton","Spinner","ListView","RecyclerView","AndroidComposeView","ProgressBar","SeekBar") }.orEmpty()
            val role=when(klass){"android.widget.ProgressBar"->"progress";"android.widget.SeekBar"->"slider";else->n.kind.name.lowercase(Locale.ROOT)}
            // The reader recognizes a closed local loading announcement even when it only
            // exists in Android's stateDescription. Carry just that public fact; never its words.
            val status=if(role=="progress" && n.enabled && !n.unsafe && !n.edit && !n.tap && n.announcesLoading)
                "Loading" else label(x.state)?.takeIf{it in setOf("Playing","Paused","Loading")} ?: label(n.description)
            DeviceElement(id(i),page.pkg,page.window,role,n.box.bounds(),label=name,
                resourceId=projectedIds[i],className=klass,description=status.orEmpty(),
                hint=label(x.hint).orEmpty(),enabled=n.enabled,clickable=n.tap,longClickable=x.longClickable,
                editable=n.edit,scrollable=n.scrollable,selected=n.selected,checked=n.checked,focused=x.focused,
                parentId=parent[i]?.let(::id),childIds=Collections.unmodifiableList(children[i].orEmpty().map(::id)),
                actions=Collections.unmodifiableSet(caps))
        }
        // Includes suppressed labels/geometry in a process-blinded change detector, never in DTO labels.
        // Length boundaries prevent structurally different snapshots from sharing a serialization.
        val md=MessageDigest.getInstance("SHA-256");md.update(salt)
        fun add(s:String){val b=s.toByteArray(Charsets.UTF_8);md.update((b.size ushr 24).toByte());md.update((b.size ushr 16).toByte())
            md.update((b.size ushr 8).toByte());md.update(b.size.toByte());md.update(b)}
        add(page.pkg);add(page.window.toString());add(page.context.toString());add(frame.toString())
        for((i,n) in page.nodes.withIndex()){
            add(n.path);add(projectedIds[i]);add(n.kind.name);add(n.box.toString());add(n.unsafe.toString());add(n.edit.toString())
            // Editable or policy-withheld contents are not even hashed. For a noneditable safe
            // node, preserve blind change evidence without publishing arbitrary words in the DTO.
            val publicComparison=if(retained[i] && !n.edit && !n.unsafe)n.labels.filter(P::permittedLabel) else emptyList()
            add(publicComparison.size.toString());publicComparison.forEach(::add);add(n.selected.toString());add(n.checked.toString())
            add(n.enabled.toString());add(n.tap.toString());add(n.forward.toString());add(n.backward.toString())
            add(n.announcesLoading.toString());add(n.clippedAtWindow.toString());add(n.heading.toString());add(n.collection.name);add(n.row.toString());add(n.column.toString())
        }
        for ((i,n) in indices.zip(nodes)){ add(i.toString());add(n.actions.sorted().joinToString(","));add(n.focused.toString())
            add(n.longClickable.toString());add(n.label);add(n.hint);add(n.description) }
        val digest=md.digest()
        val hex="0123456789abcdef"
        val fingerprint=CharArray(digest.size*2).also { out -> digest.forEachIndexed { i,b ->
            val value=b.toInt() and 255; out[2*i]=hex[value ushr 4]; out[2*i+1]=hex[value and 15]
        } }.concatToString()
        return DeviceObservation(receipt,page.pkg,page.window,frame,page.time,fingerprint,Collections.unmodifiableList(nodes),
            page.context.rotation?:0,page.context.screenWidth?:0,page.context.screenHeight?:0,page.context.keyboardVisible,false,
            summary=page.compactSummary())
    }
    /** Equality proof only, never for dispatch. The legacy page hides TYPE on occupied search
     * fields; the privacy-preserving scanner intentionally never reads occupancy. Reproduce just
     * that nonauthoritative affordance while still matching every structural field. Actual text
     * equality is then checked natively in the exact matched node without exposing its value. */
    fun comparisonForTextReceipt(page:P.Page,index:Int,review:DeviceElement):P.Page? {
        val n=page.nodes.getOrNull(index) ?: return null
        if(review.role!="search_field" || !review.editable || n.kind!=P.Role.SEARCH_FIELD ||
            !n.edit || n.unsafe || page.nodes.count{it.edit}!=1)return null
        if(DeviceActionType.TYPE_TEXT.name in review.actions || n.value==null)return page
        val nodes=page.nodes.toMutableList()
        nodes[index]=n.copy(value=null)
        return P.Page(page.pkg,page.window,page.frame,nodes,page.time,page.context)
    }

    /** Both projections use the original receipt during the private comparison. Public observations always get new IDs. */
    fun matches(before:DeviceObservation,fresh:DeviceObservation,now:Long):Boolean =
        now>=before.createdAtMs && now-before.createdAtMs<MAX_AGE_MS &&
        fresh.createdAtMs in before.createdAtMs..now && currentRead(fresh.createdAtMs,now) &&
        before.copy(createdAtMs=fresh.createdAtMs)==fresh
}
