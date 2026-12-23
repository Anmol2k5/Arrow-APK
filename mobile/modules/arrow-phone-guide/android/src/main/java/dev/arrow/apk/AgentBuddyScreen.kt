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
        "Search" to setOf("search","search box","search field","search bar","खोज","सर्च","खोजें"),
        "Menu" to setOf("menu","open menu","more options","मेन्यू","मेनू"),
        "Home" to setOf("home","होम"),
        "Back" to setOf("back","navigate up","वापस","बैक"),
        "Settings" to setOf("settings","सेटिंग","सेटिंग्स"),
        "Profile" to setOf("profile","प्रोफाइल"),
        "Filters" to setOf("filter","filters","फिल्टर"),
        "Next" to setOf("next","आगे"),
        "Play" to setOf("play","प्ले"),
        "Pause" to setOf("pause","पॉज़"),
        "Library" to setOf("library","लाइब्रेरी")
    )
    private fun clean(s:String)=s.trim().lowercase(Locale.ROOT).replace(Regex(" +")," ")
    private fun category(label:String)=names.entries.firstOrNull { label in it.value }?.key
    data class Question(val target:String?,val shape:InkShape=InkShape.POINT)
    data class Answer(val text:String, val box:Policy.Box?=null)

    @JvmStatic fun parse(raw:String?):Question? {
        if(raw==null || raw.length>120 || raw.any { it.isISOControl() })return null
        val text=clean(raw).trimEnd('.','?','!','।').replaceFirst(Regex("^(hey arrow|हे एरो)[, ]+"),"")
        if(text in overview)return Question(null)
        val mark=parseMark(text.removeSuffix(" button"),::guideLabel)
        if(mark?.label!=null && Policy.permittedLabel(mark.label))return Question(mark.label,mark.shape)
        val target=(where.matchEntire(text) ?: kahan.matchEntire(text))?.groupValues?.get(1) ?: return null
        if(guideLabel(target)==null || target.length !in 2..48 || !Policy.permittedLabel(target))return null
        return Question(target)
    }

    fun answer(page:Policy.Page,question:Question):Answer? {
        if(!Policy.allowedPackage(page.pkg) || page.context.multiWindow || page.context.keyboardVisible ||
            page.nodes.any { it.kind==Policy.Role.DIALOG || it.edit && it.kind!=Policy.Role.SEARCH_FIELD })return null
        val nodes=page.nodes.filter { !it.unsafe && it.enabled }
        val choices=page.targets.filter { "tap" in it.verbs && guideLabel(it.label)!=null }
        val wanted=question.target
        if(wanted!=null){
            val key=category(wanted)
            // Fail closed if different aliases include hidden duplicates that the
            // action policy already excluded from its unique-target list.
            val direct=nodes.count { node->node.tap && !node.edit && node.labels.any {
                if(key==null)clean(it)==wanted else category(clean(it))==key
            } }
            if(direct>1)return Answer("No unique visible match")
            val matches=choices.filter {
                val label=clean(it.label)
                if(key==null)label==wanted else category(label)==key
            }.map { page.nodes[it.index] }.toMutableList()
            if(key=="Search")matches.addAll(nodes.filter { it.kind==Policy.Role.SEARCH_FIELD })
            val hit=matches.singleOrNull() ?: return Answer("No unique visible match")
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
