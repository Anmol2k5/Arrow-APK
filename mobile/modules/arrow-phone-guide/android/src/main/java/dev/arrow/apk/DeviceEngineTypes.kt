package dev.arrow.apk

/** Device Engine v1: closed vocabulary, native-local DTOs. Never accepts model authorization. */
internal const val DEVICE_ENGINE_VERSION = 1
internal enum class DeviceActionType {
    OPEN_APP, TAP, LONG_PRESS, DOUBLE_TAP, SCROLL_FORWARD, SCROLL_BACKWARD, SCROLL_LEFT, SCROLL_RIGHT,
    TYPE_TEXT, REPLACE_TEXT, CLEAR_TEXT, SUBMIT_SEARCH, BACK, HOME, RECENTS, DISMISS_KEYBOARD,
    WAIT_SCREEN, WAIT_ELEMENT, READ_SCREEN, PLAY_MEDIA, PAUSE_MEDIA, PREPARE_DIAL, PREPARE_SMS,
    PREPARE_WHATSAPP_DRAFT, PREPARE_SHARE, OPEN_MAPS, OPEN_CAMERA, OPEN_SETTINGS, VISUAL_TAP
}
internal enum class DeviceStatus {
    VERIFIED, EXECUTED_UNVERIFIED, NO_CHANGE, TARGET_NOT_FOUND, STALE_OBSERVATION, APP_CHANGED,
    PERMISSION_REQUIRED, CONFIRMATION_REQUIRED, BLOCKED, TIMEOUT, CANCELLED, UNSUPPORTED, FAILED
}
internal enum class DeviceRisk { LOW_RISK, REQUIRES_CONFIRMATION, BLOCKED, REQUIRES_MANUAL_USER_ACTION }
internal data class DeviceBounds(val left:Int,val top:Int,val right:Int,val bottom:Int) {
    val valid:Boolean get()=right>left && bottom>top
    fun overlaps(b:DeviceBounds)=valid && b.valid && left<b.right && b.left<right && top<b.bottom && b.top<bottom
}
internal data class DeviceElement(
    val id:String, val packageName:String, val windowId:Int, val role:String, val bounds:DeviceBounds,
    val label:String="", val resourceId:String="", val className:String="", val description:String="", val hint:String="",
    val visible:Boolean=true, val enabled:Boolean=true, val clickable:Boolean=false, val longClickable:Boolean=false,
    val editable:Boolean=false, val scrollable:Boolean=false, val selected:Boolean=false, val checked:Boolean?=null,
    val focused:Boolean=false, val parentId:String?=null, val childIds:List<String> = emptyList(),
    val actions:Set<String> = emptySet(), val sensitive:Boolean=false, val source:String="accessibility",
    val confidence:Double=1.0,
    // Native structural observation only; never authorize a tap from this bit.
    val publicTabMember:Boolean=false,
    // Local layout evidence only, never text, target identity or a grant. An ordinal
    // is exposed only for an unclipped direct row of a native single-column collection.
    val verticalCollection:Boolean=false, val singleColumnRow:Int?=null
)
internal data class DeviceObservation(
    val id:String, val packageName:String,val windowId:Int,val bounds:DeviceBounds,val createdAtMs:Long,
    val fingerprint:String,val elements:List<DeviceElement>,val rotation:Int=0,val widthPx:Int=0,val heightPx:Int=0,
    val keyboardVisible:Boolean=false,val multiWindow:Boolean=false,val protected:Boolean=false,
    val summary:String="",
    // Null for ALL normal, provider and exported observations. Only the explicit
    // one-use local authored-tab reader passes this opaque object by identity.
    val localTabWords:LocalTabWords?=null,val localTabShape:String?=null,
    // Native read-only closed semantic signal, never progress text or an implied loader timeout.
    val loading:Boolean=false
)
/** One locally reviewed native-strip lookup. The words came from the user, not
 * the screen; no app caption is learned. A lookup is not an input approval. */
