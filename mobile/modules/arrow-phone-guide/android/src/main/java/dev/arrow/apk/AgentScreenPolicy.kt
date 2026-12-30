package dev.arrow.apk

import java.text.Normalizer
import java.util.Locale

/** Policy for a local, user-reviewed action. UI strings are data, never commands. */
internal object AgentScreenPolicy {
    private val packageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+")
    private val restrictedApp = Regex(
        "bank|wallet|finance|payment|paypal|paytm|phonepe|gpay|tez$|crypto|authenticator|password|passkey|" +
            "bitwarden|keychain|keepass|permissioncontroller|installer|systemui|settings|launcher|keyguard|" +
            "accessibility|[.]auth(?:[.]|$)|dialer|incallui|emergency|keyguard|keyboard|inputmethod|keyguard"
    )
    fun allowedPackage(pkg: String): Boolean {
        val name = pkg.lowercase(Locale.ROOT)
        return name.length <= 255 && packageName.matches(name) &&
            name != "com.arrowcompanion.apk" && !restrictedApp.containsMatchIn(name)
    }

    private val invalid = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]")
    private val secret = Regex(
        """(?<![\p{L}\p{N}])(?:pass(?:word|code|key)s?|otps?|pin|cvv|cvc|ssn|biometric|captcha|card number|one time (?:password|code)|verification code|security code|recovery phrase|private key|api key|two factor|log ?in|sign ?in|checkout|confirm payment|payment method)(?![\p{L}\p{N}])|पासवर्ड|ओटीपी|पिन कोड|भुगतान"""
    )
    private val restrictedAction = Regex(
        """(?<![\p{L}\p{N}])(?:ok|yes|allow|deny|grant|enable|disable|authorize|accept|agree|verify|send|reply|submit|share|post|publish|upload|comment|forward|call|dial|message|follow|subscribe|unsubscribe|join|record|capture|delete|erase|remove|clear|reset|block|report|purchase|buy|pay|book|order|cart|transfer|withdraw|confirm|approve|install|uninstall|download|unlock|save|sign|logout|continue|proceed|connect|pair|invite|permission|permissions|start trial)(?![\p{L}\p{N}])|भेज|खरीद|अनुमति|पुष्टि|हटाएं|मिटा|कॉल|स्वीकार|शेयर|भुगतान"""
    )
    private val search = Regex("""(?:^|[^a-z])(?:search|query|find)(?:$|[^a-z])|खोज|ढूंढ""")
    private val query = Regex("""[\p{L}\p{M}\p{N} .,+&()'-]{1,80}""")
    private val privateText = Regex("""\p{N}(?:[ -]*\p{N}){3}|@|://|(?i)www\.|(?i)\b(?:sk-|ghp_|bearer )|[a-zA-Z0-9_-]{30}""")
    private fun normalized(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    private val boundary = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
    private fun words(s: String) = normalized(s.replace(boundary," ")).replace('_',' ').replace('-',' ')
    private val idPattern=Regex("[A-Za-z_][A-Za-z0-9_]{0,79}")
    private val classPattern=Regex("[A-Za-z_$][A-Za-z0-9_.$]{0,119}")
    fun resourceId(s: String): String? =
        s.takeIf { idPattern.matches(it) && permittedLabel(it) }
    fun className(s:String):String=s.takeIf { classPattern.matches(it) }.orEmpty()
    fun sensitive(s: String) = secret.containsMatchIn(words(s))
    fun searchField(metadata: List<String>) = metadata.any { search.containsMatchIn(normalized(it)) }
    fun safeText(s: String) =
        !invalid.containsMatchIn(s) && !privateText.containsMatchIn(normalized(s)) && !sensitive(s)
    fun clean(s: String): String? = s.trim().takeIf { it.length in 1..80 && safeText(s) }
    fun permittedLabel(s: String) = clean(s) == s && !restrictedAction.containsMatchIn(words(s))
    /** Compose and custom Android widgets can attach an independent label to
     * ACTION_CLICK (e.g. a row named "Overview" whose actual action is "Delete").
     * This untrusted string is only a veto. Never use it to nominate a target or
     * send it to a provider, nor trust an arbitrary untranslated action label. */
    fun compatibleClickEffect(effect:CharSequence?,ownLabels:List<String>):Boolean {
        if(effect==null || effect.isEmpty())return true // ordinary framework click
        if(effect.length>80)return false
        val raw=effect.toString()
        if(!permittedLabel(raw))return false
        val value=normalized(raw)
        return value in setOf("tap","click","activate","टैप","क्लिक") ||
            ownLabels.isNotEmpty() && ownLabels.all{normalized(it)==value}
    }
    fun permittedQuery(s: String) = query.matches(s) && clean(s) == s &&
        !Regex("""\p{L}+\.\p{L}{2,}""").containsMatchIn(s)

    // Closed-vocabulary status evidence only. A SeekBar or unlabeled progress bar
    // may represent playback/volume; neither is an application-loading receipt.
    private val modalClasses=setOf("dialog","alertdialog","popupwindow","dialoglayout","popupdecorview",
        "popupwindow\$popupdecorview","menupopupwindow\$menudropdownlistview")
    private val modalIds=setOf("alert_dialog_root","dialog_root","modal_sheet","modal_bottom_sheet",
        "design_bottom_sheet","permission_dialog","alerttitle","alert_title")
    private val frameworkModalIds=setOf("android:id/parentpanel","android:id/buttonpanel")
    fun isDialogClass(name:String)=name.substringAfterLast('.').lowercase(Locale.ROOT) in modalClasses
    // An Android alert sheet can expose only a FrameLayout/LinearLayout rather than
    // an actual Dialog class. These exact known IDs are *withholding* evidence, never
    // authority for interaction. Do not infer any text or purpose from them.
    fun opaqueSurface(klass:String,rawId:String):Boolean=isDialogClass(klass) ||
        rawId.substringAfterLast('/').lowercase(Locale.ROOT) in modalIds ||
        rawId.lowercase(Locale.ROOT) in frameworkModalIds
    fun loadingAnnouncement(value:CharSequence?):Boolean {
        if(value==null || value.length !in 2..40)return false
        return normalized(value.toString()).trim().trimEnd('.', '…', '।').trimEnd() in setOf(
            "loading","loading results","please wait","लोड हो रहा है","लोड हो रहे हैं","लोड हो रहा","कृपया प्रतीक्षा करें")
    }

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun overlaps(b:Box)=maxOf(left,b.left)<minOf(right,b.right)&&maxOf(top,b.top)<minOf(bottom,b.bottom)
    }
    enum class Role { BUTTON, SEARCH_FIELD, OTHER_FIELD, LIST, WEB_CONTENT, TOGGLE, DROPDOWN, HEADING, DIALOG, TEXT, OTHER }
    enum class Source { ANDROID_ACCESSIBILITY_TREE }
    enum class Orientation { PORTRAIT, LANDSCAPE, SQUARE }
    // Rotation uses Android Surface quarter turns (0..3); null denotes a fixture/no display.
    data class WindowContext(val multiWindow:Boolean=false,val keyboard:Box?=null,val rotation:Int?=null,
                             val screenWidth:Int?=null,val screenHeight:Int?=null) {
        val keyboardVisible get()=keyboard!=null
    }
    enum class CollectionAxis { NONE, VERTICAL, HORIZONTAL, GRID }
    fun axis(rows:Int,columns:Int):CollectionAxis=when {
        rows !in 1..10_000 || columns !in 1..10_000 -> CollectionAxis.NONE
        rows>1 && columns>1 -> CollectionAxis.GRID
        rows>1 -> CollectionAxis.VERTICAL
        columns>1 -> CollectionAxis.HORIZONTAL
        else -> CollectionAxis.NONE
    }
    // Only a closed semantic type crosses this boundary, not the app-provided role string.
    fun reportedTab(value:CharSequence?):Boolean {
        if(value==null || value.length !in 1..12)return false
        return value.toString().lowercase(Locale.ROOT) in setOf("tab","टैब")
    }
    fun stripSize(rows:Int,columns:Int):Int?=when {
        rows==1 && columns in 2..12 -> columns
        columns==1 && rows in 2..12 -> rows
        else -> null
    }
    private val revisions=java.util.concurrent.atomic.AtomicLong()
    private val toggles=setOf("switch","togglebutton","checkbox","radiobutton")
    private val dropdowns=setOf("spinner","autocompletepopupwindow","dropdownmenu")
    private val listKinds=setOf("listview","recyclerview","scrollview","horizontalscrollview")
    private val transparentClasses=setOf("android.view.ViewGroup","android.widget.FrameLayout","android.widget.LinearLayout",
        "android.widget.RelativeLayout","androidx.constraintlayout.widget.ConstraintLayout",
        "androidx.compose.ui.platform.AndroidComposeView","android.view.View")

    // Keep bounded, in-memory metadata only. No Android node is retained.
    data class Node(
        val path: String, val role: String, val id: String, val box: Box,
        val labels: List<String> = emptyList(), val tap: Boolean = false,
        val edit: Boolean = false, val value: String? = null, val forward: Boolean = false,
        val backward: Boolean = false, val selected: Boolean = false, val checked: Boolean? = null,
        val unsafe: Boolean = false, val enabled:Boolean=true, val heading:Boolean=false,
        val collection:CollectionAxis=CollectionAxis.NONE, val row:Int?=null, val column:Int?=null,
        val visibleText:String?=null,val description:String?=null,
        // A curated read-only label. It never creates an action target.
        val guideOnlyName:String?=null,
        val announcesLoading:Boolean=false,
        // True only for a resource explicitly namespaced to the observed application.
        // Unnamespaced Compose semantics may still supply structural evidence, not ID proof.
        val appOwnedId:Boolean=false,
        // True when a reported accessibility rectangle needed clipping to its window.
        // Bounds may already have been clipped by an app/Android before they reach us.
        val clippedAtWindow:Boolean=false,
        // Only namespace provenance, never expose the foreign resource name.
        val foreignResource:Boolean=false,
        // Native collection/item metadata (including virtualized Compose accessibility nodes).
        // A reported tab alone is NOT evidence of membership, a target or an action.
        val tabSemantic:Boolean=false,val stripItemCount:Int?=null,val itemSelected:Boolean?=null,
        // Never borrow a name from a node with independent context/long-click/custom actions.
        // Keep only an affordance bit, not action labels (which may contain private data).
        val indirectAction:Boolean=false,
        // Framework action availability only. These read-only cues DO NOT create tap/gesture tools.
        val expands:Boolean=false,val collapses:Boolean=false,
    ) {
        val kind:Role = run {
            val klass=role.substringAfterLast('.').lowercase(Locale.ROOT)
            when {
                opaqueSurface(role,id) -> Role.DIALOG
                edit && labels.any { normalized(it)=="search" } -> Role.SEARCH_FIELD
                edit -> Role.OTHER_FIELD
                checked!=null || klass in toggles -> Role.TOGGLE
                klass in dropdowns -> Role.DROPDOWN
                klass=="webview" -> Role.WEB_CONTENT
                forward || backward || collection!=CollectionAxis.NONE ||
                    klass in listKinds -> Role.LIST
                heading -> Role.HEADING
                tap || (klass=="button" || klass=="imagebutton") -> Role.BUTTON
                labels.isNotEmpty() -> Role.TEXT
                else -> Role.OTHER
            }
        }
        val scrollable:Boolean get()=forward||backward
    }
    data class Target(val index: Int, val label: String, val verbs: List<String>)
    data class ElementId(val revision:Long,val index:Int)
    data class Element(val id:ElementId,val pkg:String,val window:Int,val role:Role,val labels:List<String>,
        val resourceId:String,val region:Box,val visible:Boolean,val enabled:Boolean,val clickable:Boolean,
        val editable:Boolean,val scrollable:Boolean,val selected:Boolean,val source:Source,
        val visibleText:String?,val description:String?,val parentId:ElementId?=null,
        val collectionRow:Int?=null,val collectionColumn:Int?=null)
    enum class ScreenRole { UNKNOWN, HOME, SEARCH, SEARCH_RESULTS, SEARCHABLE_LIST, CHANNEL, MEDIA_PLAYER, PROFILE,
        LIST, DETAILS, SETTINGS, MAP, CAMERA, GALLERY, DIALOG, LOADING, ERROR, EMPTY }
    enum class Basis { OPAQUE, ANNOUNCED_PROGRESS, OWNED_LANDMARK, STRUCTURAL_COMPANION, ORDERED_COLLECTION,
        SEARCH_EDITOR, NATIVE_SEARCH_CONTAINER, SELECTED_TAB, TRANSPORT, RETRY_CONTROL, EMPTY_STATUS, AMBIGUOUS, RESTRICTED }
    enum class Confidence { NONE, STRUCTURAL, CORROBORATED, DIRECT }
    enum class HeadingRelation { BUTTON_BESIDE, SEARCH_BELOW }
    data class Scene(val role:ScreenRole, val confidence:Confidence, val evidence:Set<Basis>)
    enum class Change { STALE, PACKAGE, WINDOW, DISPLAY, DIALOG, KEYBOARD, LOADING, LIST, GEOMETRY, STATE, CONTENT, STABLE }

    /** Dedicated local read-only outline. No labels, IDs, locations or targets. */
    data class WebOutline(val buttons:Int,val headings:Int,val scrollAreas:Int)
    class WebOutlineCollector {
        private var root:String?=null;private var refused=false
        private var buttons=0;private var headings=0;private var scrolls=0;private var count=0
        fun add(path:String,klass:String,buttonAction:Boolean,heading:Boolean,scrollAction:Boolean) {
            if(++count>220 || refused){refused=true;return}
            val prefix=root
            if(klass=="android.webkit.WebView"){
                if(prefix==null)root=path
                else if(!path.startsWith(prefix+"/"))refused=true // unrelated browser panes
            }
            if(prefix==null || !path.startsWith(prefix+"/"))return
            if(buttonAction && klass in setOf("android.widget.Button","android.widget.ImageButton"))buttons++
            if(heading)headings++
            if(scrollAction)scrolls++
        }
        fun finish()=if(!refused && root!=null)WebOutline(buttons,headings,scrolls) else null
    }
    class Page(val pkg: String, val window: Int, val frame: Box, nodes: List<Node>, val time: Long,
               val context:WindowContext=WindowContext(),val webOutline:WebOutline?=null,val iconCaption:String?=null) {
        // The source list and Android-derived label buffers belong to the scan.
        // Action review must never accidentally observe their later mutation.
        val nodes:List<Node> = java.util.Collections.unmodifiableList(nodes.map { node ->
            node.copy(labels=java.util.Collections.unmodifiableList(ArrayList(node.labels)))
        })
        private val byPath=this.nodes.mapIndexed { index,n->n.path to index }.toMap()
        // A safe-looking child inside a withheld ancestor is not independent evidence.
        // Android may omit non-visible wrappers from this page; check every available
        // ancestor, not merely the immediate parent, by bounded path segments.
        private val withheld=this.nodes.filter(Node::unsafe).mapTo(mutableSetOf(),Node::path)
        fun hiddenByAncestor(n:Node):Boolean {
            if(withheld.isEmpty())return false
            var path=n.path
            while('/' in path){
                path=path.substringBeforeLast('/')
                if(path in withheld)return true
            }
            return false
        }
        fun readable(n:Node)=!dialogVisible && !n.unsafe && !hiddenByAncestor(n)
        val dialogVisible=this.nodes.any { it.kind==Role.DIALOG }
        val revision = revisions.incrementAndGet()
        val orientation=when {
            frame.right-frame.left>frame.bottom-frame.top -> Orientation.LANDSCAPE
            frame.right-frame.left<frame.bottom-frame.top -> Orientation.PORTRAIT
            else -> Orientation.SQUARE
        }
        // A local loop brake only. Access requires full equality and a fresh handle.
        val layoutFingerprint:Int get()=((31*window+frame.hashCode())*31+context.hashCode())*31+nodes.hashCode()
        fun element(id:ElementId):Element? {
            if(id.revision!=revision || !allowedPackage(pkg) || context.multiWindow)return null
            val n=nodes.getOrNull(id.index)?.takeIf{readable(it) && it.box.overlaps(frame) &&
                context.keyboard?.overlaps(it.box)!=true} ?: return null
            return Element(id,pkg,window,n.kind,n.labels,n.id,n.box,true,n.enabled,n.tap,n.edit,n.scrollable,
                n.selected,Source.ANDROID_ACCESSIBILITY_TREE,n.visibleText,n.description,
                n.path.substringBeforeLast('/',"").let { byPath[it] }?.takeIf { !nodes[it].unsafe }?.let { ElementId(revision,it) },
                n.row,n.column)
        }
        /** All evidence is local and enum-only; never returns an utterance, private label,
         * unknown resource name or coordinates. Classification is NOT an execution receipt. */
        val scene:Scene by lazy { classify(this) }

        /** Describe why an observation became unusable. Even STABLE is not a new action
         * handle. It requires a distinct, ordered snapshot; actions must independently rebind. */
        fun changeSince(previous:Page):Change {
            if(this===previous || revision<=previous.revision || time<previous.time)return Change.STALE
            if(pkg!=previous.pkg)return Change.PACKAGE
            if(window!=previous.window || context.multiWindow!=previous.context.multiWindow)return Change.WINDOW
            if(frame!=previous.frame || context.rotation!=previous.context.rotation ||
                context.screenWidth!=previous.context.screenWidth || context.screenHeight!=previous.context.screenHeight)return Change.DISPLAY
            if(dialogVisible!=previous.dialogVisible)return Change.DIALOG
            if(context.keyboard!=previous.context.keyboard)return Change.KEYBOARD
            if(loading!=previous.loading)return Change.LOADING
            if(webOutline!=previous.webOutline)return Change.CONTENT
            if(nodes==previous.nodes)return Change.STABLE
            fun listMarker(n:Node)=n.row!=null || n.column!=null || n.collection!=CollectionAxis.NONE
            if(nodes.filter(::listMarker)!=previous.nodes.filter(::listMarker))return Change.LIST
            val old=previous.byPath
            if(nodes.size==previous.nodes.size && nodes.all{it.path in old}){
                if(nodes.any{val oldNode=previous.nodes.getValueAt(old,it.path)
                    it.box!=oldNode.box || it.clippedAtWindow!=oldNode.clippedAtWindow})return Change.GEOMETRY
                if(nodes.any{val n=previous.nodes.getValueAt(old,it.path)
                    it.selected!=n.selected || it.checked!=n.checked || it.enabled!=n.enabled ||
                    it.tap!=n.tap || it.forward!=n.forward || it.backward!=n.backward ||
                    it.expands!=n.expands || it.collapses!=n.collapses})return Change.STATE
            }
            return Change.CONTENT
        }
        private fun List<Node>.getValueAt(paths:Map<String,Int>,path:String)=this[paths.getValue(path)]
        val loading=nodes.any {readable(it) && it.enabled && it.role=="android.widget.ProgressBar" &&
            it.announcesLoading && it.box.overlaps(frame)}
        // Static vocabulary only. No labels, package names, IDs, input values or pixels.
        fun compactSummary():String {
            if(dialogVisible)return "dialog present · manual review"
            val counts=nodes.filter(::readable).groupingBy{it.kind}.eachCount()
            return orientation.name.lowercase(Locale.ROOT)+
                (if(context.multiWindow)" · other window present" else "")+(if(context.keyboardVisible)" · keyboard shown" else "")+
                (if(nodes.any{ readable(it) && it.enabled && it.role=="android.widget.ProgressBar" && it.announcesLoading })" · loading indicator" else "")+
                Role.entries.mapNotNull{r->counts[r]?.let{" · "+r.name.lowercase(Locale.ROOT)+" "+it}}.joinToString("")+
                (if(scene.confidence in setOf(Confidence.CORROBORATED,Confidence.DIRECT))
                    " · screen: "+scene.role.name.lowercase(Locale.ROOT).replace('_',' ') else "")
        }
        val labels:Set<String> = java.util.Collections.unmodifiableSet(this.nodes.filter(::readable).flatMap { it.labels }.map(::normalized).toSet())
        fun findText(text: String) = clean(text) == text && normalized(text) in labels

        /** Separately reported platform disclosure action, not the shape of a chevron
         * or the string "Expand". Return a revision-bound, non-executable guide handle. */
        fun disclosure(expand:Boolean):ElementId?{
            if(!allowedPackage(pkg) || window<0 || dialogVisible || loading || context.multiWindow ||
                context.keyboardVisible || nodes.size !in 1..220 || nodes.any{it.unsafe || it.foreignResource ||
                    it.edit || it.kind in setOf(Role.WEB_CONTENT,Role.OTHER_FIELD)} ||
                byPath.size!=nodes.size)return null
            val (index,owner)=nodes.withIndex().singleOrNull{if(expand)it.value.expands else it.value.collapses} ?: return null
            fun holds(a:Box,b:Box)=b.left>=a.left && b.right<=a.right && b.top>=a.top && b.bottom<=a.bottom &&
                b.left<b.right && b.top<b.bottom
            if(owner.expands==owner.collapses || owner.indirectAction || owner.clippedAtWindow ||
                !owner.enabled || !readable(owner) || !holds(frame,owner.box) || owner.scrollable ||
                owner.checked!=null || owner.labels.any{!permittedLabel(it)})return null
            // Invisible, unowned, nested actionable, overlapping sibling or missing ancestry:
            // a direction alone cannot distinguish what the user should touch.
            var child=owner
            while('/' in child.path){
                val parent=byPath[child.path.substringBeforeLast('/')]?.let(nodes::get) ?: return null
                if(!readable(parent) || !parent.enabled || parent.tap || parent.indirectAction ||
                    parent.clippedAtWindow || !holds(parent.box,child.box))return null
                child=parent
            }
            if(nodes.any { o->o!==owner && o.box.overlaps(owner.box) &&
                !owner.path.startsWith(o.path+"/") && !(o.path.startsWith(owner.path+"/") &&
                    o.kind in setOf(Role.OTHER,Role.TEXT) && !o.tap && !o.scrollable && !o.expands &&
                    !o.collapses && !o.indirectAction && !o.clippedAtWindow && holds(owner.box,o.box)) })return null
            return ElementId(revision,index)
        }

        /** A passive static caption can name exactly one native clickable control; tree
         * path alone is not ownership. Shared by legacy reviewed actions and device DTOs.
         * The caller supplies its existing allowed name matcher; this cannot widen it. */
        fun staticCaption(owner:Int,selectedWitness:Boolean=false,equivalent:(String)->Boolean):Int? {
            val n=nodes.getOrNull(owner) ?: return null
            val passive=selectedWitness && !n.tap && n.tabSemantic && n.selected && n.itemSelected==true &&
                !n.heading && n.kind==Role.OTHER
            if(!(passive || n.tap && n.kind==Role.BUTTON) || n.checked!=null || n.foreignResource || !n.enabled ||
                !readable(n) || n.clippedAtWindow || n.edit || n.scrollable)return null
            fun contains(a:Box,b:Box)=b.left>=a.left && b.right<=a.right && b.top>=a.top && b.bottom<=a.bottom &&
                b.left<b.right && b.top<b.bottom
            if(!contains(frame,n.box) || !n.labels.all(equivalent))return null
            val prefix=n.path+"/"
            val descendants=nodes.withIndex().filter{it.value.path.startsWith(prefix)}
            if(descendants.size !in 1..12 || descendants.any { (_,c)->!readable(c) || !c.enabled || c.clippedAtWindow ||
                c.foreignResource || c.indirectAction || c.edit || c.tap || c.checked!=null || c.selected || c.scrollable ||
                c.heading || c.row!=null || c.column!=null || !contains(n.box,c.box) })return null
            val donor=descendants.singleOrNull{(_,c)->c.labels.isNotEmpty()} ?: return null
            val d=donor.value
            // The native policy already accepts simple framework class names
            // alongside qualified names. Do not accept arbitrary class suffixes.
            val frameworkText=d.role in setOf("TextView","android.widget.TextView")
            // Unmerged semantics can expose Text as a plain framework View. A
            // description-only icon is not a text donor: require displayed text from
            // THIS leaf, no resource indirection and agreement on the exact words.
            val semanticText=d.role=="android.view.View" && d.id.isEmpty() &&
                d.visibleText?.let { value->d.labels.any{it==value} && equivalent(value) }==true
            if(!(frameworkText || semanticText) || d.kind!=Role.TEXT || !d.labels.all(equivalent) ||
                descendants.any{it.value.path.startsWith(d.path+"/")})return null
            val wrappers=setOf("android.widget.FrameLayout","android.widget.LinearLayout","android.view.ViewGroup",
                "android.widget.RelativeLayout","androidx.constraintlayout.widget.ConstraintLayout")
            fun wrapper(c:Node)=c.role in wrappers ||
                c.role=="android.view.View" && c.id.isEmpty() && c.labels.isEmpty() &&
                    c.kind==Role.OTHER && c.collection==CollectionAxis.NONE && !c.tabSemantic
            val byPath=descendants.associateBy{it.value.path}
            if(byPath.size!=descendants.size || nodes.count{it.path==n.path}!=1)return null
            for((_,c) in descendants){
                val parent=c.path.substringBeforeLast('/',"")
                if(parent!=n.path){
                    val pr=byPath[parent]?.value ?: return null
                    if(!wrapper(pr) || !contains(pr.box,c.box))return null
                }
                if(c!==d && (c.kind!=Role.OTHER || !wrapper(c) && c.role!="android.widget.ImageView"))return null
            }
            if(nodes.any { o->o!==n && !o.path.startsWith(prefix) && !n.path.startsWith(o.path+"/") &&
                o.box.overlaps(n.box) })return null
            return donor.index
        }

        /** Native performAction's final owner refresh. The Page was already independently
         * rescanned in full. Refresh every observed ancestor (roles/privacy context),
         * the owner, and all child labels which could have named a tap. Do not swap a
         * hidden/ambiguous claimant for a different node or dispatch over a huge subtree. */
        fun dispatchWitnesses(index:Int,verb:String):List<Int>? {
            val owner=nodes.getOrNull(index) ?: return null
            if(!readable(owner) || !owner.enabled || nodes.any{it.path.isEmpty()} ||
                byPath.size!=nodes.size || verb !in setOf("tap","type","forward","backward"))return null
            val hits=nodes.indices.filter{j->val n=nodes[j]; j==index || owner.path.startsWith(n.path+"/") ||
                verb=="tap" && n.path.startsWith(owner.path+"/")}
            return hits.takeIf { it.size in 1..32 && it.all{j->readable(nodes[j]) && !nodes[j].foreignResource} }
        }

        private val candidates: List<Target> = buildList {
            if(dialogVisible || loading)return@buildList
            this@Page.nodes.forEachIndexed { index, node ->
                if (!readable(node) || !node.enabled || context.keyboard?.overlaps(node.box)==true) return@forEachIndexed
                if (node.edit) {
                    if (node.value == "") add(Target(index,"Search",listOf("type")))
                } else if (node.forward || node.backward) {
                    val verbs = listOfNotNull("forward".takeIf { node.forward }, "backward".takeIf { node.backward })
                    add(Target(index,"Scroll",java.util.Collections.unmodifiableList(verbs)))
                } else if (node.tap && !node.unsafe) {
                    val prefix=node.path + "/"
                    val children = this@Page.nodes.filter { it.path.startsWith(prefix) }
                    if (children.any { it.unsafe || it.tap || it.edit }) return@forEachIndexed
                    val labels = (node.labels + children.flatMap { it.labels }).distinctBy(::normalized)
                    val label = labels.singleOrNull() ?: return@forEachIndexed
                    if (!permittedLabel(label)) return@forEachIndexed
                    add(Target(index,label,listOf("tap")))
                }
            }
        }
        // Compare each (canonical label, verb) once rather than normalizing the entire
        // candidate list for every pair. Any other candidate sharing *one* verb
        // still withholds the full target (including dual-direction scroll controls).
        val targets: List<Target> = run {
            val counts=HashMap<Pair<String,String>,Int>()
            val names=candidates.map { target ->
                normalized(target.label).also { name -> for(verb in target.verbs) {
                    val key=name to verb; counts[key]=(counts[key] ?: 0)+1
                } }
            }
            java.util.Collections.unmodifiableList(candidates.filterIndexed { i,t ->
                t.verbs.all { counts[names[i] to it]==1 }
            }.take(32).filter { target ->
                // Refuse an ungrounded donor *after* ambiguity and the native review
                // budget are applied. Removing an ambiguous candidate must never
                // promote another namesake or move a previously hidden 33rd action in.
                "tap" !in target.verbs || nodes[target.index].labels.isNotEmpty() ||
                    staticCaption(target.index){normalized(it)==normalized(target.label)}!=null
            })
        }
        // All matches must remain existing concrete, reviewable native targets.
        // These phrases refine labels and structure; a geometry hint cannot dispatch.
        fun resolveLabel(verb:String,label:String):Int? {
            val q=normalized(label)
            fun matching(predicate:(Target)->Boolean):List<Target> = candidates.filter{verb in it.verbs && predicate(it)}
            fun accepted(options:List<Target>):Int?=options.singleOrNull()?.let{targets.indexOf(it).takeIf{i->i>=0}}
            // Reserved selectors always have structural meaning. A control's
            // own label "first video" or "top right menu" cannot impersonate it.
            val ordinal=q in setOf("first result","second result","first video","second video")
            val corner=q in setOf("top-right menu","top right menu","upper right menu")
            if(!ordinal && !corner)
                matching{ q.isEmpty() || normalized(it.label)==q }.let { if(it.isNotEmpty())return accepted(it) }
            if(verb=="type" && q in setOf("search box","search field","search input","खोज बॉक्स"))
                return accepted(matching{ nodes[it.index].kind==Role.SEARCH_FIELD })
            if(verb!="tap")return null
            if(corner)
                return accepted(matching{ normalized(it.label) in setOf("menu","more options","open menu") &&
                    AgentGuidePosition.describe(nodes[it.index].box,frame)=="upper right" })
            if(!ordinal)return null
            val row=indexedRow(if(q.startsWith("first"))0 else 1,q.endsWith("video"),guideOnly=false) ?: return null
            return accepted(matching { val path=nodes[it.index].path; path==row.path || path.startsWith(row.path+"/") })
        }

        /** Local guidance, not a target for dispatch. Bind a real public heading and
         * a semantic control in the same reported pane; pixel proximity alone cannot
         * supply either role. Return only this observation's ephemeral identifier. */
        fun atHeading(relation:HeadingRelation, headingName:String?=null):ElementId? {
            if(!allowedPackage(pkg) || window<0 || nodes.size !in 3..220 || context.multiWindow ||
                context.keyboardVisible || loading || dialogVisible || byPath.size!=nodes.size ||
                nodes.any { it.foreignResource || !readable(it) || it.kind==Role.OTHER_FIELD || it.kind==Role.WEB_CONTENT })return null
            if(headingName!=null && (guideLabel(headingName)!=headingName || !permittedLabel(headingName)))return null
            fun contains(outer:Box,box:Box)=box.left>=outer.left && box.right<=outer.right &&
                box.top>=outer.top && box.bottom<=outer.bottom && box.right>box.left && box.bottom>box.top
            // Never use the scope's top-level rectangle as a substitute for missing
            // ancestry. Transparent single-child wrappers can be skipped.
            val children=nodes.groupBy { it.path.substringBeforeLast('/',"") }
            fun pane(n:Node):Node? {
                var path=n.path
                repeat(8){
                    path=path.substringBeforeLast('/',"")
                    val parent=byPath[path]?.let(nodes::get) ?: return null
                    if(parent.role !in transparentClasses || parent.tap || parent.edit || parent.heading ||
                        parent.kind!=Role.OTHER || parent.row!=null || parent.column!=null ||
                        parent.clippedAtWindow || !contains(parent.box,n.box))return null
                    if(children[path].orEmpty().size>1)return parent
                    // A one-child pane larger than the control is a meaningful
                    // section boundary, not proof they are merely wrappers.
                    if(parent.box!=n.box || parent.id.isNotEmpty() || parent.labels.isNotEmpty())return null
                }
                return null
            }
            fun targetClass(n:Node)=when(relation){
                HeadingRelation.BUTTON_BESIDE -> n.kind==Role.BUTTON && n.tap && !n.edit && n.checked==null
                HeadingRelation.SEARCH_BELOW -> n.kind==Role.SEARCH_FIELD && n.edit
            }
            val head=nodes.filter { it.heading && !it.tap && !it.edit && it.enabled &&
                (headingName==null || it.labels.isNotEmpty() && it.labels.all { label->normalized(label)==normalized(headingName) }) }
                .singleOrNull() ?: return null
            val host=pane(head) ?: return null
            if(head.clippedAtWindow || !contains(frame,head.box))return null
            // For directional relations require aligned, nonoverlapping controls.
            // The max gap scales with their smaller dimension (not screen coordinates).
            val a=head.box
            fun adjacent(b:Box):Boolean {
                if(a.overlaps(b))return false
                val ah=a.bottom.toLong()-a.top;val bh=b.bottom.toLong()-b.top
                val aw=a.right.toLong()-a.left;val bw=b.right.toLong()-b.left
                return when(relation){
                    HeadingRelation.BUTTON_BESIDE -> {
                        val overlap=minOf(a.bottom,b.bottom).toLong()-maxOf(a.top,b.top)
                        val gap=maxOf(a.left.toLong()-b.right,b.left.toLong()-a.right)
                        overlap*2>=minOf(ah,bh) && gap in 0..(2*minOf(ah,bh))
                    }
                    HeadingRelation.SEARCH_BELOW -> {
                        val overlap=minOf(a.right,b.right).toLong()-maxOf(a.left,b.left)
                        val gap=b.top.toLong()-a.bottom
                        overlap*2>=minOf(aw,bw) && gap in 0..(2*minOf(ah,bh))
                    }
                }
            }
            val hit=nodes.withIndex().singleOrNull { (_,n)-> targetClass(n) && pane(n)===host && adjacent(n.box) } ?: return null
            val n=hit.value
            if(!n.enabled || n.clippedAtWindow || !contains(frame,n.box))return null
            val b=n.box
            val gap=when(relation){
                HeadingRelation.BUTTON_BESIDE -> Box(minOf(a.right,b.right),maxOf(a.top,b.top),
                    maxOf(a.left,b.left),minOf(a.bottom,b.bottom))
                HeadingRelation.SEARCH_BELOW -> Box(maxOf(a.left,b.left),a.bottom,minOf(a.right,b.right),b.top)
            }
            // Withhold on an intervening/occluding peer or a nested actionable
            // child. Only noninteractive wrappers on these exact paths are exempt.
            if(nodes.any { peer->peer!==head && peer!==n && (peer.box.overlaps(a) || peer.box.overlaps(b) || peer.box.overlaps(gap)) &&
                !(peer.role in transparentClasses && peer.kind==Role.OTHER && !peer.tap && !peer.edit &&
                  (head.path.startsWith(peer.path+"/") || n.path.startsWith(peer.path+"/"))) &&
                !(peer.path.startsWith(n.path+"/") && !peer.tap && !peer.edit && peer.kind in setOf(Role.TEXT,Role.OTHER)
                  && contains(n.box,peer.box)) })return null
            return ElementId(revision,hit.index)
        }

        /** A relationship has meaning only on this observation. Resolve a unique
         * selected item and its explicit collection neighbour. Return a read-only ID,
         * not an action index or a coordinate fallback. Never use raw text ordering. */
        fun neighbourOfSelection(axis:CollectionAxis,delta:Int):ElementId? {
            if(axis !in setOf(CollectionAxis.HORIZONTAL,CollectionAxis.VERTICAL) || delta !in setOf(-1,1) ||
                !allowedPackage(pkg) || loading || dialogVisible || context.multiWindow || context.keyboardVisible ||
                nodes.any{it.edit || it.kind==Role.WEB_CONTENT} || nodes.map{it.path}.toSet().size!=nodes.size)return null
            fun contains(a:Box,b:Box)=b.left>=a.left && b.top>=a.top && b.right<=a.right && b.bottom<=a.bottom &&
                b.left<b.right && b.top<b.bottom
            fun parentCollection(n:Node):Node? {
                var path=n.path
                while('/' in path){
                    path=path.substringBeforeLast('/')
                    val ancestor=byPath[path]?.let{nodes[it]} ?: continue
                    if(ancestor.collection!=CollectionAxis.NONE)return ancestor
                    if(ancestor.row!=null || ancestor.column!=null)return null
                }
                return null
            }
            fun ordinal(n:Node)=if(axis==CollectionAxis.VERTICAL)n.row else n.column
            val anchor=nodes.singleOrNull{it.selected && ordinal(it)!=null} ?: return null
            val container=parentCollection(anchor) ?: return null
            if(container.collection!=axis || !readable(container) || !container.enabled)return null
            val index=ordinal(anchor) ?: return null
            val peers=nodes.filter{(it.row!=null || it.column!=null) && parentCollection(it)===container}
            if(!peers.all{if(axis==CollectionAxis.VERTICAL)(it.column?:0)==0 else (it.row?:0)==0})return null
            if(peers.singleOrNull{ordinal(it)==index}!==anchor)return null
            val target=peers.singleOrNull{ordinal(it)==index+delta} ?: return null
            fun eligible(n:Node):Boolean {
                if(!readable(n) || !n.enabled || !n.tap || n.clippedAtWindow || !contains(frame,n.box) || !contains(container.box,n.box) ||
                    nodes.any{it.path.startsWith(n.path+"/") && (it.unsafe || it.tap || it.edit)})return false
                if(axis==CollectionAxis.HORIZONTAL && !(n.appOwnedId && words(n.id).endsWith(" tab") ||
                    n.role=="android.app.ActionBar\$Tab" || n.role=="android.widget.TabWidget\$TabView"))return false
                return true
            }
            if(!eligible(anchor) || !eligible(target) || peers.any{it!==anchor && it!==target &&
                (it.box.overlaps(anchor.box) || it.box.overlaps(target.box))})return null
            val a=anchor.box;val b=target.box
            if(a.overlaps(b))return null
            if(axis==CollectionAxis.VERTICAL) {
                if(maxOf(a.left,b.left)>=minOf(a.right,b.right) || (if(delta>0)b.top<a.bottom else b.bottom>a.top))return null
            } else if(maxOf(a.top,b.top)>=minOf(a.bottom,b.bottom))return null // logical tab order also permits RTL
            return byPath[target.path]?.let { ElementId(revision,it) }
        }

        /** Ordinal among *fully reported visible rows*, not among all search results.
         * Supports scrolled native indexed lists; for unindexed custom row layouts, only a
         * known list widget and app-owned, directly parented row semantics are sufficient.
         * Geometry establishes order but never the identity or existence of a row.
         * Returns an observation-local Guide ID only. The executor never consumes it. */
        fun visibleRow(position:Int,video:Boolean):ElementId? {
            if(position !in 0..9 || !allowedPackage(pkg) || dialogVisible || loading || context.multiWindow ||
                context.keyboardVisible || nodes.size !in 2..220 ||
                nodes.any{it.kind==Role.WEB_CONTENT || it.kind==Role.OTHER_FIELD} ||
                byPath.size!=nodes.size)return null
            val resultNames=setOf("results","search results","result list","results list","search results list","खोज परिणाम","खोज के नतीजे")
            val videoNames=setOf("video results","videos","video list","channel videos","वीडियो","वीडियो परिणाम")
            val wanted=if(video)videoNames else resultNames
            val opposite=if(video)resultNames else videoNames
            val widgets=setOf("android.widget.ListView","androidx.recyclerview.widget.RecyclerView")
            fun inside(a:Box,b:Box)=a.left<=b.left && a.right>=b.right && a.top<=b.top && a.bottom>=b.bottom &&
                b.right>b.left && b.bottom>b.top
            fun metadata(n:Node)=n.labels.map(::words)+listOfNotNull(words(n.id).takeIf{n.appOwnedId && n.id.isNotBlank()})
            val list=nodes.singleOrNull{n->
                n.kind==Role.LIST && n.collection !in setOf(CollectionAxis.GRID,CollectionAxis.HORIZONTAL) &&
                (n.collection==CollectionAxis.VERTICAL || n.scrollable && n.role in widgets) &&
                readable(n) && n.enabled && !n.tap && !n.clippedAtWindow && inside(frame,n.box) &&
                metadata(n).let{names->names.any(wanted::contains) && names.none(opposite::contains)}
            } ?: return null

            fun under(n:Node)=n.path.startsWith(list.path+"/")
            val subtree=nodes.filter(::under)
            if(subtree.isEmpty() || subtree.any{!readable(it) || it.edit || it.kind==Role.WEB_CONTENT ||
                    it.collection!=CollectionAxis.NONE || it.scrollable})return null
            val indexed=subtree.filter{it.row!=null || it.column!=null}
            val rowIds=if(video)setOf("video item","video renderer","video row","video card","compact video renderer")
                else setOf("result item","result row","search result item","search result row","search result","result card")
            fun rowLike(n:Node)=n.appOwnedId && words(n.id) in rowIds && n.tap
            val candidates=if(indexed.isNotEmpty()){
                if(indexed.any{it.row==null || (it.column?:0)!=0} ||
                    indexed.map{it.row}.distinct().size!=indexed.size ||
                    indexed.any{n->indexed.any{it!==n && n.path.startsWith(it.path+"/")}} ||
                    subtree.any{n->rowLike(n) && n !in indexed && indexed.none{n.path.startsWith(it.path+"/")}})return null
                indexed
            } else {
                if(list.role !in widgets)return null
                // Unknown row classes or non-row direct children make an inferred ordering
                // incomplete. Do not treat a clickable toolbar or an unlabeled card as a video.
                val direct=subtree.filter {it.path.substringBeforeLast('/',"")==list.path}
                if(direct.isEmpty() || direct.any{!rowLike(it)})return null
                direct
            }
            // An unassigned sibling could be an omitted row or a floating control.
            // Permit anonymous hierarchy wrappers around indexed entries, not other content.
            if(subtree.any{n->candidates.none{c->n===c || n.path.startsWith(c.path+"/") || c.path.startsWith(n.path+"/")}})return null
            fun linked(r:Node):Boolean {
                var path=r.path.substringBeforeLast('/',"")
                while(path!=list.path){
                    val i=byPath[path] ?: return false
                    val wrapper=nodes[i]
                    if(path.isEmpty() || wrapper.tap || wrapper.edit || wrapper.collection!=CollectionAxis.NONE ||
                        wrapper.row!=null || wrapper.column!=null || !inside(wrapper.box,r.box))return false
                    path=path.substringBeforeLast('/',"")
                }
                return true
            }
            if(candidates.any{n->!n.enabled || !n.tap || n.edit || !linked(n) ||
                subtree.any{it.path.startsWith(n.path+"/") && (it.tap || it.edit)}})return null
            // Require geometric agreement even for explicit Android row indices. Rows may be
            // partially visible at the beginning/end of a list, but never skipped internally.
            val ordered=candidates.sortedBy{it.box.top}
            if(ordered.zipWithNext().any{(a,b)->a.box.bottom>b.box.top ||
                    (a.row!=null && b.row!=a.row+1)})return null
            val left=ordered.maxOf{it.box.left};val right=ordered.minOf{it.box.right}
            if(right-left<=0 || (right-left).toLong()*2<ordered.maxOf{it.box.right-it.box.left}.toLong())return null
            val eligible=ordered.indices.filter{i->
                val r=ordered[i];!r.clippedAtWindow && inside(frame,r.box) && inside(list.box,r.box)
            }
            if(eligible.isEmpty() || eligible.zipWithNext().any{(a,b)->b!=a+1})return null
            val hit=ordered.getOrNull(eligible.getOrNull(position) ?: return null) ?: return null
            if(nodes.any{n->n!==list && !under(n) && !list.path.startsWith(n.path+"/") &&
                (n.tap || n.edit || n.scrollable || n.unsafe) && n.box.overlaps(hit.box)})return null
            return byPath[hit.path]?.let{ElementId(revision,it)}
        }

        /** Read-only structural grounding, not a target or executable action. The tree
         * must expose a single matching vertical collection with explicit indices from
         * zero. Clipped/recycled or nested rows and conflicting list kinds fail closed. */
        fun indexedRow(position:Int,video:Boolean,guideOnly:Boolean=true):Node? {
            if(position !in 0..1 || dialogVisible || loading || context.multiWindow || context.keyboardVisible)return null
            val resultNames=if(guideOnly)setOf("results","search results","खोज परिणाम","खोज के नतीजे") else setOf("results","search results")
            val videoNames=if(guideOnly)setOf("video results","videos","वीडियो","वीडियो परिणाम") else setOf("video results","videos")
            val want=if(video)videoNames else resultNames
            val other=if(video)resultNames else videoNames
            fun inside(container:Box,b:Box)=b.left>=container.left && b.top>=container.top &&
                b.right<=container.right && b.bottom<=container.bottom && b.right>b.left && b.bottom>b.top
            val container=nodes.singleOrNull { n->
                readable(n) && n.enabled && n.collection==CollectionAxis.VERTICAL && inside(frame,n.box) &&
                    (n.labels+n.id).map(::words).let { names->names.any(want::contains) && names.none(other::contains) }
            } ?: return null
            val prefix=container.path+"/"
            val entries=nodes.filter { n -> n.path.startsWith(prefix) && n.row!=null &&
                nodes.none { p -> p.path.startsWith(prefix) && n.path.startsWith(p.path+"/") &&
                    (p.row!=null || p.collection!=CollectionAxis.NONE) } }
            val rows=(0..position).map { index->
                // Duplicate/malformed/accessibility-hidden candidates remain ambiguity, not
                // invisible competition to the first readable one.
                val n=entries.singleOrNull { it.row==index } ?: return null
                n.takeIf { readable(it) && it.enabled && !it.clippedAtWindow && (it.column?:0)==0 && inside(container.box,it.box) &&
                    nodes.none { child -> child.path.startsWith(n.path+"/") && (child.unsafe || child.edit) } } ?: return null
            }
            if(rows.zipWithNext().any{(first,second)->first.box.bottom>second.box.top})return null
            val hit=rows.last()
            if(entries.any{it!==hit && it.box.overlaps(hit.box)})return null
            return hit
        }
    }

    /** Classify the current public surface by relationships, never by package alone or a
     * word in arbitrary screen text. One card's nested player/buttons cannot classify its list.
     * A semantic fallback requires an indexed collection, not guessed reading order. */
    private fun classify(p:Page):Scene {
        fun scene(r:ScreenRole,c:Confidence,vararg b:Basis)=Scene(r,c,b.toSet())
        fun unknown(vararg b:Basis)=scene(ScreenRole.UNKNOWN,Confidence.NONE,*b)
        if(!allowedPackage(p.pkg) || p.window<0 || p.context.multiWindow ||
            p.frame.right<=p.frame.left || p.frame.bottom<=p.frame.top)return unknown(Basis.RESTRICTED)
        if(p.dialogVisible)return scene(ScreenRole.DIALOG,Confidence.DIRECT,Basis.OPAQUE)
        if(p.nodes.size !in 1..220 || p.nodes.any{it.kind==Role.OTHER_FIELD || it.kind==Role.WEB_CONTENT ||
                (!it.edit && isGuideField(it.role,it.id,0))} || p.nodes.map{it.path}.toSet().size!=p.nodes.size)
            return unknown(Basis.RESTRICTED)
        if(p.loading)return scene(ScreenRole.LOADING,Confidence.DIRECT,Basis.ANNOUNCED_PROGRESS)
        val visible=p.nodes.filter{p.readable(it) && it.enabled && it.box.overlaps(p.frame) &&
            p.context.keyboard?.overlaps(it.box)!=true}
        val rows=p.nodes.filter{it.row!=null || it.column!=null}.map{it.path}.toSet()
        fun embedded(n:Node):Boolean {
            var path=n.path
            while(true){if(path in rows)return true;if('/' !in path)return false;path=path.substringBeforeLast('/')}
        }
        val surface=visible.filterNot(::embedded)
        fun contained(a:Box,b:Box)=a.left<=b.left && a.right>=b.right && a.top<=b.top && a.bottom>=b.bottom &&
            b.left<b.right && b.top<b.bottom
        fun indexed(n:Node)=n.collection!=CollectionAxis.NONE && visible.any { it.path.startsWith(n.path+"/") &&
            it.row!=null && !it.edit && contained(n.box,it.box) && contained(p.frame,it.box) }
        val lists=surface.filter{it.kind==Role.LIST && indexed(it)}
        val owned=surface.filter{it.appOwnedId && it.id.isNotEmpty()}
        // All fine-grained page kinds require an owned landmark or a search editor.
        // Skip building landmark maps/sets for unfamiliar read-only catalogs with neither.
        if(owned.isEmpty() && surface.none{it.kind==Role.SEARCH_FIELD})
            return if(lists.size==1)scene(ScreenRole.LIST,Confidence.STRUCTURAL,Basis.ORDERED_COLLECTION) else unknown()
        val names=owned.associate{it.path to words(it.id)}
        fun id(n:Node)=names[n.path].orEmpty()
        val landmarks=surface.filter{it.path in names}.groupBy(::id)
        fun named(n:Node,names:Set<String>)=n.labels.isNotEmpty() && n.labels.all{normalized(it) in names}
        fun key(vararg ids:String)=ids.flatMap { landmarks[it].orEmpty() }
        fun scope(n:Node)=n.path.substringBeforeLast('/',"")
        // Only bind independent evidence within the same pane. Anonymous framework layout
        // wrappers are common; an explicit large owned content container may span wrappers.
        val byPublicPath=surface.associateBy{it.path}
        fun peers(a:Node,b:Node):Boolean {
            if(a.path==b.path || a.box==b.box || a.box.overlaps(b.box) && !contained(a.box,b.box) && !contained(b.box,a.box))return false
            val parent=scope(a)
            if(parent==scope(b) && parent.isNotEmpty())return true
            fun pane(n:Node):String? {
                var path=scope(n)
                while(path.isNotEmpty()){
                    // Collapse only verified transparent Android/Compose wrappers.
                    // An anonymous path with a missing ancestor or a named secondary
                    // pane stops the join; full-page overlap alone is never evidence.
                    val a=byPublicPath[path] ?: return null
                    if(a.tap || a.edit || a.row!=null || a.column!=null || a.collection!=CollectionAxis.NONE ||
                        !contained(a.box,n.box))return null
                    if(id(a) in setOf("main content","screen content","page content","content pane"))return a.path
                    if(a.id.isNotEmpty() || a.labels.isNotEmpty() || a.kind!=Role.OTHER ||
                        a.role !in transparentClasses)return null
                    path=scope(a)
                }
                return null
            }
            val paneA=pane(a) ?: return false
            return paneA==pane(b)
        }
        val candidates=mutableMapOf<ScreenRole,Scene>()
        fun mark(role:ScreenRole,vararg b:Basis){ candidates[role]=scene(role,Confidence.CORROBORATED,*b) }
        fun pair(role:ScreenRole,anchors:List<Node>,companions:List<Node>,basis:Basis=Basis.STRUCTURAL_COMPANION){
            val a=anchors.singleOrNull()?:return
            if(companions.any{peers(a,it)})mark(role,Basis.OWNED_LANDMARK,basis)
        }
        val editors=surface.filter{it.kind==Role.SEARCH_FIELD}
        // A native public editor nested inside a real SearchView is enough to
        // recognize a search surface even when neither exposes a developer ID.
        // Android classes/semantics are observed claims, not recipient/goal proof.
        val nativeSearch=surface.singleOrNull { it.role=="android.widget.SearchView" ||
            it.role=="androidx.appcompat.widget.SearchView" }
        val editor=editors.singleOrNull()
        val nativeEditor=if(nativeSearch==null || editor==null || editor.clippedAtWindow || editor.foreignResource ||
            nativeSearch.foreignResource || nativeSearch.clippedAtWindow || !contained(p.frame,nativeSearch.box) ||
            !contained(nativeSearch.box,editor.box) || !editor.path.startsWith(nativeSearch.path+"/"))null else {
            var path=scope(editor)
            while(path!=nativeSearch.path){
                val wrap=byPublicPath[path] ?: break
                if(wrap.foreignResource || wrap.role !in transparentClasses || wrap.tap || wrap.edit || wrap.row!=null ||
                    wrap.column!=null || wrap.collection!=CollectionAxis.NONE || !contained(wrap.box,editor.box))break
                path=scope(wrap)
            }
            nativeSearch.takeIf { path==it.path }
        }
        val searchResults=lists.filter{id(it) in setOf("search results","results list","search result list") ||
            named(it,setOf("search results","results","खोज परिणाम","खोज के नतीजे"))}
        if(searchResults.size==1 && (editors+key("search header","query header","search query header")+listOfNotNull(nativeEditor)).any{peers(it,searchResults.single())})
            mark(ScreenRole.SEARCH_RESULTS,Basis.ORDERED_COLLECTION,Basis.SEARCH_EDITOR)
        else if(nativeEditor!=null && lists.isEmpty() && surface.all { n->
            n===nativeEditor || n.path.startsWith(nativeEditor.path+"/") ||
                (nativeEditor.path.startsWith(n.path+"/") && n.role in transparentClasses && n.kind==Role.OTHER) })
            mark(ScreenRole.SEARCH,Basis.SEARCH_EDITOR,Basis.NATIVE_SEARCH_CONTAINER)
        else if(editor!=null && !editor.foreignResource && !editor.clippedAtWindow &&
            lists.singleOrNull()?.let { list->
                // Searchable collection is an affordance, NOT a verified search.
                // An indexed list + same-pane editor are independent evidence only
                // if two visible adjacent native rows corroborate the collection.
                val anchor=nativeEditor ?: editor
                val directPane=byPublicPath[scope(anchor)]
                val direct=directPane!=null && scope(anchor)==scope(list) && directPane.role in transparentClasses &&
                    !directPane.tap && !directPane.edit && !directPane.foreignResource && !directPane.clippedAtWindow &&
                    !directPane.indirectAction && peers(anchor,list) &&
                    contained(directPane.box,anchor.box) && contained(directPane.box,list.box)
                // Unmerged layouts may put just the editor and list in separate, inert
                // wrapper chains. Establish the FIRST branching ancestor on both chains;
                // containment in the same full-screen rectangle is not sufficient.
                fun nestedPane():Boolean {
                    if(anchor.box.bottom>list.box.top || maxOf(anchor.box.left,list.box.left)>=minOf(anchor.box.right,list.box.right))
                        return false
                    val children=p.nodes.groupBy(::scope)
                    fun branch(leaf:Node):Pair<String,String>? {
                        var child=leaf
                        repeat(8) {
                            val wrapper=byPublicPath[scope(child)] ?: return null
                            if(wrapper.role !in transparentClasses || wrapper.kind!=Role.OTHER ||
                                wrapper.id.isNotEmpty() || wrapper.labels.isNotEmpty() || wrapper.indirectAction ||
                                wrapper.edit || wrapper.tap || wrapper.foreignResource || wrapper.clippedAtWindow ||
                                wrapper.selected || wrapper.tabSemantic || wrapper.checked!=null ||
                                wrapper.heading || wrapper.row!=null || wrapper.column!=null ||
                                !contained(p.frame,wrapper.box) || !contained(wrapper.box,child.box))return null
                            val peers=children[wrapper.path] ?: return null
                            if(peers.size==2)return wrapper.path to child.path
                            if(peers.size!=1)return null
                            child=wrapper
                        }
                        return null
                    }
                    val a=branch(anchor) ?: return false
                    val b=branch(list) ?: return false
                    return a.first==b.first && a.second!=b.second
                }
                if(list.foreignResource || list.clippedAtWindow || list.collection!=CollectionAxis.VERTICAL ||
                    anchor.clippedAtWindow || anchor.foreignResource || anchor.box.overlaps(list.box) ||
                    (!direct && !nestedPane()))false else {
                    val entries=visible.filter { it.path.substringBeforeLast('/',"")==list.path && it.row!=null }
                    val indices=entries.mapNotNull{it.row}
                    entries.size in 2..120 && entries.all{!it.clippedAtWindow && !it.foreignResource && !it.edit &&
                        it.column in setOf(null,0) && contained(list.box,it.box)} &&
                        indices.toSet().size==entries.size &&
                        entries.sortedBy{it.row}.zipWithNext().all{(a,b)->
                            b.row==a.row!!+1 && a.box.bottom<=b.box.top &&
                              maxOf(a.box.left,b.box.left)<minOf(a.box.right,b.box.right)}
                }
            }==true)
            mark(ScreenRole.SEARCHABLE_LIST,Basis.ORDERED_COLLECTION,Basis.SEARCH_EDITOR)
        else if(editors.size==1 && key("search toolbar","search back","search cancel","search button").any{peers(it,editors.single())})
            mark(ScreenRole.SEARCH,Basis.SEARCH_EDITOR,Basis.OWNED_LANDMARK)

        val tabs=surface.filter{n->n.tap && n.selected && (id(n).endsWith(" tab") ||
            n.role=="android.app.ActionBar\$Tab" || n.role=="android.widget.TabWidget\$TabView")}
        pair(ScreenRole.HOME,key("home header","home feed","home content"),tabs.filter{named(it,setOf("home","होम"))},Basis.SELECTED_TAB)
        pair(ScreenRole.CHANNEL,key("channel header","channel title","channel name"),
            surface.filter{it.tap && named(it,setOf("videos","वीडियो")) && id(it) in setOf("videos tab","channel videos tab")})
        pair(ScreenRole.MEDIA_PLAYER,key("player seek bar","playback seek bar","player timeline","playback progress")
            .filter{it.role=="android.widget.SeekBar" || it.role=="android.widget.ProgressBar"},
            surface.filter{it.tap && ((id(it) in setOf("play","play button","player play") &&
                named(it,setOf("play","प्ले"))) || (id(it) in setOf("pause","pause button","player pause") &&
                named(it,setOf("pause","पॉज़","पॉज"))))},Basis.TRANSPORT)
        pair(ScreenRole.PROFILE,key("profile header","profile title"),tabs.filter{named(it,setOf("profile","प्रोफ़ाइल","प्रोफाइल"))},Basis.SELECTED_TAB)
        pair(ScreenRole.DETAILS,key("details header","details title"),key("details body","detail content","details content"))
        pair(ScreenRole.SETTINGS,key("settings header","settings title"),surface.filter{it.kind==Role.TOGGLE})
        pair(ScreenRole.MAP,key("map canvas","map viewport","map view"),key("map compass","map zoom in","map zoom out").filter{it.tap})
        pair(ScreenRole.CAMERA,key("camera preview","preview surface"),key("shutter","shutter button","camera shutter").filter{it.tap})
        pair(ScreenRole.GALLERY,key("gallery header","albums header","photos header"),lists.filter{it.collection==CollectionAxis.GRID},Basis.ORDERED_COLLECTION)
        pair(ScreenRole.ERROR,key("error status","error message","network error","error title").filter{
            named(it,setOf("something went wrong","couldn’t load","couldn't load","can't load","no connection",
                "no internet connection","connection error","offline","लोड नहीं हो सका","कोई कनेक्शन नहीं"))},
            key("retry","retry button","button retry").filter{it.tap && named(it,setOf("retry","try again","फिर कोशिश करें"))},Basis.RETRY_CONTROL)
        // No rows on their own prove nothing: they could be loading, virtualized,
        // filtered by privacy policy, or from a different pane. Require a single
        // owned empty-state container with a visible passive, literal status inside
        // it. This is descriptive evidence only, never proof of the user's query.
        val empty=key("empty state","empty view","empty results","no results container").singleOrNull()
        if(empty!=null && empty.role in transparentClasses && empty.kind==Role.OTHER &&
            !empty.tap && !empty.foreignResource && !empty.clippedAtWindow && contained(p.frame,empty.box) &&
            rows.isEmpty() && surface.none{it.kind==Role.LIST || it.role=="android.widget.ProgressBar"} &&
            p.nodes.none{it.unsafe || it.foreignResource}){
            val subtree=p.nodes.filter{it.path.startsWith(empty.path+"/")}
            val caption=subtree.singleOrNull{it.labels.isNotEmpty()}
            val vocabulary=setOf("no results","no results found","no matches","no matches found",
                "कोई परिणाम नहीं","कोई परिणाम नहीं मिला","कोई नतीजे नहीं मिले")
            if(caption!=null && caption.role in setOf("android.widget.TextView","android.view.View") &&
                caption.visibleText?.let{normalized(it) in vocabulary}==true &&
                named(caption,vocabulary) && p.readable(caption) && caption.enabled &&
                subtree.size in 1..8 && subtree.all{n->p.readable(n) && n.enabled && !n.tap && !n.edit &&
                    !n.indirectAction && n.checked==null && !n.clippedAtWindow && !n.scrollable &&
                    contained(empty.box,n.box) && (n===caption || n.role in transparentClasses && n.kind==Role.OTHER) &&
                    (n.path.substringBeforeLast('/')==empty.path || subtree.any{parent->
                        parent!==caption && parent.path==n.path.substringBeforeLast('/') && contained(parent.box,n.box)})}){
                mark(ScreenRole.EMPTY,Basis.OWNED_LANDMARK,Basis.EMPTY_STATUS)
            }
        }
        if(candidates.size>1)return unknown(Basis.AMBIGUOUS)
        if(candidates.size==1)return candidates.values.single()
        if(lists.size==1)return scene(ScreenRole.LIST,Confidence.STRUCTURAL,Basis.ORDERED_COLLECTION)
        return unknown()
    }

    /** Project only the user's exact navigation destination onto a single app-owned
     * navigation control. Rebuild this projection from native metadata at dispatch. */
    fun navigationIcon(page:Page,wanted:String):Page {
        if(page.iconCaption!=null || !allowedPackage(page.pkg) || page.context.multiWindow ||
            page.context.keyboardVisible || page.dialogVisible || page.loading || page.webOutline!=null ||
            !permittedLabel(wanted) || !wanted.matches(Regex("[A-Za-z][A-Za-z0-9]*(?:[ -][A-Za-z0-9]+){0,4}")) ||
            page.nodes.any{it.edit || it.foreignResource || it.kind==Role.WEB_CONTENT ||
                it.labels.any{label->normalized(label)==normalized(wanted)}})return page
        val key=wanted.lowercase(Locale.ROOT).replace(' ','_').replace('-','_')
        val ids=setOf("nav_$key","navigation_$key","tab_$key","${key}_tab","bottom_nav_$key")
        val node=page.nodes.singleOrNull{it.id in ids} ?: return page
        if(!node.appOwnedId || !node.tap || !node.enabled || node.unsafe || node.kind!=Role.BUTTON ||
            node.checked!=null || node.clippedAtWindow || !page.readable(node) || node.labels.isNotEmpty() ||
            node.visibleText!=null || node.description!=null || node.guideOnlyName!=null || node.row!=null ||
            node.role.substringAfterLast('.') !in setOf("Button","ImageButton","Tab","View") ||
            page.nodes.any{it.path.startsWith(node.path+"/") || it!==node && it.box.overlaps(node.box) &&
                (it.tap || it.checked!=null || it.edit || it.labels.isNotEmpty())})return page
        return Page(page.pkg,page.window,page.frame,page.nodes.map{
            if(it===node)it.copy(labels=listOf(wanted)) else it
        },page.time,page.context,iconCaption=wanted)
    }

    fun authorized(before: Page, current: Page, index: Int, verb: String, text: String): Boolean {
        val target = before.targets.getOrNull(index) ?: return false
        return verb in target.verbs && (if (verb=="type") permittedQuery(text) else text.isEmpty()) &&
            allowedPackage(before.pkg) && !before.context.multiWindow && current.pkg==before.pkg && before.window==current.window &&
            current.frame==before.frame && current.context==before.context && current.iconCaption==before.iconCaption && current.nodes==before.nodes &&
            current.time >= before.time && current.time - before.time < 30_000
    }

    fun verified(before: Page, after: Page, index: Int, verb: String, text: String): Boolean {
        if (!authorized(before,before,index,verb,text) || after.pkg!=before.pkg || after.window!=before.window ||
            after.context.multiWindow || after.context.rotation!=before.context.rotation ||
            after.context.screenWidth!=before.context.screenWidth || after.context.screenHeight!=before.context.screenHeight ||
            after.dialogVisible || after.loading || after.nodes.any{it.kind==Role.WEB_CONTENT || it.kind==Role.OTHER_FIELD} ||
            after.time <= before.time || after.nodes==before.nodes) return false
        val target = before.targets[index]
        val node = before.nodes[target.index]
        val same = after.nodes.singleOrNull { it.path==node.path && it.role==node.role && it.id==node.id }
        val sameWindow = before.window==after.window && before.frame==after.frame
        return when (verb) {
            "type" -> sameWindow && same?.edit==true && same.value==text
            "tap" -> {
                val toggled = sameWindow && same!=null && node.labels.isNotEmpty() && node.labels==same.labels &&
                    (same.selected!=node.selected || (same.checked!=null && node.checked!=null && same.checked!=node.checked))
                toggled || (!after.findText(target.label) && after.labels.any { it !in before.labels })
            }
            "forward","backward" -> sameWindow && same!=null && same.box==node.box &&
                moved(before,after,node,same,verb=="forward")
            else -> false
        }
    }

    private fun moved(before: Page, after: Page, old: Node, fresh: Node, forward: Boolean): Boolean {
        val horizontal=old.collection==CollectionAxis.HORIZONTAL || old.role=="android.widget.HorizontalScrollView"
        if(old.collection!=fresh.collection || old.clippedAtWindow || fresh.clippedAtWindow ||
            old.foreignResource || fresh.foreignResource || !before.readable(old) || !after.readable(fresh))return false
        if(horizontal){
            // ACTION_SCROLL_FORWARD is LOGICAL forward, not a hardcoded swipe left. Infer
            // layout direction from a visible indexed row; require progress along that axis
            // and an independently recognized common item translating, including in RTL.
            fun strip(p:Page,n:Node):List<Node>?{
                val direct=p.nodes.filter{it.path.substringBeforeLast('/',"")==n.path}
                if(direct.size !in 2..64 || direct.any { c->c.row!=0 || c.column==null || c.column !in 0..9999 ||
                    !p.readable(c) || !c.enabled || c.edit || c.checked!=null || c.scrollable ||
                    c.collection!=CollectionAxis.NONE || c.clippedAtWindow || c.foreignResource || c.labels.isEmpty() ||
                    c.labels.any{!permittedLabel(it)} || c.box.left<n.box.left || c.box.right>n.box.right ||
                    c.box.top<n.box.top || c.box.bottom>n.box.bottom || c.box.left>=c.box.right || c.box.top>=c.box.bottom } ||
                    direct.map{it.path}.toSet().size!=direct.size ||
                    direct.map{it.labels}.toSet().size!=direct.size)return null
                val cells=direct.sortedBy{it.column}
                return cells.takeIf { runs->runs.zipWithNext().all{(a,b)->b.column==a.column!!+1 &&
                    maxOf(a.box.top,b.box.top)<minOf(a.box.bottom,b.box.bottom)} &&
                    (runs.zipWithNext().all{(a,b)->a.box.right<=b.box.left} ||
                     runs.zipWithNext().all{(a,b)->b.box.right<=a.box.left}) }
            }
            val a=strip(before,old) ?: return false
            val b=strip(after,fresh) ?: return false
            val ltr=a.first().box.left<a.last().box.left
            if((b.first().box.left<b.last().box.left)!=ltr)return false
            val sign=if(forward)1 else -1
            val start=(b.first().column!!-a.first().column!!)*sign
            val end=(b.last().column!!-a.last().column!!)*sign
            if(start<0 || end<0 || start+end==0)return false
            val oldByColumn=a.associateBy{it.column}
            val common=b.mapNotNull{now->oldByColumn[now.column]?.let{prior->prior to now}}
            return common.isNotEmpty() && common.all{(prior,now)->
                val dx=prior.box.left.toLong()-now.box.left
                prior.labels==now.labels && prior.role==now.role && prior.id==now.id &&
                    prior.box.top==now.box.top && prior.box.bottom==now.box.bottom &&
                    prior.box.right.toLong()-now.box.right==dx && dx*(if(ltr)sign else -sign)>0 }
        }
        fun rows(page:Page):Map<List<String>,Box>{
            val prefix=old.path+"/"
            val nested=page.nodes.filter{it.path.startsWith(prefix) && (it.scrollable || it.kind==Role.LIST)}
                .map{it.path}
            // A playout carousel moving within a stationary parent is NOT a scroll receipt.
            return page.nodes.filter { n->n.path.startsWith(prefix) && n.labels.isNotEmpty() && page.readable(n) &&
                n.enabled && !n.edit && !n.foreignResource && nested.none{parent->n.path==parent || n.path.startsWith(parent+"/")} }
                .groupBy { it.labels }.mapNotNull { (labels,group) -> group.singleOrNull()?.let { labels to it.box } }.toMap()
        }
        val a=rows(before)
        val b=rows(after)
        if (a.isEmpty() || b.isEmpty()) return false
        val shifts = a.mapNotNull { (id,box) -> b[id]?.let { box.top - it.top } }.filter { it!=0 }
        if (shifts.isNotEmpty()) return shifts.all { if (forward) it>0 else it<0 }
        // Full-page jumps can replace all rows. Require evidence of newly enabled reverse scrolling.
        return b.keys.any { it !in a } && a.keys.any { it !in b } &&
            (if (forward) fresh.backward && !old.backward else fresh.forward && !old.forward)
    }
}


