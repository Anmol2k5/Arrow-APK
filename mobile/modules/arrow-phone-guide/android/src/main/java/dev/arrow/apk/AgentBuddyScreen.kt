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
        "Camera" to setOf("camera","कैमरा"),
        "Gallery" to setOf("gallery","photos","गैलरी","फ़ोटो","फोटो"),
        "Microphone" to setOf("microphone","mic","माइक","माइक्रोफ़ोन"),
        "Refresh" to setOf("refresh","reload","रीफ़्रेश"),
        "Fullscreen" to setOf("fullscreen","full screen","फुल स्क्रीन"),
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
        "camera_button" to "Camera","camera_icon" to "Camera","gallery_button" to "Gallery",
        "microphone_button" to "Microphone","mic_button" to "Microphone","refresh_button" to "Refresh",
        "play_button" to "Play","pause_button" to "Pause","fullscreen_button" to "Fullscreen",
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
    enum class Detail { LOADING, SELECTED_TAB, SCROLL_REGION, FIRST_RESULT, SECOND_RESULT, FIRST_VIDEO, SECOND_VIDEO }
    data class Question(val target:String?,val shape:InkShape=InkShape.POINT,val region:String?=null,
                        val detail:Detail?=null,val hindi:Boolean=false)
    // Commands are user input only, never read from the observed screen.
    private val detailQuestions=buildMap<String,Pair<Detail,Boolean>> {
        fun phrases(type:Detail,hindi:Boolean,vararg inputs:String) { for(i in inputs)put(i,type to hindi) }
        phrases(Detail.LOADING,false,"is this screen loading","is it still loading","is this page loading","is it loading")
        phrases(Detail.LOADING,true,"kya ye load ho raha hai","abhi load ho raha hai","अभी लोड हो रहा है","क्या यह लोड हो रहा है")
        phrases(Detail.SELECTED_TAB,false,"which tab is selected","what tab am i on","which tab is active")
        phrases(Detail.SELECTED_TAB,true,"kaunsa tab selected hai","konsa tab khula hai","कौन सा टैब खुला है","कौन सा टैब चुना है")
        phrases(Detail.SCROLL_REGION,false,"where can i scroll","what can i scroll","show me the scrolling area")
        phrases(Detail.SCROLL_REGION,true,"kahan scroll kar sakta hu","scroll kahan karu","स्क्रॉल कहाँ करूँ","कहाँ स्क्रॉल कर सकता हूँ")
    }
    private val ordinals=mapOf(
        "first result" to Detail.FIRST_RESULT,"second result" to Detail.SECOND_RESULT,
        "first video" to Detail.FIRST_VIDEO,"second video" to Detail.SECOND_VIDEO,
        "pehla result" to Detail.FIRST_RESULT,"dusra result" to Detail.SECOND_RESULT,
        "pehla video" to Detail.FIRST_VIDEO,"dusra video" to Detail.SECOND_VIDEO,
        "पहला नतीजा" to Detail.FIRST_RESULT,"दूसरा नतीजा" to Detail.SECOND_RESULT,
        "पहला वीडियो" to Detail.FIRST_VIDEO,"दूसरा वीडियो" to Detail.SECOND_VIDEO)
    private val tabIds=mapOf("home_tab" to "Home","library_tab" to "Library","profile_tab" to "Profile",
        "search_tab" to "Search","photos_tab" to "Photos","videos_tab" to "Videos","music_tab" to "Music",
        "explore_tab" to "Explore","history_tab" to "History","albums_tab" to "Albums")
    private val hindiNames=mapOf("Home" to "होम","Library" to "लाइब्रेरी","Profile" to "प्रोफ़ाइल",
        "Search" to "खोज","Photos" to "फ़ोटो","Videos" to "वीडियो","Music" to "संगीत",
        "Explore" to "एक्सप्लोर","History" to "इतिहास","Albums" to "एल्बम")
    private fun tabKind(label:String)=category(clean(label))?.let { if(it=="Gallery")"Photos" else it } ?:
        hindiNames.entries.firstOrNull { clean(label)==clean(it.key) || clean(label)==it.value }?.key
    private fun isTab(n:Policy.Node,page:Policy.Page):Boolean {
        val cls=n.role
        return (idKey(n.id) in tabIds || cls=="android.app.ActionBar\$Tab" ||
            cls=="android.widget.TabWidget\$TabView" || page.nodes.any {
                it.role=="android.widget.TabWidget" && n.path.substringBeforeLast('/',"")==it.path && page.readable(it) })
    }
    private fun structural(page:Policy.Page,q:Question):Answer? {
        val type=q.detail ?: return null
        val nodes=page.nodes.filter { page.readable(it) && it.enabled && it.box.overlaps(page.frame) }
        fun say(en:String,hi:String,box:Policy.Box?=null)=Answer(if(q.hindi)hi else en,box)
        return when(type) {
            Detail.FIRST_RESULT,Detail.SECOND_RESULT,Detail.FIRST_VIDEO,Detail.SECOND_VIDEO -> {
                val video=type==Detail.FIRST_VIDEO || type==Detail.SECOND_VIDEO
                val second=type==Detail.SECOND_RESULT || type==Detail.SECOND_VIDEO
                val row=page.indexedRow(if(second)1 else 0,video)
                if(row==null)say("I couldn't verify that row in a visible indexed list.","दिख रही सूची में उस पंक्ति की पुष्टि नहीं हुई।")
                else say("The app identifies this as its ${if(second)"second" else "first"} ${if(video)"video" else "result"}. Nothing opened.",
                    "ऐप की सूची में यह ${if(second)"दूसरा" else "पहला"} ${if(video)"वीडियो" else "नतीजा"} है। कुछ नहीं खोला गया।",row.box)
            }
            Detail.LOADING -> {
                val progress=nodes.filter { it.role=="android.widget.ProgressBar" }
                when {
                    progress.any { it.announcesLoading } -> say("The app marks a progress indicator as loading.","ऐप का प्रगति संकेतक लोडिंग दिखा रहा है।")
                    progress.isNotEmpty() -> say("A progress indicator is visible. It doesn't say whether the page is loading.","प्रगति संकेतक दिख रहा है, लेकिन इससे पेज लोड होने की पुष्टि नहीं होती।")
                    else -> say("No readable loading indicator. I can't confirm the page is ready.","लोडिंग का कोई स्पष्ट संकेत नहीं मिला। पेज तैयार है या नहीं, इसकी पुष्टि नहीं हुई।")
                }
            }
            Detail.SCROLL_REGION -> {
                val areas=nodes.filter { it.scrollable && it.kind==Policy.Role.LIST }
                when(areas.size){
                    0 -> say("No readable scroll area.","स्क्रॉल करने का कोई स्पष्ट हिस्सा नहीं मिला।")
                    1 -> {
                        val area=areas.single()
                        val where=AgentGuidePosition.describe(area.box,page.frame)
                        val axis=when(area.collection) {
                            Policy.CollectionAxis.VERTICAL -> "vertical"
                            Policy.CollectionAxis.HORIZONTAL -> "horizontal"
                            else -> if(area.role=="android.widget.HorizontalScrollView")"horizontal"
                                    else if(area.role=="android.widget.ScrollView")"vertical" else ""
                        }
                        val direction=when(axis){"horizontal"->"दाएँ या बाएँ";"vertical"->"ऊपर या नीचे";else->""}
                        say("The app exposes a ${if(axis.isEmpty())"" else "$axis "}scroll area in the $where.",
                            "निशान वाले हिस्से में ${if(direction.isEmpty())"" else "$direction "}स्क्रॉल कर सकते हैं।",area.box)
                    }
                    else -> say("There are ${areas.size} scroll areas. No single area marked.","स्क्रॉल करने के ${areas.size} हिस्से हैं। एक हिस्सा नहीं चुन पाया।")
                }
            }
            Detail.SELECTED_TAB -> {
                // Selection needs tab semantics plus the selected state. A bold label, an
                // arbitrary selected card or a resource ID alone proves no selection.
                val tabs=nodes.filter { it.selected && isTab(it,page) }
                when(tabs.size) {
                    0 -> say("The app doesn't identify a selected tab.","ऐप ने चयनित टैब की पहचान नहीं बताई।")
                    1 -> {
                        val tab=tabs.single()
                        val descendants=page.nodes.filter { it.path.startsWith(tab.path+"/") }
                        val names=(tab.labels+descendants.flatMap { it.labels })
                        val known=names.map(::tabKind)
                        val idName=tabIds[idKey(tab.id)]
                        val canonical=(if(descendants.any { !page.readable(it) || it.edit || it.tap } ||
                            known.any { it==null } || (known+listOfNotNull(idName)).distinct().size!=1)null
                            else idName ?: known.firstOrNull())?.takeIf { it in hindiNames }
                        if(canonical!=null) say("Selected tab: $canonical.","चयनित टैब: ${hindiNames.getValue(canonical)}।",tab.box)
                        else say("The app marks this tab as selected; I couldn't verify its name.","ऐप ने इस टैब को चुना हुआ दिखाया है, नाम की पुष्टि नहीं हुई।",tab.box)
                    }
                    else -> say("More than one tab is marked selected. I can't identify just one.","एक से ज़्यादा टैब चुने हुए दिखे। किसी एक की पुष्टि नहीं हुई।")
                }
            }
        }
    }
    data class Answer(val text:String, val box:Policy.Box?=null,val missing:Boolean=false)

    // Only these public locator names can enter the one-window visual fallback.
    private val visualNames=setOf("Search","Menu","Home","Back","Settings","Next","Play","Pause",
        "Camera","Gallery","Microphone","Refresh","Fullscreen")
    fun visualName(question:Question):String? {
        if(question.region!=null)return null
        val name=question.target?.let(::clean) ?: return null
        if(name=="more options")return "More options"
        return category(name)?.takeIf { it in visualNames }
    }

    // Keep this decision in the local guide. No inferred shape is ever an executable target.
    fun iconNodes(page:Policy.Page):List<Policy.Node> {
        if(page.context.multiWindow || page.context.keyboardVisible || !Policy.allowedPackage(page.pkg) ||
            page.nodes.any { it.unsafe || it.kind in setOf(Policy.Role.DIALOG,Policy.Role.WEB_CONTENT,Policy.Role.OTHER_FIELD) })
            return emptyList()
        return page.nodes.filter { n ->
            n.tap && n.enabled && n.kind==Policy.Role.BUTTON && n.labels.isEmpty() && n.guideOnlyName==null &&
                ids[idKey(n.id)]==null && n.box.overlaps(page.frame) &&
                page.nodes.none { child -> child.path.startsWith(n.path+"/") &&
                    (child.edit || child.tap || child.labels.isNotEmpty()) }
        }.takeIf { it.size in 1..12 }.orEmpty()
    }

    fun fallback(page:Policy.Page,question:Question):String? {
        val name=visualName(question) ?: return null
        if(answer(page,question)?.missing!=true || iconNodes(page).isEmpty())return null
        return name
    }

    @JvmStatic fun parse(raw:String?):Question? {
        if(raw==null || raw.length>120 || raw.any { it.isISOControl() })return null
        val text=clean(raw).trimEnd('.','?','!','।').replaceFirst(Regex("^(hey arrow|हे एरो)[, ]+"),"")
        detailQuestions[text]?.let { return Question(null,detail=it.first,hindi=it.second) }
        if(text in overview)return Question(null)
        val scoped=text.removePrefix("is screen par ").removePrefix("is screen pe ").removePrefix("इस स्क्रीन पर ")
        val locator=scoped.replaceFirst(Regex("^find (?!the )(?=.+ (?:icon|आइकन)$)"),"find the ")
        val mark=parseMark(locator.removeSuffix(" button"),::guideLabel)
        val label=mark?.label ?: (where.matchEntire(locator) ?: kahan.matchEntire(locator))?.groupValues?.get(1) ?: return null
        val positions=mapOf("top right " to "upper right","top left " to "upper left",
            "bottom right " to "lower right","bottom left " to "lower left")
        val position=positions.keys.firstOrNull { label.startsWith(it) }
        val rawTarget=label.removePrefix(position.orEmpty())
        ordinals[rawTarget]?.let { ordinal->
            if(position!=null)return null // never mix a positional guess with an index
            return Question(null,mark?.shape ?: InkShape.POINT,detail=ordinal,
                hindi=!(rawTarget.startsWith("first ") || rawTarget.startsWith("second ")))
        }
        val base=rawTarget.removeSuffix(" icon").removeSuffix(" आइकन").removeSuffix(" आइकॉन")
        val target=if(category(base) in visualNames)base else rawTarget
        if(guideLabel(target)==null || target.length !in 2..48 ||
            !Policy.permittedLabel(target) && category(target)!="Download")return null
        return Question(target,mark?.shape ?: InkShape.POINT,position?.let(positions::get))
    }

    private fun nodesForGuide(page:Policy.Page)=page.nodes.filter { n->
        n.enabled && (n.tap || n.kind==Policy.Role.SEARCH_FIELD) &&
            (!n.unsafe || n.guideOnlyName=="Download") && !page.hiddenByAncestor(n) && n.box.overlaps(page.frame)
    }

    fun answer(page:Policy.Page,question:Question):Answer? {
        if(!Policy.allowedPackage(page.pkg) || page.context.multiWindow || page.context.keyboardVisible)return null
        if(page.dialogVisible)return if(question.target!=null)null else Answer(if(question.hindi)
            "ऐप में संवाद खुला है। उसके विकल्प खुद जाँचें।" else "An app dialog is open. Review it yourself before continuing.")
        if(page.nodes.any { it.edit && it.kind!=Policy.Role.SEARCH_FIELD })return null
        if(question.detail!=null)return structural(page,question)
        val nodes=page.nodes.filter { page.readable(it) && it.enabled }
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
            val hit=matches.singleOrNull() ?: return Answer(if(matches.size>1)"Several controls match" else "No unique visible match",missing=matches.isEmpty())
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
