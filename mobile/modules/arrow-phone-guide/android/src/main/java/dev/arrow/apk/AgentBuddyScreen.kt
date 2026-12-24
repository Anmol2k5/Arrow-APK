package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import java.util.Locale

/** Local questions only. Screen labels are compared as data and never copied to the reply. */
internal object AgentBuddyScreen {
    private val overview = setOf("what is on my screen","what's on my screen","what is on this screen",
        "what's on this screen","describe this screen","describe screen","read screen","read this screen","explain this screen",
        "what do you see","is screen pe kya hai","screen pe kya hai","is screen par kya hai",
        "इस स्क्रीन पर क्या है","इस स्क्रीन पे क्या है","स्क्रीन पर क्या है","स्क्रीन पे क्या है")
    private val where = Regex("""(?:where is|where's|find the|show me the|point to|locate) (?:the )?(.+?)(?: button)?""")
    private val kahan = Regex("""(.+?)(?: button| बटन)? (?:kahan|kaha|कहाँ|कहां) (?:hai|है)""")
    private val names = linkedMapOf(
        "Search" to setOf("search","search box","search field","search bar","search icon","search button","magnifying glass",
            "magnifier","khojne wala","khojne wala button","खोज","सर्च","खोजें","खोजने वाला","आवर्धक काँच"),
        "Menu" to setOf("menu","open menu","more options","मेन्यू","मेनू"),
        "Home" to setOf("home","होम"),
        "Back" to setOf("back","navigate up","वापस","बैक"),
        "Settings" to setOf("settings","सेटिंग","सेटिंग्स"),
        "Profile" to setOf("profile","प्रोफाइल","प्रोफ़ाइल"),
        "Download" to setOf("download","download icon","download button","डाउनलोड"),
        "Filters" to setOf("filter","filters","फिल्टर"),
        "Next" to setOf("next","आगे"),
        "Play" to setOf("play","प्ले"),
        "Pause" to setOf("pause","पॉज़"),
        "Library" to setOf("library","लाइब्रेरी")
    )
    private fun clean(s:String)=s.trim().lowercase(Locale.ROOT).replace(Regex(" +")," ")
    private fun category(label:String)=names.entries.firstOrNull { label in it.value }?.key
    // Exact, closed resource-ID vocabulary. A substring in an arbitrary ID, a
    // neighbour at a convenient coordinate, or a label on a different control
    // cannot create a match. This resolver is used for read-only marks only.
    private val ids=mapOf(
        "search" to "Search","search_button" to "Search","action_search" to "Search",
        "btn_search" to "Search","search_icon" to "Search","search_box" to "Search",
        "button_search" to "Search","search_bar" to "Search",
        "menu" to "Menu","overflow_menu" to "Menu","more_options" to "Menu",
        "profile_tab" to "Profile","profile_button" to "Profile","home_tab" to "Home",
        "nav_back" to "Back","back_button" to "Back","settings_button" to "Settings",
        "download" to "Download","download_button" to "Download","download_icon" to "Download","action_download" to "Download"
    )
    private fun idKey(id:String)=id.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"),"_").lowercase(Locale.ROOT)
    // Download is safe to locate but not safe to dispatch as a task tap.
    fun readOnlyName(raw:List<String>,id:String):String? {
        val name="Download"
        if(raw.isEmpty() && id.isEmpty())return null
        return name.takeIf { (id.isEmpty() || ids[idKey(id)]==name) &&
            raw.all { Policy.clean(it.trim())!=null && category(clean(it))==name } }
    }
    data class Question(val target:String?,val shape:InkShape=InkShape.POINT,val region:String?=null)
    data class Answer(val text:String, val box:Policy.Box?=null)