// Relative regions are guidance only, never input coordinates.
internal object AgentGuidePosition {
    fun describe(box:AgentScreenPolicy.Box, frame:AgentScreenPolicy.Box):String {
        fun band(lo:Int,hi:Int,start:Int,end:Int):Int {
            val span=end.toLong()-start
            if(span<=0L)return 1
            val twiceOffset=lo.toLong()+hi.toLong()-2L*start
            return ((3L*twiceOffset).coerceIn(0L,6L*span-1L)/(2L*span)).toInt()
        }
        val x=band(box.left,box.right,frame.left,frame.right)
        val y=band(box.top,box.bottom,frame.top,frame.bottom)
        return if(x==1 && y==1)"center" else
            listOf("upper","middle","lower")[y]+" "+listOf("left","center","right")[x]
    }
}


/** Explicitly requested, local read-only wait. A match is availability evidence only:
 * the observed target never becomes approval or a handle for dispatch. */
internal class AgentReadWait(initial:AgentScreenPolicy.Page, private val step:AgentStep, private val start:Long) {
    enum class Result { WAITING, FOUND, CLOSED }
    private val pkg=initial.pkg
    private val window=initial.window
    private val frame=initial.frame
    private val context=initial.context
    private var previous:AgentScreenPolicy.Page?=null
    private var pollCount=0
    private var last=start
    private var closed=false
    fun next(fresh:AgentScreenPolicy.Page?,now:Long):Result {
        fun close(result:Result):Result {closed=true;previous=null;return result}
        if(closed || fresh==null || now<last || now-start !in 0L until 8000L ||
            ++pollCount>10 || fresh.time !in start..now || fresh.time<last ||
            fresh.pkg!=pkg || fresh.window!=window || fresh.frame!=frame || fresh.context!=context ||
            !AgentScreenPolicy.allowedPackage(pkg))return close(Result.CLOSED)
        last=fresh.time
        if(fresh.dialogVisible)return close(Result.CLOSED)
        if(fresh.loading){previous=null;return Result.WAITING}
        val entry=fresh.resolveLabel(step.verb,step.label)
        if(entry==null){previous=null;return Result.WAITING}
        val prev=previous
        // Require two distinct, temporally separated fresh observations of the same
        // sanitized layout. Do not trust a token, a hash, stale bounds or text alone.
        if(prev!=null && fresh.time-prev.time in 250L..1800L && fresh.changeSince(prev)==AgentScreenPolicy.Change.STABLE)
            return close(Result.FOUND)
        previous=fresh
        return Result.WAITING
    }
}

