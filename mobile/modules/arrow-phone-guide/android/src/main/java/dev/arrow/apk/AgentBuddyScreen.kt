package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import java.util.Locale

/** Local questions only. Screen labels are compared as data and never copied to the reply. */
internal object AgentBuddyScreen {
    private val overview = setOf("what is on my screen","what's on my screen","what is on this screen",
        "what's on this screen","describe this screen","describe screen","read screen","read this screen","explain this screen",
        "what do you see","is screen pe kya hai","screen pe kya hai","is screen par kya hai",
        "इस स्क्रीन पर क्या है","इस स्क्रीन पे क्या है","स्क्रीन पर क्या है","स्क्रीन पे क्या है")
    private val where = Regex("""(?:where is|where are|where's|find the|show me the|point to|locate) (?:the )?(.+?)(?: button)?""")
    private val kahan = Regex("""(.+?)(?: button| बटन)? (?:kahan|kaha|कहाँ|कहां) (?:hai|है)""")
    private val names = linkedMapOf(
        "Search" to setOf("search","search box","search field","search bar","search icon","search button","magnifying glass",
            "magnifier","khojne wala","khojne wala button","खोज","सर्च","खोजें","खोजने वाला","आवर्धक काँच"),
        "Menu" to setOf("menu","open menu","मेन्यू","मेनू"),
        "More options" to setOf("more options","overflow","overflow menu","three dots","three-dot menu",
            "3 dots","3 dot menu","teen dot","teen dots","aur vikalp","और विकल्प","तीन बिंदु","तीन डॉट"),
        "Camera" to setOf("camera","कैमरा"),
        "Gallery" to setOf("gallery","photos","गैलरी","फ़ोटो","फोटो"),
        "Microphone" to setOf("microphone","mic","माइक","माइक्रोफ़ोन"),
        "Refresh" to setOf("refresh","reload","रीफ़्रेश"),
        "Fullscreen" to setOf("fullscreen","full screen","फुल स्क्रीन"),
        "Home" to setOf("home","होम"),
        "Back" to setOf("back","navigate up","वापस","बैक"),
        "Settings" to setOf("settings","सेटिंग","सेटिंग्स"),
        "Profile" to setOf("profile","profile button","प्रोफाइल","प्रोफ़ाइल","प्रोफ़ाइल बटन"),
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
        "menu" to "Menu","overflow_menu" to "More options","more_options" to "More options",
        "more_button" to "More options","overflow_button" to "More options","action_overflow" to "More options",
        "profile_tab" to "Profile","profile_button" to "Profile","home_tab" to "Home",
        "nav_back" to "Back","back_button" to "Back","settings_button" to "Settings",
        "camera_button" to "Camera","camera_icon" to "Camera","gallery_button" to "Gallery",
        "microphone_button" to "Microphone","mic_button" to "Microphone","refresh_button" to "Refresh",
        "play_button" to "Play","pause_button" to "Pause","fullscreen_button" to "Fullscreen",
        "download" to "Download","download_button" to "Download","download_icon" to "Download","action_download" to "Download"
    )
    private fun idKey(id:String)=id.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"),"_").lowercase(Locale.ROOT)
    // Local guide evidence only. A decorative child can identify its clickable parent
    // only when it is the sole contained glyph, with an app-owned, exact semantic ID.
    private val glyphId=Regex("""(?:ic|icon|btn|action|nav)_(search|home|back|settings|profile|camera|refresh|library|filters|menu|play|pause)(?:_24dp)?""")
    private fun glyphName(node:Policy.Node):String? {
        if(!node.appOwnedId || node.foreignResource || node.clippedAtWindow || node.unsafe ||
            !node.enabled || node.checked!=null || node.edit || node.labels.isNotEmpty())return null
        val id=idKey(node.id)
        return ids[id] ?: glyphId
            .matchEntire(id)?.groupValues?.get(1)?.let(::category)
    }
    private fun inferredIcon(node:Policy.Node,children:List<Policy.Node>):String? {
        if(node.kind!=Policy.Role.BUTTON || node.foreignResource || node.clippedAtWindow ||
            node.unsafe || node.checked!=null || node.labels.isNotEmpty())return null
        if(children.isEmpty())return glyphName(node)
        val child=children.singleOrNull() ?: return null
        if(child.tap || child.role.substringAfterLast('.')!="ImageView" ||
            child.box.left>=child.box.right || child.box.top>=child.box.bottom || child.box.left<node.box.left || child.box.right>node.box.right ||
            child.box.top<node.box.top || child.box.bottom>node.box.bottom)return null
        val name=glyphName(child) ?: return null
        val parent=ids[idKey(node.id)] ?: glyphName(node)
        return name.takeIf{parent==null || parent==it}
    }
    // Download is safe to locate but not safe to dispatch as a task tap.
    fun readOnlyName(raw:List<String>,id:String):String? {
        val name="Download"
        if(raw.isEmpty() && id.isEmpty())return null
        return name.takeIf { (id.isEmpty() || ids[idKey(id)]==name) &&
            raw.all { Policy.clean(it.trim())!=null && category(clean(it))==name } }
    }
    enum class Detail { HEADING_BUTTON, HEADING_SEARCH, VISIBLE_RESULT,VISIBLE_VIDEO,LOADING, SELECTED_TAB, SCROLL_REGION, FIRST_RESULT, SECOND_RESULT, FIRST_VIDEO, SECOND_VIDEO, LATEST_VIDEO, DIAGNOSE, NEXT_HINT, SCREEN_KIND, PREVIOUS_TAB, NEXT_TAB, BELOW_SELECTED, EXPAND_SECTION, COLLAPSE_SECTION }
    data class Question(val target:String?,val shape:InkShape=InkShape.POINT,val region:String?=null,
                        val detail:Detail?=null,val hindi:Boolean=false,val ordinal:Int?=null,val headingName:String?=null)
    // Commands are user input only, never read from the observed screen.
    private val detailQuestions=buildMap<String,Pair<Detail,Boolean>> {
        fun phrases(type:Detail,hindi:Boolean,vararg inputs:String) { for(i in inputs)put(i,type to hindi) }
        phrases(Detail.PREVIOUS_TAB,false,"where is the previous tab","point to the previous tab")
        phrases(Detail.PREVIOUS_TAB,true,"pichla tab kahan hai","पिछला टैब कहाँ है")
        phrases(Detail.NEXT_TAB,false,"where is the next tab","point to the next tab")
        phrases(Detail.NEXT_TAB,true,"agla tab kahan hai","अगला टैब कहाँ है")
        phrases(Detail.BELOW_SELECTED,false,"where is the item below the selected one","point to the row below the selected one")
        phrases(Detail.BELOW_SELECTED,true,"chune hue item ke neeche kya hai","चुनी हुई पंक्ति के नीचे कौन सी है")
        phrases(Detail.SCREEN_KIND,false,"what kind of screen is this","which screen am i on","what page am i on")
        phrases(Detail.SCREEN_KIND,true,"ye kaunsi screen hai","main kis screen par hoon","यह कौन सी स्क्रीन है","मैं किस स्क्रीन पर हूँ")
        phrases(Detail.DIAGNOSE,false,"why is this not working","why isn't this working","what went wrong","what is wrong on this screen")
        phrases(Detail.DIAGNOSE,true,"ye kyun nahi chal raha","kya problem hai","यह क्यों नहीं चल रहा","क्या समस्या है")
        phrases(Detail.NEXT_HINT,false,"what should i do next","what can i do next","what can i do on this screen")
        phrases(Detail.NEXT_HINT,true,"ab kya karu","ab kya karun","अब क्या करूँ","अब क्या करूं")
        phrases(Detail.LATEST_VIDEO,false,"which one is the latest video","where is the latest video","point to the latest video")
        phrases(Detail.LATEST_VIDEO,true,"latest video kaunsa hai","latest video kahan hai","नया वीडियो कहाँ है","सबसे नया वीडियो कौन सा है")
        phrases(Detail.LOADING,false,"is this screen loading","is it still loading","is this page loading","is it loading")
        phrases(Detail.LOADING,true,"kya ye load ho raha hai","abhi load ho raha hai","अभी लोड हो रहा है","क्या यह लोड हो रहा है")
        phrases(Detail.SELECTED_TAB,false,"which tab is selected","what tab am i on","which tab is active")
        phrases(Detail.SELECTED_TAB,true,"kaunsa tab selected hai","konsa tab khula hai","कौन सा टैब खुला है","कौन सा टैब चुना है")
        phrases(Detail.EXPAND_SECTION,false,"what can i expand","where is the expand control","show me the expand button")
        phrases(Detail.EXPAND_SECTION,true,"kya expand kar sakta hu","expand button kahan hai","विस्तार बटन कहाँ है")
        phrases(Detail.COLLAPSE_SECTION,false,"what can i collapse","where is the collapse control","show me the collapse button")
        phrases(Detail.COLLAPSE_SECTION,true,"collapse button kahan hai","कौन सा भाग समेट सकता हूँ","समेटने का बटन कहाँ है")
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
    // Distinguish logical rank from visible rank: never interpret a scrolled list's
    // first on-screen entry as the app's first result. Only explicit visibility
    // wording enters this guide-only resolver; other existing commands are unchanged.
    private val countWords=listOf(
        setOf("first","pehla","पहला"),setOf("second","dusra","doosra","दूसरा"),setOf("third","teesra","तीसरा"),
        setOf("fourth","chautha","चौथा"),setOf("fifth","paanchwa","पाँचवाँ"),setOf("sixth","chhatha","छठा"),
        setOf("seventh","saatwa","सातवाँ"),setOf("eighth","aathwa","आठवाँ"),setOf("ninth","nauwa","नौवाँ"),setOf("tenth","daswa","दसवाँ"))
    private fun visibleOrdinal(label:String):Pair<Detail,Int>? {
        val match=Regex("""(?iu)^([\p{L}\p{M}\p{N}]{1,16}) (?:fully visible|visible|dikh raha|dikhne wala|दिख रहा|दिखने वाला) (result|video|नतीजा|वीडियो)$""")
            .matchEntire(label) ?: return null
        val number=match.groupValues[1]
        val index=countWords.indexOfFirst{number in it}.takeIf{it>=0} ?: (1..10).firstOrNull{i->
            val suffix=when(i){1->"st";2->"nd";3->"rd";else->"th"}
            number==i.toString() || number==i.toString()+suffix ||
                number==i.toString().map{(0x0966+(it-'0')).toChar()}.joinToString("")
        }?.minus(1) ?: return null
        return (if(match.groupValues[2] in setOf("video","वीडियो"))Detail.VISIBLE_VIDEO else Detail.VISIBLE_RESULT) to index
    }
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
            Detail.EXPAND_SECTION,Detail.COLLAPSE_SECTION -> {
                val expand=type==Detail.EXPAND_SECTION
                val hit=page.disclosure(expand)?.let(page::element)
                if(hit==null)say("I can't identify a single section with that control. Nothing marked.",
                    "एक ही स्पष्ट नियंत्रण नहीं मिला। कुछ चिह्नित नहीं किया।")
                else if(expand)say("This section reports an Expand control. Nothing opened.",
                    "यहाँ विस्तार का नियंत्रण है। कुछ खोला नहीं।",hit.region)
                else say("This section reports a Collapse control. Nothing changed.",
                    "यहाँ समेटने का नियंत्रण है। कोई बदलाव नहीं किया।",hit.region)
            }
            Detail.HEADING_BUTTON,Detail.HEADING_SEARCH -> {
                val relation=if(type==Detail.HEADING_BUTTON)Policy.HeadingRelation.BUTTON_BESIDE else Policy.HeadingRelation.SEARCH_BELOW
                val hit=page.atHeading(relation,q.headingName)?.let(page::element)
                if(hit==null)say("I couldn't identify one matching control and heading in the same section. Nothing marked.",
                    "एक ही हिस्से में शीर्षक और उससे जुड़ा एक स्पष्ट नियंत्रण नहीं मिला। निशान नहीं लगाया।")
                else if(type==Detail.HEADING_BUTTON)say("This is the button beside the heading. Its function isn't verified. Nothing pressed.",
                    "शीर्षक के पास यह बटन है। इसका काम सत्यापित नहीं है। बटन नहीं दबाया।",hit.region)
                else say("This is the reported search field below the heading. Nothing entered.",
                    "शीर्षक के नीचे यह खोज फ़ील्ड है। कुछ नहीं लिखा गया।",hit.region)
            }
            Detail.VISIBLE_RESULT,Detail.VISIBLE_VIDEO -> {
                val pos=q.ordinal
                val hit=pos?.let{page.visibleRow(it,type==Detail.VISIBLE_VIDEO)}?.let(page::element)
                if(hit==null)say("I can't establish that visible row in a single ordered list. Nothing marked.",
                    "एक ही क्रमबद्ध सूची में उस दिख रही पंक्ति की पुष्टि नहीं हुई। निशान नहीं लगाया।")
                else say("This is visible row ${checkNotNull(pos)+1} among the fully reported rows. Its overall result rank is not verified. Nothing opened.",
                    "दिख रही पूरी पंक्तियों में यह ${checkNotNull(pos)+1}वीं है। पूरी सूची में इसका क्रम सत्यापित नहीं है। कुछ नहीं खोला गया।",hit.region)
            }
            Detail.PREVIOUS_TAB,Detail.NEXT_TAB,Detail.BELOW_SELECTED -> {
                val vertical=type==Detail.BELOW_SELECTED
                val delta=if(type==Detail.PREVIOUS_TAB)-1 else 1
                val hit=page.neighbourOfSelection(if(vertical)Policy.CollectionAxis.VERTICAL else Policy.CollectionAxis.HORIZONTAL,delta)
                    ?.let(page::element)
                if(hit==null)say("I need one selected item and a clear adjacent item in the same indexed list. Nothing marked.",
                    "एक ही सूची में चुनी हुई और उससे लगी पंक्ति या टैब स्पष्ट नहीं है। निशान नहीं लगाया।")
                else if(vertical)say("This is the indexed row below the selection. Nothing opened.",
                    "यह चयन के नीचे की पंक्ति है। कुछ खोला नहीं गया।",hit.region)
                else if(delta<0)say("This is the previous tab in the app’s reported order. Nothing opened.",
                    "ऐप के क्रम में यह पिछला टैब है। कुछ खोला नहीं गया।",hit.region)
                else say("This is the next tab in the app’s reported order. Nothing opened.",
                    "ऐप के क्रम में यह अगला टैब है। कुछ खोला नहीं गया।",hit.region)
            }
            Detail.SCREEN_KIND -> {
                val s=page.scene
                val label=when(s.role){
                    Policy.ScreenRole.CHANNEL -> "channel" to "चैनल"
                    Policy.ScreenRole.MEDIA_PLAYER -> "media player" to "मीडिया प्लेयर"
                    Policy.ScreenRole.SEARCH_RESULTS -> "search results" to "खोज परिणाम"
                    Policy.ScreenRole.SEARCH -> "search" to "खोज"
                    Policy.ScreenRole.HOME -> "home" to "होम"
                    Policy.ScreenRole.PROFILE -> "profile" to "प्रोफ़ाइल"
                    Policy.ScreenRole.DETAILS -> "details" to "विवरण"
                    Policy.ScreenRole.SETTINGS -> "app settings" to "ऐप सेटिंग्स"
                    Policy.ScreenRole.MAP -> "map" to "नक्शा"
                    Policy.ScreenRole.CAMERA -> "camera preview" to "कैमरा प्रीव्यू"
                    Policy.ScreenRole.GALLERY -> "photo gallery" to "गैलरी"
                    Policy.ScreenRole.ERROR -> "app-reported error" to "ऐप की बताई त्रुटि"
                    else -> null
                }
                when {
                    s.role==Policy.ScreenRole.SEARCHABLE_LIST -> say("A search field and an indexed list are in the same section. I can't tell whether these are results for your query.",
                        "एक ही हिस्से में खोज फ़ील्ड और क्रमबद्ध सूची हैं। ये आपकी खोज के नतीजे हैं या नहीं, इसकी पुष्टि नहीं हुई।")
                    label!=null -> say("The visible controls suggest a ${label.first} screen.",
                        "दिख रहे नियंत्रणों के अनुसार यह ${label.second} स्क्रीन लगती है।")
                    s.role==Policy.ScreenRole.EMPTY -> say("The app reports no results. I can't verify which search produced that state.",
                        "ऐप कोई नतीजे नहीं दिखा रहा। यह किस खोज का नतीजा है, इसकी पुष्टि नहीं हुई।")
                    s.role==Policy.ScreenRole.LOADING -> say("The app marks this screen as loading.","ऐप लोडिंग दिखा रहा है।")
                    s.role==Policy.ScreenRole.LIST -> say("I can identify an indexed list, but not the type of page.",
                        "क्रमबद्ध सूची दिख रही है, पर पेज का प्रकार स्पष्ट नहीं है।")
                    Policy.Basis.AMBIGUOUS in s.evidence -> say("The visible controls suggest different page types. I can't distinguish one.",
                        "नियंत्रण अलग-अलग पेज के संकेत दे रहे हैं। प्रकार स्पष्ट नहीं है।")
                    else -> say("There isn't enough public screen evidence to identify this page.",
                        "इस पेज की पहचान के लिए पर्याप्त सार्वजनिक संकेत नहीं हैं।")
                }
            }
            Detail.LATEST_VIDEO -> {
                val row=latestVisibleRow(page,nodes)
                if(row!=null)say("This is the first visible entry in the list marked Videos with Latest selected. I haven't verified its upload time.",
                    "वीडियो सूची में नवीनतम क्रम चुना है। यह उसकी पहली पंक्ति है। अपलोड समय की पुष्टि नहीं हुई।",row.box)
                else say("I need a visible Videos list with Latest selected and a clear first video row. I won't guess from its position.",
                    "नवीनतम क्रम और वीडियो की पहली पंक्ति की पुष्टि नहीं हुई। केवल जगह देखकर अनुमान नहीं लगाऊँगा।")
            }
            Detail.DIAGNOSE,Detail.NEXT_HINT -> {
                // The app's explicit status, not the actual cause of a failure. No text
                // from a card, field, button, arbitrary alert or article is echoed.
                val states=nodes.mapNotNull { statusKind(it,page) }.distinct()
                val loading=nodes.any { it.role=="android.widget.ProgressBar" && it.announcesLoading }
                val retry=nodes.singleOrNull { it.tap && !it.edit && idKey(it.id) in retryIds &&
                    it.labels.isNotEmpty() && it.labels.all { l -> clean(l) in retryLabels } &&
                    page.nodes.none { c->c.path.startsWith(it.path+"/") } }
                when {
                    states.size>1 || states.isNotEmpty() && loading->say("The app shows conflicting status signals. Wait for the screen to settle, then ask again.",
                        "स्क्रीन पर अलग-अलग स्थिति संकेत हैं। थोड़ा रुककर फिर पूछें।")
                    loading->say("The app marks this screen as loading. Wait for a change before repeating a step.",
                        "ऐप लोडिंग दिखा रहा है। कदम दोहराने से पहले स्क्रीन बदलने दें।")
                    states.isNotEmpty()->{
                        val (en,hi)=when(states.single()){
                            "offline"->"The app reports no connection; I can't independently check the network." to "ऐप कनेक्शन नहीं दिखा रहा। नेटवर्क की अलग से पुष्टि नहीं हुई।"
                            "empty"->"The app reports no results. Check the search words before trying again." to "ऐप के अनुसार नतीजे नहीं मिले। दोबारा खोजने से पहले शब्द जाँचें।"
                            else->"The app reports a loading error; its cause isn't visible." to "ऐप लोडिंग की त्रुटि दिखा रहा है। इसका कारण नहीं दिख रहा।"
                        }
                        if(type==Detail.NEXT_HINT && retry!=null && states.single()!="empty")
                            say("$en A Retry button is marked; choose it yourself if appropriate.",
                                "$hi फिर कोशिश का बटन दिखाया है। चाहें तो खुद चुनें।",retry.box)
                        else say(en,hi)
                    }
                    else->say("I can't identify a failure or your next goal from this screen. Ask where to find a specific control.",
                        "स्क्रीन से समस्या या अगला लक्ष्य स्पष्ट नहीं है। किसी खास बटन की जगह पूछें।")
                }
            }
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
    private val retryIds=setOf("retry","retry_button","button_retry","action_retry")
    private val retryLabels=setOf("retry","try again","फिर कोशिश करें","पुनः प्रयास करें")
    private val statusIds=setOf("error_message","error_text","status_message","empty_message","empty_state_text","offline_message")
    private val statuses=mapOf("no internet connection" to "offline","you're offline" to "offline",
        "you are offline" to "offline","इंटरनेट कनेक्शन नहीं है" to "offline","आप ऑफ़लाइन हैं" to "offline",
        "no results" to "empty","no results found" to "empty","कोई परिणाम नहीं मिला" to "empty","कोई नतीजा नहीं मिला" to "empty",
        "couldn't load" to "failed","unable to load" to "failed","could not load results" to "failed",
        "something went wrong" to "failed","लोड नहीं हो सका" to "failed","कुछ गलत हुआ" to "failed")
    private fun statusKind(n:Policy.Node,page:Policy.Page):String? {
        if(n.tap || n.edit || n.row!=null || n.role!="android.widget.TextView" ||
            idKey(n.id) !in statusIds || n.labels.isEmpty())return null
        // An error snippet inside a list item, button or WebView isn't a page status.
        if(page.nodes.any { a->n.path.startsWith(a.path+"/") &&
            (a.tap || a.edit || a.row!=null || a.kind==Policy.Role.LIST || a.kind==Policy.Role.WEB_CONTENT) })return null
        val values=n.labels.map { statuses[clean(it).trimEnd('.','।')] ?: return null }.distinct()
        return values.singleOrNull()
    }
    private val sortChoices=mapOf("latest" to "latest","newest" to "latest","नवीनतम" to "latest",
        "पहले नए" to "latest","popular" to "popular","लोकप्रिय" to "popular",
        "oldest" to "oldest","पुराने" to "oldest")
    private fun latestVisibleRow(page:Policy.Page,nodes:List<Policy.Node>):Policy.Node? {
        if(nodes.any { it.announcesLoading })return null
        val row=page.indexedRow(0,true) ?: return null
        val videoList=nodes.singleOrNull { row.path.startsWith(it.path+"/") &&
            it.collection==Policy.CollectionAxis.VERTICAL } ?: return null
        val rootPath=videoList.path.substringBeforeLast('/',"")
        if(rootPath.isEmpty())return null
        val filters=nodes.filter { n->n.path.startsWith("$rootPath/") && !n.path.startsWith(videoList.path+"/") &&
            n.box.bottom<=videoList.box.top && n.box.left>=page.frame.left && n.box.right<=page.frame.right &&
            n.box.top>=page.frame.top && n.id.let { idKey(it) in setOf("sort_chip","sorting_chip","filter_chip","sort_latest","sort_popular","sort_oldest") } }
        val selected=filters.filter { it.selected || it.checked==true }.singleOrNull() ?: return null
        val owner=selected.path.substringBeforeLast('/',"")
        // Bind the sort controls to this video pane. A filter in another pane,
        // nested ad or unrelated list above this list is not chronology evidence.
        if(owner!=rootPath) {
            if(owner.substringBeforeLast('/',"")!=rootPath)return null
            val group=nodes.singleOrNull { it.path==owner } ?: return null
            if(group.tap || group.edit || group.row!=null ||
                !(group.role=="android.widget.RadioGroup" || idKey(group.id) in setOf(
                  "sort_group","sort_filters","sort_chips","sorting_options","sort_chip_group")))return null
        }
        if(selected.labels.isEmpty() || selected.labels.any { sortChoices[clean(it)]!="latest" } ||
            idKey(selected.id) in setOf("sort_popular","sort_oldest"))return null
        // At least one competing sort option corroborates the selected filter's role,
        // in its own group, not among nested ads or unrelated panels.
        if(filters.none { n-> n!==selected && n.path.substringBeforeLast('/')==selected.path.substringBeforeLast('/') &&
            n.labels.singleOrNull()?.let { sortChoices[clean(it)] in setOf("popular","oldest") }==true })return null
        val contents=page.nodes.filter { it.path==row.path || it.path.startsWith(row.path+"/") }
        if(contents.any { !page.readable(it) || it.edit || it.labels.any { l->clean(l) in
            setOf("ad","ads","sponsored","advertisement","प्रायोजित","विज्ञापन") } ||
            idKey(it.id) in setOf("ad_badge","sponsored_badge","promoted_video","ad_renderer","playlist_renderer","channel_renderer") })return null
        // Positive semantic evidence, not merely the row's ordinal index or title.
        if(contents.none { idKey(it.id) in setOf("video_renderer","video_row","video_item","video_thumbnail") })return null
        return row
    }
    data class Answer(val text:String, val box:Policy.Box?=null,val missing:Boolean=false)

    // Only these public locator names can enter the one-window visual fallback.
    private val visualNames=setOf("Search","Menu","More options","Home","Back","Settings","Next","Play","Pause",
        "Camera","Gallery","Microphone","Refresh","Fullscreen","Profile")
    fun visualName(question:Question):String? {
        if(question.region!=null)return null
        if(question.target=="Blue button")return "Blue button"
        val name=question.target?.let(::clean) ?: return null
        return category(name)?.takeIf { it in visualNames }
    }

    // Keep this decision in the local guide. No inferred shape is ever an executable target.
    // This box is only for a non-interactive guide. Never synthesize a tap target.
    fun iconGuide(page:Policy.Page,label:String):Policy.Box? {
        val key=category(clean(label)) ?: return null
        if(page.nodes.any{it.unsafe || it.edit || it.foreignResource} || page.findText(label))return null
        val bounds=answer(page,Question(clean(label)))?.box ?: return null
        val node=page.nodes.singleOrNull{it.tap && it.box==bounds} ?: return null
        if(!page.readable(node) || node.selected || node.checked!=null || node.row!=null ||
            page.nodes.any{it!==node && it.tap && it.box.overlaps(bounds)})return null
        val children=page.nodes.filter{it.path.startsWith(node.path+"/")}
        return bounds.takeIf{inferredIcon(node,children)==key}
    }

    fun iconNodes(page:Policy.Page):List<Policy.Node> {
        if(page.context.multiWindow || page.context.keyboardVisible || page.loading || !Policy.allowedPackage(page.pkg) ||
            page.nodes.any { it.unsafe || it.kind in setOf(Policy.Role.DIALOG,Policy.Role.WEB_CONTENT,Policy.Role.OTHER_FIELD) })
            return emptyList()
        val candidates=page.nodes.filter { n ->
            n.tap && n.enabled && n.kind==Policy.Role.BUTTON && n.labels.isEmpty() && n.guideOnlyName==null &&
                ids[idKey(n.id)]==null && glyphName(n)==null && n.box.overlaps(page.frame) &&
                page.nodes.none { child -> child.path.startsWith(n.path+"/") &&
                    (child.edit || child.tap || child.labels.isNotEmpty() || glyphName(child)!=null) }
        }
        if(candidates.size !in 1..12 || candidates.any { n->
            n.clippedAtWindow || n.foreignResource || n.indirectAction ||
                !page.readable(n) || page.nodes.any{other->other!==n && other.box.overlaps(n.box) &&
                    (other.tap || other.edit || other.checked!=null || other.indirectAction)}
        })return emptyList()
        return candidates
    }

    /** An affordance for a one-shot *review*, not an executable action list.
     * Withhold the whole lookup if any visible interactive control is obscured,
     * unchecked/private, nested or not a semantic button that can be compared. */
    fun colorButtons(page:Policy.Page):List<Policy.Node> {
        if(page.context.multiWindow || page.context.keyboardVisible || page.dialogVisible || page.loading ||
            !Policy.allowedPackage(page.pkg) || page.nodes.any{it.unsafe || it.edit || it.checked!=null ||
                it.kind==Policy.Role.WEB_CONTENT})return emptyList()
        val taps=page.nodes.filter{it.tap && it.enabled && it.box.overlaps(page.frame)}
        if(taps.size !in 1..12 || taps.any{n->!page.readable(n) || n.kind!=Policy.Role.BUTTON ||
            n.role !in setOf("Button","ImageButton","android.widget.Button","android.widget.ImageButton","android.view.View") ||
            n.clippedAtWindow || n.foreignResource || n.indirectAction ||
            taps.any{o->o!==n && (o.path.startsWith(n.path+"/") || o.box.overlaps(n.box))}})return emptyList()
        return taps
    }

    fun fallback(page:Policy.Page,question:Question):String? {
        val name=visualName(question) ?: return null
        if(answer(page,question)?.missing!=true)return null
        if(name=="Blue button")return name.takeIf { colorButtons(page).isNotEmpty() }
        // A labelled hamburger Menu and an overflow are different controls.
        // Conflicting evidence about a declared overflow must abstain rather
        // than seek another three-dot shape elsewhere in this same window.
        if(name=="More options" && page.nodes.any{n->
            ids[idKey(n.id)]=="More options" || n.labels.any{category(clean(it))=="More options"}})return null
        if(iconNodes(page).isEmpty())return null
        return name
    }

    // Only owner's spoken locator is parsed. The optional heading name is matched
    // locally, never sent to a provider, spoken back, logged or used as an action.
    private val headingLocator=Regex("""(?:where(?: is|'s)|show me|point to|locate) (?:the )?(?:(button) (?:beside|next to)|(search (?:field|box)) (?:below|under)) (?:the )?(?:title|heading)(?: (.+))?""")
    private val headingLocatorHi=Regex("""(?:शीर्षक|हेडिंग|heading|title) (?:के|ke) (?:(पास|paas) (?:वाला |wala )?(?:बटन|button)|(नीचे|neeche) (?:का |वाला |wala )?(?:खोज फ़ील्ड|सर्च बॉक्स|search box))(?: (?:कहाँ है|कहां है|kahan hai|kaha hai|दिखाओ|dikhao))""")
    @JvmStatic fun parse(raw:String?):Question? {
        if(raw==null || raw.length>120 || raw.any { it.isISOControl() })return null
        val text=clean(raw).trimEnd('.','?','!','।').replaceFirst(Regex("^(hey arrow|हे एरो)[, ]+"),"")
        headingLocator.matchEntire(text)?.let { match->
            val name=match.groupValues[3].takeIf(String::isNotEmpty)
            if(name!=null && (guideLabel(name)!=name || !Policy.permittedLabel(name)))return null
            return Question(null,detail=if(match.groupValues[1].isNotEmpty())Detail.HEADING_BUTTON else Detail.HEADING_SEARCH,headingName=name)
        }
        headingLocatorHi.matchEntire(text)?.let { match->
            return Question(null,detail=if(match.groupValues[1].isNotEmpty())Detail.HEADING_BUTTON else Detail.HEADING_SEARCH,hindi=true)
        }
        if(text in setOf("where is the blue button","point to the blue button","blue button kahan hai",
            "नीला बटन कहाँ है","नीले बटन की जगह दिखाओ"))return Question("Blue button",
            hindi=text.contains("kahan") || text.any{it.code in 0x0900..0x097f})
        detailQuestions[text]?.let { return Question(null,detail=it.first,hindi=it.second) }
        if(text in overview)return Question(null,hindi=text.any{it.code in 0x0900..0x097f} || text.startsWith("is screen") || text.startsWith("screen pe"))
        val scoped=text.removePrefix("is screen par ").removePrefix("is screen pe ").removePrefix("इस स्क्रीन पर ")
        val locator=scoped.replaceFirst(Regex("^find (?!the )(?=.+ (?:icon|आइकन)$)"),"find the ")
        val mark=parseMark(locator.removeSuffix(" button"),::guideLabel)
        val label=mark?.label ?: (where.matchEntire(locator) ?: kahan.matchEntire(locator))?.groupValues?.get(1) ?: return null
        val positions=mapOf("top right " to "upper right","top left " to "upper left",
            "bottom right " to "lower right","bottom left " to "lower left")
        val position=positions.keys.firstOrNull { label.startsWith(it) }
        val rawTarget=label.removePrefix(position.orEmpty())
        visibleOrdinal(rawTarget.removePrefix("the "))?.let{ (detail,index)->
            if(position!=null)return null
            return Question(null,mark?.shape ?: InkShape.POINT,detail=detail,
                hindi=text.contains("kahan") || text.contains("kaha") || text.any{it.code in 0x0900..0x097f},
                ordinal=index)
        }
        if(Regex("""(?iu) (?:fully visible|visible|dikh raha|dikhne wala|दिख रहा|दिखने वाला) (?:result|video|नतीजा|वीडियो)$""").containsMatchIn(rawTarget))return null
        ordinals[rawTarget]?.let { ordinal->
            if(position!=null)return null // never mix a positional guess with an index
            return Question(null,mark?.shape ?: InkShape.POINT,detail=ordinal,
                hindi=!(rawTarget.startsWith("first ") || rawTarget.startsWith("second ")))
        }
        val base=rawTarget.removeSuffix(" icon").removeSuffix(" आइकन").removeSuffix(" आइकॉन")
        // Canonicalize only a closed known shape name, including the natural
        // numeric "3 dots". A generic numeric identifier remains ineligible.
        val target=if(category(base.removePrefix("the "))=="More options")"more options"
            else if(category(base) in visualNames)base else rawTarget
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
        page.webOutline?.let { w->
            if(page.nodes.isNotEmpty() || question.target!=null || question.detail!=null)return null
            return Answer(if(question.hindi)
                "एम्बेडेड वेब क्षेत्र: ${w.headings} शीर्षक, ${w.buttons} बटन, ${w.scrollAreas} स्क्रॉल क्षेत्र। पेज का टेक्स्ट नहीं पढ़ा।"
                else "Embedded web area: ${w.headings} headings, ${w.buttons} buttons, ${w.scrollAreas} scroll regions exposed. Page text was not read.")
        }
        if(page.dialogVisible)return if(question.target!=null)null else Answer(if(question.hindi)
            "ऐप में संवाद खुला है। उसके विकल्प खुद जाँचें।" else "An app dialog is open. Review it yourself before continuing.")
        if(page.nodes.any { it.edit && it.kind!=Policy.Role.SEARCH_FIELD })return null
        if(page.loading && (question.target!=null || question.detail !in setOf(null,Detail.LOADING,Detail.SCREEN_KIND,Detail.DIAGNOSE,Detail.NEXT_HINT)))
            return Answer(if(question.hindi)"ऐप अभी लोड हो रहा है। नियंत्रण को अभी चिह्नित नहीं किया।"
                else "The app is loading. No control marked yet.")
        if(question.detail!=null)return structural(page,question)
        if(question.target=="Blue button")return Answer(if(question.hindi)
            "सिर्फ़ लेबल से बटन का रंग पता नहीं चलता।" else "A label alone doesn’t establish a button’s color.",missing=true)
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
                val inferred=inferredIcon(node,descendants)?.takeUnless {
                    page.nodes.any { parent->parent.tap && node.path.startsWith(parent.path+"/") }
                }
                val idName=ids[idKey(node.id)] ?: inferred
                if(descendants.any{glyphName(it)?.let{hint->hint!=key}==true})return@mapNotNull null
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

/** No input or marker authority. The bounded standalone Guide worker publishes only a
 * fresh, stable, independently repeated answer from the originally reviewed window.
 * A new layout first revokes the old mark; it does not move the previous location. */
internal class AgentGuidePublication(private val pkg:String,private val window:Int,
                                     private val geometry:Policy.WindowContext,private val started:Long) {
    enum class State { WITHHOLD, PUBLISH, CLOSED }
    data class Result(val state:State,val answer:AgentBuddyScreen.Answer?=null)
    private var old:Policy.Page?=null
    private var oldAnswer:AgentBuddyScreen.Answer?=null
    private var frame:Policy.Box?=null
    private var closed=false

    companion object {
        /** Binder can fail after the earlier eligibility check but before the initial
         * display read; no exception or stale permission may escape the approval. */
        fun initialGeometry(read:()->Policy.WindowContext?,eligible:()->Boolean):Policy.WindowContext?=
            runCatching { read()?.takeUnless{it.multiWindow || it.keyboardVisible || it.rotation==null}
                ?.takeIf{eligible()} }.getOrNull()
    }

    fun stop(){closed=true;old=null;oldAnswer=null;frame=null}
    fun observe(page:Policy.Page?,answer:AgentBuddyScreen.Answer?,now:Long):Result {
        fun close():Result{stop();return Result(State.CLOSED)}
        if(closed || page==null || answer==null || !Policy.allowedPackage(pkg) ||
            page.pkg!=pkg || page.window!=window || page.context!=geometry ||
            geometry.multiWindow || geometry.keyboardVisible || page.context.rotation==null ||
            now-started !in 0L until 10_000L || page.time !in started..now ||
            now-page.time !in 0L..450L || (frame!=null && frame!=page.frame))return close()
        frame=page.frame
        val bounds=answer.box
        if(bounds!=null && (page.dialogVisible || page.loading || bounds.left<page.frame.left || bounds.top<page.frame.top ||
                bounds.right>page.frame.right || bounds.bottom>page.frame.bottom || bounds.left>=bounds.right ||
                bounds.top>=bounds.bottom))return close()
        val prior=old
        if(prior!=null && (page.revision<=prior.revision || page.time<=prior.time))return close()
        val stable=prior!=null && page.time-prior.time in 250L..1800L && page.changeSince(prior)==Policy.Change.STABLE && oldAnswer==answer
        old=page;oldAnswer=answer
        return if(stable)Result(State.PUBLISH,answer) else Result(State.WITHHOLD)
    }
}
