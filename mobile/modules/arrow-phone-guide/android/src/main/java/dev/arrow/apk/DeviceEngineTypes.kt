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
    val confidence:Double=1.0
)
internal data class DeviceObservation(
    val id:String, val packageName:String,val windowId:Int,val bounds:DeviceBounds,val createdAtMs:Long,
    val fingerprint:String,val elements:List<DeviceElement>,val rotation:Int=0,val widthPx:Int=0,val heightPx:Int=0,
    val keyboardVisible:Boolean=false,val multiWindow:Boolean=false,val protected:Boolean=false,
    val summary:String=""
)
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
    val revealedNavigationGoal:String?=null)
internal data class DeviceActionRequest(val schemaVersion:Int=DEVICE_ENGINE_VERSION,val sessionId:String,
    val actionId:String,val observationId:String?,val targetPackage:String,val type:DeviceActionType,
    val targetElementId:String?=null,val arguments:Map<String,String> = emptyMap(),
    val expected:DeviceExpected?=null,val timeoutMs:Long=5000)
internal data class DeviceActionResult(val sessionId:String,val actionId:String,val status:DeviceStatus,
    val executed:Boolean=false,val verified:Boolean=false,val beforeObservationId:String?=null,
    val afterObservationId:String?=null,val evidence:List<String> = emptyList(),val reason:String="",
    val retryable:Boolean=false,val alternatives:List<String> = emptyList(),val durationMs:Long=0)
internal data class DeviceInstalledApp(val packageName:String,val label:String,val component:String, val matched:Boolean=true)
internal data class DeviceContact(val id:String,val label:String,val maskedNumber:String)
internal data class DeviceCapability(val name:String,val supported:Boolean,val reason:String="")
internal data class DeviceVisualRequest(val sessionId:String,val observationId:String,val packageName:String,
    val crop:DeviceBounds?=null,val maximumSide:Int=720)
internal data class DeviceVisualResult(val status:DeviceStatus,val observationId:String,val reason:String,
    val candidates:List<DeviceElement> = emptyList(),val localPreview:ByteArray?=null)