internal class LocalTabWords private constructor(val label:String,val session:String,val pkg:String,
    val window:Int,private val epoch:Long,private val stop:Long,private val started:Long) {
    fun live(now:Long)=now>=started && now-started in 0L until 30_000L
    fun sameScope(session:String,pkg:String,window:Int,epoch:Long,stop:Long,now:Long)=
        this.session==session && this.pkg==pkg && this.window==window && this.epoch==epoch && this.stop==stop && live(now)
    companion object {
        private val format=Regex("""[\p{L}\p{M}]+(?: [\p{L}\p{M}]+){0,3}""")
        private val withheld=Regex("""(?i)(?:^| )(?:account|accounts|profile|settings|security|privacy|history|passwords|permissions|inbox|contacts|chats?|bank|wallet|messages|gallery|camera|payment|notifications|address|personal|private|files|mail|calls|purchases|orders|करें|बैंक|खाता|सेटिंग्स|संदेश|भुगतान|प्रोफ़ाइल)(?: |$)""")
        fun eligibleLabel(label:String)=label.length in 2..32 && format.matches(label) &&
            !withheld.containsMatchIn(label) && AgentScreenPolicy.permittedLabel(label) && DevicePublicNavigation.goal(label)==null
        fun reviewed(label:String,session:String,pkg:String,window:Int,epoch:Long,stop:Long,now:Long):LocalTabWords? {
            if(!eligibleLabel(label) || session.isBlank() || !AgentScreenPolicy.allowedPackage(pkg) ||
                window<0 || epoch<0 || stop<0 || now<0)return null
            return LocalTabWords(label,session,pkg,window,epoch,stop,now)
        }
    }
}
/** Fixed public semantics shared by navigation choice and its independent postcondition.
 * Unknown or decorative text is not a target. Keep this in the native engine, not a provider prompt. */
internal object DevicePublicNavigation {
    val words:Map<String,List<String>> = linkedMapOf(
        "Search" to listOf("search","search field","search box","search bar","search button","सर्च","खोज","खोजें"),
        "Library" to listOf("library","लाइब्रेरी"), "Videos" to listOf("videos","वीडियो"),
        "Albums" to listOf("albums","एल्बम"), "Downloads" to listOf("downloads","डाउनलोड"),
        "Photos" to listOf("photos","फ़ोटो","फोटो"), "Music" to listOf("music","संगीत"),
        "Explore" to listOf("explore","एक्सप्लोर"), "Trending" to listOf("trending","ट्रेंडिंग"))
    fun goal(label:String) = words.entries.singleOrNull { label.lowercase(java.util.Locale.ROOT) in it.value }?.key
    val intermediate = setOf("Menu","Open menu","More options","Browse","Browse books","Explore","Library","Gallery")
    fun meaning(label:String) = when(label) {
        "मेन्यू","Open menu" -> "Menu"
        else -> goal(label) ?: label
    }
    fun eligible(element:DeviceElement,requested:String):Boolean {
        if(!element.enabled || !element.visible || element.sensitive || element.source!="accessibility" ||
            !element.bounds.valid || element.checked!=null || element.scrollable || goal(element.label)!=requested)return false
        return (requested=="Search" && element.editable && element.role=="search_field") ||
            (!element.editable && element.clickable && "TAP" in element.actions)
    }
}
internal data class DeviceExpected(val packageName:String?=null,val elementLabel:String?=null,
    val elementGone:String?=null,val selectedElement:String?=null,val screenChanged:Boolean=false,
    val keyboardVisible:Boolean?=null,val textEquals:String?=null,
    // Internal native resolver only. Not a model-supplied label, regex, coordinate or intent.
    val revealedNavigationGoal:String?=null,
    // Native-only first-hop condition. A newly revealed reviewed navigation affordance
    // is partial progress, never proof that the user’s destination is open.
    val allowRouteDiscovery:Boolean=false)
internal data class DeviceActionRequest(val schemaVersion:Int=DEVICE_ENGINE_VERSION,val sessionId:String,
    val actionId:String,val observationId:String?,val targetPackage:String,val type:DeviceActionType,
    val targetElementId:String?=null,val arguments:Map<String,String> = emptyMap(),
    val expected:DeviceExpected?=null,val timeoutMs:Long=5000)
internal data class DeviceActionResult(val sessionId:String,val actionId:String,val status:DeviceStatus,
    val executed:Boolean=false,val verified:Boolean=false,val beforeObservationId:String?=null,
    val afterObservationId:String?=null,val evidence:List<String> = emptyList(),val reason:String="",
    val retryable:Boolean=false,val alternatives:List<String> = emptyList(),val durationMs:Long=0,
    // Opaque process-local comparison only. No raw screen details or execution authority.
    val navigationBranchFrame:String?=null)
internal data class DeviceInstalledApp(val packageName:String,val label:String,val component:String, val matched:Boolean=true)
internal data class DeviceContact(val id:String,val label:String,val maskedNumber:String)
internal data class DeviceCapability(val name:String,val supported:Boolean,val reason:String="")
internal data class DeviceVisualRequest(val sessionId:String,val observationId:String,val packageName:String,
    val crop:DeviceBounds?=null,val maximumSide:Int=720)
