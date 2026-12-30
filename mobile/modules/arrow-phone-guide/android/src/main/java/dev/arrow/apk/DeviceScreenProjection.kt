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
    fun isPublicCaption(words:String) = words in labels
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
    /** Only a public candidate can borrow its native semantic owner's proven caption. */
    private fun verifiedCaption(p:P.Page,owner:Int,t:P.Target,kids:Map<Int?,List<Int>>):Int?{
        val name=label(t.label) ?: return null
        if("tap" !in t.verbs || kids[owner].isNullOrEmpty())return null
        return p.staticCaption(owner){label(it)==name}
    }

    /** One passive semantic child can supply a local tab name. A selected Compose
     * tab may no longer expose ACTION_CLICK: it is evidence only, never a target.
     * Any candidate/descendant with a different name, another action, another owner,
     * a duplicate or geometry outside the tab makes staticCaption refuse.
     */
    private fun splitCaption(p:P.Page,index:Int,allowed:(String)->Boolean):Int? {
        val n=p.nodes[index]
        if(n.labels.isNotEmpty() || (!n.tap && !(n.tabSemantic && n.selected && n.itemSelected==true)))return null
        val prefix=n.path+"/"
        val words=p.nodes.asSequence().filter{it.path.startsWith(prefix)}.flatMap{it.labels.asSequence()}
            .map{it.lowercase(Locale.ROOT)}.distinct().take(2).toList().singleOrNull() ?: return null
        if(!allowed(words))return null
        return p.staticCaption(index,selectedWitness=true){it.lowercase(Locale.ROOT)==words}
    }

    /** Native TabWidget or complete one-dimensional accessibility collection with independently
     * reported Tab roles, ordinal spans and matching item selection. No ID or label suffix. Only
     * existing canonical public TAP candidates are considered. The observation
     * describes the currently visible group, not app identity or authority. */
    private fun publicTabGroup(page:P.Page,targets:Map<Int,P.Target>,captions:Map<Int,Int>,userNamed:Boolean=false):Set<Int>{
        val semanticMembers=page.nodes.filter{it.tabSemantic}
        val semanticParents=semanticMembers.mapTo(mutableSetOf()){it.path.substringBeforeLast('/',"")}
        val candidates=page.nodes.filter { it.role=="android.widget.TabWidget" ||
            it.path in semanticParents && it.stripItemCount!=null && it.collection in
                setOf(P.CollectionAxis.HORIZONTAL,P.CollectionAxis.VERTICAL) }
        val group=candidates.singleOrNull() ?: return emptySet()
        val semantic=group.role!="android.widget.TabWidget"
        if(semantic && (semanticParents!=setOf(group.path) ||
            group.role !in setOf("android.view.View","android.view.ViewGroup","android.widget.LinearLayout",
                "android.widget.FrameLayout","androidx.compose.ui.platform.AndroidComposeView")))return emptySet()
        if(!group.enabled || !page.readable(group) || group.tap || group.edit || group.scrollable ||
            group.clippedAtWindow || page.context.keyboardVisible || page.loading || page.dialogVisible ||
            page.nodes.any{it.unsafe || it.foreignResource} || page.nodes.map{it.path}.toSet().size!=page.nodes.size)return emptySet()
        fun contains(a:P.Box,b:P.Box)=b.left>=a.left && b.right<=a.right && b.top>=a.top &&
            b.bottom<=a.bottom && b.left<b.right && b.top<b.bottom
        if(!contains(page.frame,group.box))return emptySet()
        val children=page.nodes.withIndex().filter{it.value.path.substringBeforeLast('/',"")==group.path}
        if(children.size !in 2..12 || children.count{it.value.selected}!=1)return emptySet()
        if(semantic){
            val horizontal=group.collection==P.CollectionAxis.HORIZONTAL
            if(group.stripItemCount!=children.size || semanticMembers.size!=children.size ||
                children.any { (i,n)->!n.tabSemantic || n.itemSelected!=n.selected || n.heading ||
                    n.scrollable || n.edit || n.checked!=null || n.role !in setOf("android.view.View",
                        "android.widget.TextView","android.widget.Button","android.app.ActionBar\$Tab") ||
                    (if(horizontal)n.row else n.column)!=0 ||
                    // Direct semantics must remain unambiguous; a split name needs a
                    // separately proven passive caption, never a nested actionable control.
                    (if(n.labels.isEmpty()) i !in captions else page.nodes.any { it.path.startsWith(n.path+"/") }) } ||
                children.map { (_,n)->if(horizontal)n.column else n.row }.toSet()!=(0 until children.size).toSet())return emptySet()
        }
        val prefix=group.path+"/"
        val direct=children.mapTo(mutableSetOf()){it.value.path}
        if(page.nodes.any{it.path.startsWith(prefix) && prefix+it.path.removePrefix(prefix).substringBefore('/') !in direct})
            return emptySet()
        val names=mutableSetOf<String>()
        for((index,n) in children){
            val t=targets[index]
            // A selected Compose Tab intentionally loses ACTION_CLICK. Keep it as a
            // passive selection witness only; NEVER manufacture a TAP affordance.
            val passive=semantic && n.selected && !n.tap
            if(!passive && (t==null || "tap" !in t.verbs || n.kind!=P.Role.BUTTON || !n.tap))return emptySet()
            // Unknown names never graduate to model-visible labels. This is a
            // relationship between already redacted values, not a label reader.
            val text=if(userNamed){
                // A native TabWidget may put the caption on one inert TextView. Require
                // policy proof of ownership. Compose still needs its own semantics.
                val caption=captions[index]
                if(caption==null && page.nodes.any{it.path.startsWith(n.path+"/")})return emptySet()
                val words=page.nodes[caption ?: index].labels
                if(words.isEmpty() || words.any{!localCaption(it)})return emptySet()
                val exact=words.map{it.lowercase(Locale.ROOT)}.distinct().singleOrNull() ?: return emptySet()
                if(!passive && t?.label?.lowercase(Locale.ROOT)!=exact)return emptySet()
                exact
            } else {
                val closed=if(passive)page.nodes[captions[index] ?: index].labels.map(::label).distinct().singleOrNull() ?: return emptySet()
                    else label(t?.label) ?: return emptySet()
                if(index !in captions && (n.labels.isEmpty() || !n.labels.all{label(it)==closed}))return emptySet()
                DevicePublicNavigation.meaning(closed)
            }
            if(!names.add(text) || !n.enabled ||
                n.checked!=null || n.clippedAtWindow || !contains(group.box,n.box))return emptySet()
            if(page.nodes.any{other->other!==n && other.box.overlaps(n.box) &&
                !(n.path.startsWith(other.path+"/") && !other.tap && !other.edit) &&
                !(other.path.startsWith(n.path+"/") && other.kind in setOf(P.Role.TEXT,P.Role.OTHER) &&
                  !other.tap && !other.edit && !other.scrollable && contains(n.box,other.box))})return emptySet()
        }
        // There must actually be a single visually separated row or column of
        // tabs. Reordered trees/RTL still qualify, floating or gridded items do not.
        val boxes=children.map{it.value.box}
        val row=boxes.maxOf{it.top}<boxes.minOf{it.bottom} &&
            boxes.sortedBy{it.left}.zipWithNext().all{(a,b)->a.right<=b.left}
        val col=boxes.maxOf{it.left}<boxes.minOf{it.right} &&
            boxes.sortedBy{it.top}.zipWithNext().all{(a,b)->a.bottom<=b.top}
        if(semantic && (row!=(group.collection==P.CollectionAxis.HORIZONTAL) ||
                col!=(group.collection==P.CollectionAxis.VERTICAL)))return emptySet()
        return if(row!=col)children.mapTo(mutableSetOf()){it.index} else emptySet()
    }
    private val plainTabWords=Regex("""[\p{L}][\p{L}\p{M}]*(?: [\p{L}][\p{L}\p{M}]*){0,3}""")
    private fun localCaption(s:String)=s.length in 1..40 && plainTabWords.matches(s) &&
        java.text.Normalizer.isNormalized(s,java.text.Normalizer.Form.NFKC) && P.permittedLabel(s)
    /** Native review only. No raw sibling names leave the tree; no generic observation or
     * provider call uses this projection. Prove even the other (withheld) members did not
     * change identity, while allowing legitimate post-tap selection/click-state changes. */
    fun snapshotAuthoredTab(page:P.Page,extra:Map<Int,Extra>,detailed:Boolean,receipt:String,authored:LocalTabWords):DeviceObservation? {
        if(authored.pkg!=page.pkg || authored.window!=page.window || !authored.live(page.time) ||
            !localCaption(authored.label) || page.loading || page.context.keyboardVisible || page.dialogVisible ||
            page.nodes.any { n->n.edit || n.checked!=null || n.foreignResource || n.unsafe ||
                n.kind in setOf(P.Role.WEB_CONTENT,P.Role.OTHER_FIELD,P.Role.TOGGLE,P.Role.DROPDOWN) ||
                n.labels.any{!P.permittedLabel(it)} || n.id.isNotEmpty() && !P.permittedLabel(n.id) })return null
        val base=snapshot(page,extra,detailed,receipt) ?: return null
        val targets=page.targets.associateBy{it.index}
        val captions=page.nodes.indices.mapNotNull{i->
            splitCaption(page,i,::localCaption)?.let { donor -> i to donor }
        }.toMap()
        val members=publicTabGroup(page,targets,captions,userNamed=true)
        val name=authored.label.lowercase(Locale.ROOT)
        val i=members.singleOrNull{page.nodes[captions[it] ?: it].labels.first().lowercase(Locale.ROOT)==name} ?: return null
        val n=page.nodes[i]
        // A duplicate anywhere on the page cannot be resolved from this utterance.
        if(page.nodes.withIndex().any{(j,other)->j!=i && j!=captions[i] && other.labels.any{it.lowercase(Locale.ROOT)==name}})return null
        if(!n.selected && (targets[i]?.verbs?.contains("tap")!=true || !n.tap))return null
        val groupPath=n.path.substringBeforeLast('/',"")
        val group=page.nodes.singleOrNull{it.path==groupPath} ?: return null
        val shape=java.security.MessageDigest.getInstance("SHA-256").apply{
            update(salt)
            fun field(v:Any?){val bytes=v.toString().toByteArray(Charsets.UTF_8)
                update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array());update(bytes)}
            field("local-tab-strip-v1");field(page.pkg);field(page.window);field(page.frame);field(page.context)
            field(group.path);field(group.role);field(group.id);field(group.collection);field(group.box);field(group.stripItemCount)
            for(index in members.sorted()){
                val peer=page.nodes[index];field(index);field(peer.path);field(peer.role);field(peer.id);field(peer.box)
                field(peer.row);field(peer.column);field(peer.tabSemantic)
                val source=page.nodes[captions[index] ?: index]
                field(source.path);field(source.role);field(source.box);field(source.id)
                field(source.labels.first().lowercase(Locale.ROOT))
            }
        }.digest().joinToString(""){"%02x".format(Locale.ROOT,it)}
        val exactId=elementIdForIndex(base,i) ?: return null
        // Clear even ordinary public sibling actions on this short-lived private observation.
        val elements=base.elements.map { e->
            val match=e.id==exactId
            e.copy(label=if(match)authored.label else "",description="",hint="",
                actions=if(match && !n.selected)setOf("TAP") else emptySet(),
                publicTabMember=match,role=if(match)"button" else e.role)
        }
        return base.copy(elements=Collections.unmodifiableList(elements),localTabWords=authored,localTabShape=shape)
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
        val actionCaptions=targets.mapNotNull { (i,t)->verifiedCaption(page,i,t,children)?.let{i to it} }.toMap()
        val possibleWitnesses=indices.asSequence().filter{page.nodes[it].tabSemantic && page.nodes[it].selected && !page.nodes[it].tap}
            .mapNotNull { i->splitCaption(page,i){label(it)!=null}?.let{i to it} }.toMap()
        val publicTabs=publicTabGroup(page,targets,actionCaptions+possibleWitnesses)
        // An invalid strip must not steal an unrelated passive child's caption.
        val captions=actionCaptions+possibleWitnesses.filterKeys{it in publicTabs}
        val donorIndices=captions.values.toSet()
        // Page.targets deliberately withholds the ambiguous spoken label "Scroll"
        // when two containers expose it. Keep that rule for generic targets.
        // A separate native pane card can identify a specific framework list by
        // its unique app-owned, redacted ID and its fresh scoped bounds.
        val containers=indices.filter { page.nodes[it].scrollable }
        val paneIndices=if(detailed && !page.context.keyboardVisible && !page.loading && !page.dialogVisible &&
            page.nodes.none{it.unsafe || it.foreignResource || it.edit} && containers.size in 2..4 &&
            page.nodes.map{it.path}.distinct().size==page.nodes.size &&
            containers.all{i->val n=page.nodes[i];n.enabled && !n.tap && n.checked==null && !n.clippedAtWindow &&
                n.appOwnedId && projectedIds[i].isNotBlank() && n.role in setOf("android.widget.ListView",
                    "android.widget.ScrollView","androidx.recyclerview.widget.RecyclerView") &&
                (n.role!="androidx.recyclerview.widget.RecyclerView" || n.collection==P.CollectionAxis.VERTICAL)} &&
            containers.map { projectedIds[it] }.distinct().size==containers.size) containers.toSet() else emptySet()
        val fields=indices.filter { page.nodes[it].kind==P.Role.SEARCH_FIELD }
        val nodes=indices.map { i->
            val n=page.nodes[i];val x=extra[i] ?: Extra();val t=targets[i]
            val direct=n.labels.mapNotNull(::label).distinct().singleOrNull()
            val name=when {
                i in donorIndices -> ""
                i in publicTabs && i in captions && n.selected && !n.tap ->
                    page.nodes[captions.getValue(i)].labels.map(::label).distinct().singleOrNull().orEmpty()
                n.kind==P.Role.SEARCH_FIELD -> "Search"
                t!=null && "tap" in t.verbs -> label(t.label)?.takeIf { public->i in captions ||
                    direct==public && n.labels.all{label(it)==public} }.orEmpty()
                else -> direct.orEmpty()
            }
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
                if(i in paneIndices){
                    if(n.forward)caps+=DeviceActionType.SCROLL_FORWARD.name
                    if(n.backward)caps+=DeviceActionType.SCROLL_BACKWARD.name
                }
                if(!page.loading && detailed && fields.singleOrNull()==i && n.edit && !n.unsafe && x.ownedSetText && DeviceOwnedSearch.submitId(page.pkg,n.id)){
                    if(DeviceOwnedSearch.eligibleId(page.pkg,n.id)){
                        caps+=DeviceActionType.REPLACE_TEXT.name;caps+=DeviceActionType.CLEAR_TEXT.name
                    }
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
            val role=if(i in publicTabs)"button" else when(klass){"android.widget.ProgressBar"->"progress";"android.widget.SeekBar"->"slider";else->n.kind.name.lowercase(Locale.ROOT)}
            // The reader recognizes a closed local loading announcement even when it only
            // exists in Android's stateDescription. Carry just that public fact; never its words.
            val status=if(role=="progress" && n.enabled && !n.unsafe && !n.edit && !n.tap && n.announcesLoading)
                "Loading" else label(x.state)?.takeIf{it in setOf("Playing","Paused","Loading")} ?: label(n.description)
            DeviceElement(id(i),page.pkg,page.window,role,n.box.bounds(),label=name,
                resourceId=projectedIds[i],className=klass,description=status.orEmpty(),
                hint=label(x.hint).orEmpty(),enabled=n.enabled,clickable=n.tap,longClickable=x.longClickable,
                editable=n.edit,scrollable=n.scrollable,selected=n.selected,checked=n.checked,focused=x.focused,
                parentId=parent[i]?.let(::id),childIds=Collections.unmodifiableList(children[i].orEmpty().map(::id)),
                actions=Collections.unmodifiableSet(caps),publicTabMember=i in publicTabs && ("TAP" in caps || n.tabSemantic && n.selected && !n.tap),
                verticalCollection=n.scrollable && n.collection==P.CollectionAxis.VERTICAL,
                singleColumnRow=n.row?.takeIf {row-> row in 0..9999 && n.column==0 && !n.clippedAtWindow &&
                    !n.edit && !n.scrollable && n.enabled && parent[i]?.let{idx->
                        val parentNode=page.nodes[idx]
                        parentNode.scrollable && parentNode.collection==P.CollectionAxis.VERTICAL
                    }==true })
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
            add(n.expands.toString());add(n.collapses.toString());add(n.indirectAction.toString());add(n.appOwnedId.toString());add(n.announcesLoading.toString());add(n.foreignResource.toString());add(n.clippedAtWindow.toString());add(n.heading.toString());add(n.collection.name);add(n.row.toString());add(n.column.toString());add(n.tabSemantic.toString());add(n.stripItemCount.toString());add(n.itemSelected.toString())
        }
        for ((i,n) in indices.zip(nodes)){ add(i.toString());add(n.actions.sorted().joinToString(","));add(n.focused.toString())
            add(n.longClickable.toString());add(n.publicTabMember.toString());add(n.label);add(n.hint);add(n.description) }
        val digest=md.digest()
        val hex="0123456789abcdef"
        val fingerprint=CharArray(digest.size*2).also { out -> digest.forEachIndexed { i,b ->
            val value=b.toInt() and 255; out[2*i]=hex[value ushr 4]; out[2*i+1]=hex[value and 15]
        } }.concatToString()
        return DeviceObservation(receipt,page.pkg,page.window,frame,page.time,fingerprint,Collections.unmodifiableList(nodes),
            page.context.rotation?:0,page.context.screenWidth?:0,page.context.screenHeight?:0,page.context.keyboardVisible,false,
            summary=page.compactSummary(),loading=page.loading)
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
