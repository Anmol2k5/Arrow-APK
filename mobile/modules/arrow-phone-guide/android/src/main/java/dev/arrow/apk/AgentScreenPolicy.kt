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
        """(?<![\p{L}\p{N}])(?:pass(?:word|code|key)|otp|pin|cvv|cvc|ssn|biometric|captcha|card number|one time (?:password|code)|verification code|security code|recovery phrase|private key|api key|two factor|log ?in|sign ?in|checkout|confirm payment|payment method)(?![\p{L}\p{N}])|पासवर्ड|ओटीपी|पिन कोड|भुगतान"""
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
    fun resourceId(s: String): String? =
        s.takeIf { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,79}")) && permittedLabel(it) }
    fun className(s:String):String=s.takeIf { it.matches(Regex("[A-Za-z_$][A-Za-z0-9_.$]{0,119}")) }.orEmpty()
    fun sensitive(s: String) = secret.containsMatchIn(words(s))
    fun searchField(metadata: List<String>) = metadata.any { search.containsMatchIn(normalized(it)) }
    fun safeText(s: String) =
        !invalid.containsMatchIn(s) && !privateText.containsMatchIn(normalized(s)) && !sensitive(s)
    fun clean(s: String): String? = s.trim().takeIf { it.length in 1..80 && safeText(s) }
    fun permittedLabel(s: String) = clean(s) == s && !restrictedAction.containsMatchIn(words(s))
    fun permittedQuery(s: String) = query.matches(s) && clean(s) == s &&
        !Regex("""\p{L}+\.\p{L}{2,}""").containsMatchIn(s)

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
    private val revisions=java.util.concurrent.atomic.AtomicLong()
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
    ) {
        val kind:Role get() {
            val klass=role.substringAfterLast('.').lowercase(Locale.ROOT)
            return when {
                edit && labels.any { normalized(it)=="search" } -> Role.SEARCH_FIELD
                edit -> Role.OTHER_FIELD
                checked!=null || klass in setOf("switch","togglebutton","checkbox","radiobutton") -> Role.TOGGLE
                klass in setOf("spinner","autocompletepopupwindow","dropdownmenu") -> Role.DROPDOWN
                klass=="webview" -> Role.WEB_CONTENT
                forward || backward || collection!=CollectionAxis.NONE ||
                    klass in setOf("listview","recyclerview","scrollview","horizontalscrollview") -> Role.LIST
                klass in setOf("dialog","alertdialog","popupwindow") -> Role.DIALOG
                heading -> Role.HEADING
                tap || klass in setOf("button","imagebutton") -> Role.BUTTON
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
    class Page(val pkg: String, val window: Int, val frame: Box, nodes: List<Node>, val time: Long,
               val context:WindowContext=WindowContext()) {
        // The source list and Android-derived label buffers belong to the scan.
        // Action review must never accidentally observe their later mutation.
        val nodes:List<Node> = java.util.Collections.unmodifiableList(nodes.map { node ->
            node.copy(labels=java.util.Collections.unmodifiableList(ArrayList(node.labels)))
        })
        private val byPath=this.nodes.mapIndexed { index,n->n.path to index }.toMap()
        val revision = revisions.incrementAndGet()
        val orientation=when {
            frame.right-frame.left>frame.bottom-frame.top -> Orientation.LANDSCAPE
            frame.right-frame.left<frame.bottom-frame.top -> Orientation.PORTRAIT
            else -> Orientation.SQUARE
        }
        // A local loop brake only. Access requires full equality and a fresh handle.
        val layoutFingerprint:Int get()=((31*window+frame.hashCode())*31+context.hashCode())*31+nodes.hashCode()
        fun element(id:ElementId):Element? {
            if(id.revision!=revision)return null
            val n=nodes.getOrNull(id.index)?.takeUnless{it.unsafe} ?: return null
            return Element(id,pkg,window,n.kind,n.labels,n.id,n.box,true,n.enabled,n.tap,n.edit,n.scrollable,
                n.selected,Source.ANDROID_ACCESSIBILITY_TREE,n.visibleText,n.description,
                n.path.substringBeforeLast('/',"").let { byPath[it] }?.takeIf { !nodes[it].unsafe }?.let { ElementId(revision,it) },
                n.row,n.column)
        }
        // Static vocabulary only. No labels, package names, IDs, input values or pixels.
        fun compactSummary():String {
            val counts=nodes.filterNot{it.unsafe}.groupingBy{it.kind}.eachCount()
            return orientation.name.lowercase(Locale.ROOT)+
                (if(context.multiWindow)" · other window present" else "")+(if(context.keyboardVisible)" · keyboard shown" else "")+
                Role.entries.mapNotNull{r->counts[r]?.let{" · "+r.name.lowercase(Locale.ROOT)+" "+it}}.joinToString("")
        }
        val labels:Set<String> = java.util.Collections.unmodifiableSet(this.nodes.filterNot{it.unsafe}.flatMap { it.labels }.map(::normalized).toSet())
        fun findText(text: String) = clean(text) == text && normalized(text) in labels

        private val candidates: List<Target> = buildList {
            this@Page.nodes.forEachIndexed { index, node ->
                if (node.unsafe || !node.enabled || context.keyboard?.overlaps(node.box)==true) return@forEachIndexed
                if (node.edit) {
                    if (node.value == "") add(Target(index,"Search",listOf("type")))
                } else if (node.forward || node.backward) {
                    val verbs = listOfNotNull("forward".takeIf { node.forward }, "backward".takeIf { node.backward })
                    add(Target(index,"Scroll",java.util.Collections.unmodifiableList(verbs)))
                } else if (node.tap && !node.unsafe) {
                    val children = this@Page.nodes.filter { it.path.startsWith(node.path + "/") }
                    if (children.any { it.unsafe || it.tap || it.edit }) return@forEachIndexed
                    val labels = (node.labels + children.flatMap { it.labels }).distinctBy(::normalized)
                    val label = labels.singleOrNull() ?: return@forEachIndexed
                    if (permittedLabel(label)) add(Target(index,label,listOf("tap")))
                }
            }
        }
        val targets: List<Target> = java.util.Collections.unmodifiableList(candidates.filter { target ->
            candidates.count { normalized(it.label)==normalized(target.label) && it.verbs.any(target.verbs::contains) }==1
        }.take(32))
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
            val video=q.endsWith("video")
            val position=if(q.startsWith("first"))0 else 1
            val container=nodes.singleOrNull { n ->
                !n.unsafe && n.collection==CollectionAxis.VERTICAL &&
                    (n.labels+n.id).map(::words).any {
                       if(video) it in setOf("video results","videos") else it in setOf("results","search results")
                    }
            } ?: return null
            val prefix=container.path+"/"
            val rowsInContainer=nodes.filter { n -> n.path.startsWith(prefix) && !n.unsafe && n.row!=null &&
                nodes.none { p -> p.path.startsWith(prefix) && n.path.startsWith(p.path+"/") &&
                    (p.row!=null || p.collection!=CollectionAxis.NONE) } }
            // Require an unambiguous, accessible prefix of collection rows.
            // A recycled or partially scrolled list without row zero cannot make a claim.
            val rows=(0..position).map { row->rowsInContainer.singleOrNull { it.row==row && (it.column?:0)==0 } ?: return null }
            val row=rows.last()
            return accepted(matching { val path=nodes[it.index].path; path==row.path || path.startsWith(row.path+"/") })
        }
    }

    fun authorized(before: Page, current: Page, index: Int, verb: String, text: String): Boolean {
        val target = before.targets.getOrNull(index) ?: return false
        return verb in target.verbs && (if (verb=="type") permittedQuery(text) else text.isEmpty()) &&
            allowedPackage(before.pkg) && !before.context.multiWindow && current.pkg==before.pkg && before.window==current.window &&
            current.frame==before.frame && current.context==before.context && current.nodes==before.nodes &&
            current.time >= before.time && current.time - before.time < 30_000
    }

    fun verified(before: Page, after: Page, index: Int, verb: String, text: String): Boolean {
        if (!authorized(before,before,index,verb,text) || after.pkg!=before.pkg ||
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
        fun rows(page: Page) = page.nodes.filter { it.path.startsWith(old.path + "/") && it.labels.isNotEmpty() }
            .groupBy { it.labels }.mapNotNull { (labels,group) -> group.singleOrNull()?.let { labels to it.box } }.toMap()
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
        val entry=fresh.resolveLabel(step.verb,step.label)
        if(entry==null){previous=null;return Result.WAITING}
        val prev=previous
        // Require two distinct, temporally separated fresh observations of the same
        // sanitized layout. Do not trust a token, a hash, stale bounds or text alone.
        if(prev!=null && fresh.time-prev.time in 250L..1800L && prev.nodes==fresh.nodes)
            return close(Result.FOUND)
        previous=fresh
        return Result.WAITING
    }
}