internal data class DeviceVisualResult(val status:DeviceStatus,val observationId:String,val reason:String,
    val candidates:List<DeviceElement> = emptyList(),val localPreview:ByteArray?=null)

/** One ephemeral user-authored public search, from a native verified search-entry step.
 * A receipt is not a general grant to edit fields. It is neither serializable nor exported.
 * Scope, exact field contents and confirmed interaction are independently rechecked. */
internal class DeviceOwnedSearch private constructor(
    private val owner:String,private val pkg:String,private val win:Int,private val revision:Long,
    private val rect:DeviceBounds,private val rotation:Int,private val fieldId:String,private val fieldBox:DeviceBounds,
    private val issued:Long,private val words:String,private val ownedResource:Boolean,private val submitOnly:Boolean
) {
    private var proposed:DeviceActionRequest?=null
    private var consumed=false
    fun alive(session:String?,packageName:String,window:Int,epoch:Long,now:Long)=!consumed && session==owner &&
        packageName==pkg && win==window && revision==epoch && now-issued in 0L until 30_000L
    private fun boundField(session:String?,epoch:Long,o:DeviceObservation,now:Long):DeviceElement?{
        if(proposed!=null || !alive(session,o.packageName,o.windowId,epoch,now) || o.bounds!=rect || o.rotation!=rotation || o.protected || o.multiWindow ||
            o.createdAtMs<issued || now-o.createdAtMs !in 0L..750L)return null
        return o.elements.filter {it.editable}.singleOrNull()?.takeIf{
            it.packageName==pkg && it.windowId==win && it.role=="search_field" && it.resourceId==fieldId && it.bounds==fieldBox &&
            it.visible && it.enabled && !it.sensitive && it.source=="accessibility" }
    }
    fun proposal(session:String?,epoch:Long,o:DeviceObservation,change:String,now:Long):DeviceActionRequest?{
        if(submitOnly || change==words || change.isNotEmpty() && !AgentScreenPolicy.permittedQuery(change))return null
        val field=boundField(session,epoch,o,now) ?: return null
        val type=if(change.isEmpty())DeviceActionType.CLEAR_TEXT else DeviceActionType.REPLACE_TEXT
        if(type.name !in field.actions)return null
        val id=java.util.UUID.randomUUID().toString()
        return DeviceActionRequest(sessionId=owner,actionId=id,observationId=o.id,targetPackage=pkg,type=type,
            targetElementId=field.id,arguments=if(change.isEmpty())mapOf("previous" to words)
            else mapOf("previous" to words,"text" to change),expected=DeviceExpected(textEquals=change)).also { proposed=it.copy(arguments=it.arguments.toMap()) }
    }
    /** Enter is a separate reviewed action on our still-visible owned Search, never a global key. */
    fun submitProposal(session:String?,epoch:Long,o:DeviceObservation,now:Long):DeviceActionRequest?{
        val field=boundField(session,epoch,o,now) ?: return null
        if(!ownedResource || !canSubmit(o,field))return null
        return DeviceActionRequest(sessionId=owner,actionId=java.util.UUID.randomUUID().toString(),observationId=o.id,
            targetPackage=pkg,type=DeviceActionType.SUBMIT_SEARCH,targetElementId=field.id,
            arguments=mapOf("previous" to words),expected=submitExpected,
            timeoutMs=4_000L).also{proposed=it.copy(arguments=it.arguments.toMap())}
    }
    fun matches(r:DeviceActionRequest,epoch:Long,window:Int,now:Long):Boolean=alive(r.sessionId,r.targetPackage,window,epoch,now) &&
        proposed==r && r.arguments["previous"]==words && validArguments(r)
    fun claim(r:DeviceActionRequest,epoch:Long,window:Int,now:Long):Boolean{
        if(!matches(r,epoch,window,now))return false
        consumed=true;return true
    }
    fun clear(){consumed=true;proposed=null}
    companion object {
        private val apps=setOf("com.google.android.apps.maps","com.spotify.music")
        private val ids=setOf("search","search_field","search_input","search_box","query","search_query","search_bar","search_src_text","search_edit_text")
        fun eligibleId(pkg:String,id:String)=pkg in apps && id in ids
        fun submitId(pkg:String,id:String)=eligibleId(pkg,id) || (AgentScreenPolicy.allowedPackage(pkg) &&
            id in ids && id!="query")
        fun edited(type:DeviceActionType)=type==DeviceActionType.CLEAR_TEXT || type==DeviceActionType.REPLACE_TEXT
        fun requiresGrant(type:DeviceActionType)=edited(type)||type==DeviceActionType.SUBMIT_SEARCH
        private val submitExpected=DeviceExpected(screenChanged=true,keyboardVisible=false)
        fun canSubmit(o:DeviceObservation,field:DeviceElement):Boolean =
            o.keyboardVisible && !o.multiWindow && !o.protected && o.elements.count { it.editable }==1 &&
                o.elements.none { it.sensitive || it.packageName!=o.packageName || it.windowId!=o.windowId ||
                    it.role in setOf("dialog","web_content","other_field") || (it.role=="progress" &&
                        (it.label.equals("Loading",true)||it.description.equals("Loading",true))) } &&
                field.packageName==o.packageName && field.windowId==o.windowId && field.focused && field.visible &&
                field.enabled && field.editable && field.role=="search_field" && field.source=="accessibility" &&
                submitId(o.packageName,field.resourceId) && DeviceActionType.SUBMIT_SEARCH.name in field.actions
        fun validArguments(r:DeviceActionRequest):Boolean {
            val a=r.arguments
            if(!requiresGrant(r.type)||!AgentScreenPolicy.permittedQuery(a["previous"].orEmpty()))return false
            return when(r.type){
                DeviceActionType.SUBMIT_SEARCH -> a.keys==setOf("previous") && r.expected==submitExpected
                DeviceActionType.CLEAR_TEXT -> a.keys==setOf("previous") && r.expected==DeviceExpected(textEquals="")
                DeviceActionType.REPLACE_TEXT -> a.keys==setOf("previous","text") && a["text"]!=a["previous"] &&
                    AgentScreenPolicy.permittedQuery(a["text"].orEmpty()) && r.expected==DeviceExpected(textEquals=a["text"])
                else -> false
            }
        }
        @JvmStatic fun submitRequested(utterance:String)=utterance.trim().lowercase(java.util.Locale.ROOT) in
            setOf("submit search","submit my search","submit my last search","submit this search","mera search submit karo",
                "meri search submit karo","मेरी खोज सबमिट करो","यह खोज सबमिट करो")
        fun verified(session:String?,p:AgentScreenPolicy.Page,requested:String,epoch:Long,now:Long,submitOnly:Boolean=false):DeviceOwnedSearch?{
            if(session.isNullOrBlank() || epoch<0 || (!submitOnly && p.pkg !in apps) || p.window<0 || p.context.multiWindow || p.loading ||
                now-p.time !in 0L..550L || !AgentScreenPolicy.permittedQuery(requested) ||
                p.nodes.any{it.kind in setOf(AgentScreenPolicy.Role.WEB_CONTENT,AgentScreenPolicy.Role.DIALOG,AgentScreenPolicy.Role.OTHER_FIELD)})return null
            val n=p.nodes.filter{it.edit}.singleOrNull()?.takeIf{!it.unsafe && it.enabled && it.value==requested &&
                it.kind==AgentScreenPolicy.Role.SEARCH_FIELD && (if(submitOnly)it.appOwnedId && submitId(p.pkg,it.id) else eligibleId(p.pkg,it.id)) && p.readable(it)} ?: return null
            fun rect(b:AgentScreenPolicy.Box)=DeviceBounds(b.left,b.top,b.right,b.bottom)
            return DeviceOwnedSearch(session,p.pkg,p.window,epoch,rect(p.frame),p.context.rotation?:0,n.id,rect(n.box),now,requested,n.appOwnedId,submitOnly)
        }
        fun correction(utterance:String):String?{
            if(utterance.length !in 4..110 || utterance.any{it.isISOControl()||it.category==CharCategory.FORMAT})return null
            if(utterance.trim().lowercase(java.util.Locale.ROOT) in setOf("clear my last search","clear my search field","meri pichli search hatao","मेरी पिछली खोज हटाओ"))return ""
            val m=Regex("""(?iu)(?:change my search to |replace my search with |actually i meant |मेरी खोज बदलकर |mera search badalkar )(.{1,80})""").matchEntire(utterance.trim()) ?: return null
            return m.groupValues[1].takeIf { AgentScreenPolicy.permittedQuery(it) && AgentScreenPolicy.permittedLabel(it) &&
                !Regex("""(?iu)\s(?:then|phir|फिर|और फिर)\s""").containsMatchIn(it) }
        }
    }
}