    @JvmStatic fun parse(raw:String?):Question? {
        if(raw==null || raw.length>120 || raw.any { it.isISOControl() })return null
        val text=clean(raw).trimEnd('.','?','!','।').replaceFirst(Regex("^(hey arrow|हे एरो)[, ]+"),"")
        if(text in overview)return Question(null)
        val scoped=text.removePrefix("is screen par ").removePrefix("is screen pe ").removePrefix("इस स्क्रीन पर ")
        val mark=parseMark(scoped.removeSuffix(" button"),::guideLabel)
        val label=mark?.label ?: (where.matchEntire(scoped) ?: kahan.matchEntire(scoped))?.groupValues?.get(1) ?: return null
        val positions=mapOf("top right " to "upper right","top left " to "upper left",
            "bottom right " to "lower right","bottom left " to "lower left")
        val position=positions.keys.firstOrNull { label.startsWith(it) }
        val target=label.removePrefix(position.orEmpty())
        if(guideLabel(target)==null || target.length !in 2..48 ||
            !Policy.permittedLabel(target) && category(target)!="Download")return null
        return Question(target,mark?.shape ?: InkShape.POINT,position?.let(positions::get))
    }

    private fun nodesForGuide(page:Policy.Page)=page.nodes.filter { n->
        n.enabled && (n.tap || n.kind==Policy.Role.SEARCH_FIELD) &&
            (!n.unsafe || n.guideOnlyName=="Download") && n.box.overlaps(page.frame)
    }

    fun answer(page:Policy.Page,question:Question):Answer? {
        if(!Policy.allowedPackage(page.pkg) || page.context.multiWindow || page.context.keyboardVisible ||
            page.nodes.any { it.kind==Policy.Role.DIALOG || it.edit && it.kind!=Policy.Role.SEARCH_FIELD })return null
        val nodes=page.nodes.filter { !it.unsafe && it.enabled }
        val choices=page.targets.filter { "tap" in it.verbs && guideLabel(it.label)!=null }
        val wanted=question.target
        if(wanted!=null){
            val key=category(wanted)
            // Resolve across semantic parents (Compose/Views), not a pre-truncated
            // list of actionable labels. A second plausible control is ambiguity,
            // even if its evidence is weaker. No geometry-only match is possible.
            val matches=nodesForGuide(page).mapNotNull { node->
                if(question.region!=null && AgentGuidePosition.describe(node.box,page.frame)!=question.region)
                    return@mapNotNull null
                val descendants=page.nodes.filter { it.path.startsWith(node.path+"/") }
                if(descendants.any { it.tap || it.edit || it.unsafe })return@mapNotNull null
                val evidence=(node.labels+descendants.flatMap { it.labels }).map(::clean).distinct()
                val labels=evidence.filter { l-> key?.let { category(l)==it } ?: (l==wanted) }
                val known=evidence.mapNotNull(::category).distinct()
                val idName=ids[idKey(node.id)]
                // A name and role that disagree with the ID do not justify guessing.
                val readOnly=key!=null && node.guideOnlyName==key && descendants.isEmpty()
                val exact=labels.isNotEmpty() && evidence.all { it in labels } &&
                    (idName==null || idName==key)
                val semanticId=evidence.isEmpty() && key!=null && idName==key
                val field=key=="Search" && node.kind==Policy.Role.SEARCH_FIELD
                if((!node.unsafe && known.size<=1 && (exact || semanticId || field)) || readOnly)node else null
            }
            val hit=matches.singleOrNull() ?: return Answer(if(matches.size>1)"Several controls match" else "No unique visible match")
            val position=AgentGuidePosition.describe(hit.box,page.frame)
            return Answer((key?:"Control")+" · "+position,hit.box)
        }
        val controls=choices.mapNotNull { category(clean(it.label)) }.toMutableSet()
        if(nodes.any { it.kind==Policy.Role.SEARCH_FIELD })controls.add("Search")
        val count=nodes.count { it.tap && !it.edit }
        val details=mutableListOf<String>()
        if(nodes.any { it.kind==Policy.Role.LIST })details.add("List")
        if(count>0)details.add(if(count==1)"1 button" else "$count buttons")
        if(nodes.any { it.kind==Policy.Role.TOGGLE })details.add("Toggle")
        if(controls.isNotEmpty())details.add(controls.take(4).joinToString(", "))
        return Answer(details.joinToString(" · ").ifEmpty { "No readable controls" })
    }
}