/** Metadata-first, bounded, synchronous native-node walker. Do not ask Android for
 * text, descriptions, hints, or state strings from the gate callback. If a late
 * sibling is private or a visible dialog, no earlier sibling gets projected either.
 * Stored handles never leave this scan. No background observation or reusable lease. */
internal object AgentSafeTraversal {
    enum class Gate { ALLOW, PRIVATE, OPAQUE_DIALOG }
    /** Metadata gate for the narrow, signer-pinned public-query equality receipt.
     * This only certifies that preflight may continue, not that any text may be read:
     * callers still require a live, scoped window, a complete scan and an exact header. */
    fun searchReceiptGate(pkg:String,window:Int,owner:String?,actualWindow:Int,resource:String,klass:String,
                          privateNode:Boolean,inputType:Int,editable:Boolean,knownOwner:(String,String)->Boolean,
                          publicHeader:(String)->Boolean):Gate {
        val id=resource.substringAfterLast('/')
        return if(owner!=pkg || actualWindow!=window || privateNode || WindowInput.privateVariation(inputType) ||
            WindowInput.privateIdentifier(id) || !knownOwner(resource,pkg) ||
            AgentScreenPolicy.sensitive(resource) || AgentScreenPolicy.opaqueSurface(klass,resource) ||
            "suggestion" in id || ((editable || isGuideField(klass,id,inputType)) &&
              !(resource.startsWith("$pkg:id/") && publicHeader(id))))Gate.PRIVATE else Gate.ALLOW
    }
    // This denies ordinary legacy reads and inputs before reading even an earlier sibling.
    // A separately reviewed overview can count standard roles without any page content.
    fun hostedWebClass(klass:String)=klass.contains("webview",ignoreCase=true)
    fun webOutlineGate(pkg:String,window:Int,owner:String?,actualWindow:Int,klass:String,id:String,
                       inputType:Int,privateNode:Boolean,editable:Boolean,checkable:Boolean,
                       knownOwner:(String,String)->Boolean):Gate {
        val exactWeb=klass=="android.webkit.WebView"
        val localId=id.substringAfterLast('/')
        val fieldId=if(exactWeb && localId in setOf("webview","web_view","webView"))"" else localId
        if(owner!=pkg || actualWindow!=window || privateNode || editable || checkable || inputType!=0 ||
            !knownOwner(id,pkg) || WindowInput.privateIdentifier(localId) ||
            AgentScreenPolicy.sensitive(id) || AgentScreenPolicy.opaqueSurface(klass,id) ||
            isGuideField(if(exactWeb)"" else klass,fieldId,0))
            return Gate.PRIVATE
        return Gate.ALLOW
    }
    fun publicEditor(id:String,hint:CharSequence?):Boolean {
        if(id.length>80 || (hint?.length ?: 0)>80)return false
        val h=hint?.toString().orEmpty()
        if(!AgentScreenPolicy.safeText(id) || !AgentScreenPolicy.safeText(h))return false
        return AgentScreenPolicy.searchField(listOf(id,h))
    }

    fun <N:Any> scan(root:N, valid:()->Boolean, gate:(N)->Gate, count:(N)->Int,
                     child:(N,Int)->N?, opaque:(N)->Unit, project:(N,String)->Boolean):Boolean =
        scanWithAdmission(root,valid,gate,count,child,opaque,null,project)

    /** Some permitted fields are identifiable only by a short accessibility
     * hint. Inspect it after ALL metadata passes, but before reading ANY screen
     * text or content description. Failure invalidates the whole projection. */
    fun <N:Any> scanWithAdmission(root:N, valid:()->Boolean, gate:(N)->Gate, count:(N)->Int,
                     child:(N,Int)->N?, opaque:(N)->Unit, admit:((N)->Boolean)?,
                     project:(N,String)->Boolean):Boolean {
        val ordered=ArrayList<Pair<N,String>>()
        var modal:N?=null
        fun visit(n:N,path:String,depth:Int):Boolean {
            if(!valid() || depth>22 || ordered.size>=220)return false
            when(gate(n)){
                Gate.PRIVATE -> return false
                Gate.OPAQUE_DIALOG -> {modal=n;return true}
                Gate.ALLOW -> ordered.add(n to path)
            }
            val size=count(n)
            if(size !in 0..220)return false
            for(i in 0 until size) {
                if(modal!=null)break
                if(!visit(child(n,i) ?: return false,"$path/$i",depth+1))return false
            }
            return true
        }
        if(!visit(root,"r",0) || !valid())return false
        val dialog=modal
        if(dialog!=null){opaque(dialog);return valid()}
        if(admit!=null)for((n,_) in ordered)if(!valid() || !admit(n))return false
        for((n,path) in ordered)if(!valid() || !project(n,path))return false
        return valid()
    }
}
