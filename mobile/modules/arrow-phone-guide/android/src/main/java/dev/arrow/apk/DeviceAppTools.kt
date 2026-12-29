package dev.arrow.apk

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.view.WindowManager
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

internal data class DeviceAppReview(
    val packageName: String, val component: String, val title: String, val preview: String,
    val uid:Int, val lastUpdated:Long
)
/** One in-memory receipt between the reviewed Buddy tap and a private Activity. An old
 * Activity Intent must not consume a later offer; process death naturally forgets all. */
internal class ContactVoiceTicket{
    private data class Pending(val nonce:String,val goal:DeviceAppMatch.ContactGoal,val epoch:Long,val created:Long)
    private var pending:Pending?=null
    fun clear(){pending=null}
    fun offer(goal:DeviceAppMatch.ContactGoal,epoch:Long,now:Long,nonce:String):Boolean{
        if(epoch<0 || now<0 || nonce.isBlank())return false
        pending?.let{if(it.epoch==epoch && now-it.created in 0L..7999L)return false}
        pending=Pending(nonce,goal,epoch,now);return true
    }
    fun take(nonce:String?,epoch:Long,now:Long):DeviceAppMatch.ContactGoal?{
        val p=pending ?: return null
        if(nonce!=p.nonce)return null
        pending=null
        return p.goal.takeIf{epoch==p.epoch && now-p.created in 0L..7999L}
    }
}
internal object DeviceAppMatch {
    private val banned = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]")
    fun plain(s: String, max: Int) = s.length in 1..max && s == s.trim() && !banned.containsMatchIn(s)
    fun key(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
    fun candidates(apps: List<DeviceInstalledApp>, query: String): List<DeviceInstalledApp> {
        if (query.isNotEmpty() && !plain(query, 128)) return emptyList()
        val rows = apps.distinctBy { it.component }.sortedWith(compareBy({ key(it.label) }, { it.component }))
        if (query.isEmpty()) return rows
        val normalized = key(query)
        if (normalized.isEmpty()) return emptyList()
        return rows.filter { it.packageName == query || key(it.label) == normalized }.ifEmpty {
            rows.filter { key(it.label).split(' ').containsAll(normalized.split(' ')) }
        }
    }
    // Unstructured secrets cannot be recognized perfectly. Fail conservatively on code/card/key patterns,
    // and always show the exact proposed text locally before handoff.
    fun draft(s: String): Boolean = plain(s,500) && !AgentScreenPolicy.sensitive(s) &&
        !Regex("""(?i)\b(?:bearer\s+\S+|sk-[a-z0-9_-]+|gh[pousr]_[a-z0-9]+)|(?:\p{Nd}[ -]?){4,}|[a-z0-9_-]{40,}""").containsMatchIn(s)
    data class ContactGoal(val mode:String,val hint:String,val body:String)
    private val spokenName=Regex("""[\p{L}][\p{L}\p{M} '\-]{0,47}""")
    private val ambiguousName=Regex("""(?iu)(?:^| )(?:and|or|then|aur|phir|send|call|और|या|फिर)(?: |$)""")
    private val contactVerbs=listOf(
        "whatsapp" to Regex("""(?iu)draft (?:a )?whatsapp message to (.+?)(?:[:,] | saying )(.+)"""),
        "whatsapp" to Regex("""(?iu)(?:whatsapp|व्हाट्सऐप|व्हाट्सएप) (?:mein|me|par|में|पर) (.+?) (?:ko|को) (?:message draft karo|मैसेज ड्राफ्ट करो) (?:ki|कि) (.+)"""),
        "sms" to Regex("""(?iu)draft (?:an? )?sms to (.+?) saying (.+)"""),
        "sms" to Regex("""(?iu)(.+?) (?:ko|को) (?:sms|एसएमएस) (?:draft karo|ड्राफ्ट करो) (?:ki|कि) (.+)"""),
        "dial" to Regex("""(?iu)open (?:the )?dialer for (.+)"""),
        "dial" to Regex("""(?iu)(.+?) (?:ka dialer kholo|का डायलर खोलो)"""))
    // Do not pass a recognised private-draft command (even a rejected one) to another
    // planner. An app's visible text, contacts index or arbitrary intent is never consulted.
    fun contactPhrase(raw:String?):Boolean = raw!=null && raw.length<=500 && contactVerbs.any{it.second.matches(raw.trim())}
    fun contactGoal(raw:String?):ContactGoal? {
        if(raw==null || !plain(raw.trim(),240) || raw.any{it.isISOControl()})return null
        val (mode,match)=contactVerbs.firstNotNullOfOrNull{(mode,re)->re.matchEntire(raw.trim())?.let{mode to it}} ?: return null
        val name=match.groupValues[1].trim()
        val body=if(mode=="dial")"" else match.groupValues[2].trim()
        if(!spokenName.matches(name) || ambiguousName.containsMatchIn(name) || !AgentScreenPolicy.permittedLabel(name) ||
            (mode!="dial" && (!draft(body) || body.length>160)))return null
        return ContactGoal(mode,name,body)
    }
    /** Google Maps documented directions form (not the navigate action). Both endpoints
     * are explicit user-entered place names. They cannot establish the user's current location.
     * https://developers.google.com/maps/documentation/urls/get-started#directions-action */
    fun publicRoutePlace(s:String)=s.length in 2..70 && s==s.trim() && "  " !in s && AgentScreenPolicy.permittedQuery(s) &&
        AgentScreenPolicy.permittedLabel(s) &&
        Regex("""[\p{L}\p{M}][\p{L}\p{M} ,'&()-]*""").matches(s) &&
        !Regex("""(?iu)(?:^| )(?:home|work|here|nearby|near me|my place|ghar|yahan|mera ghar|my location|my house|my office|current location|current position|live location|saved address|where i am|meri location|to|there|it|same|navigate|navigation|then|phir|फिर|मेरी लोकेशन|मेरी जगह|घर|यहाँ|यहां|मेरे पास|वहीं|वही)(?: |$)""")
            .containsMatchIn(s.replace(Regex("""[,()'-]+""")," ").replace(Regex(""" +""")," ").trim())
    fun routeUrl(origin:String,destination:String):String? {
        if(!publicRoutePlace(origin) || !publicRoutePlace(destination) || key(origin)==key(destination))return null
        fun enc(s:String)=java.net.URLEncoder.encode(s,"UTF-8")
        return ("https://www.google.com/maps/dir/?api=1&origin="+enc(origin)+"&destination="+enc(destination))
            .takeIf{it.length<=2048}
    }
    // RFC 5724 national numbers need local context. Never guess a country from device locale.
    // This is data for the verified Android App Link only; never load it in a browser.
    fun whatsAppDraftLink(number:String,text:String):String? {
        if(!Regex("""[+][1-9][0-9]{6,14}""").matches(number) || !draft(text))return null
        val query=java.net.URLEncoder.encode(text,"UTF-8").replace("+","%20")
        return "https://wa.me/"+number.substring(1)+"?text="+query
    }
    fun number(s: String): String? {
        if (!plain(s, 32) || !Regex("""(?:[+]?[0-9]|\([0-9])[0-9 ()-]*""").matches(s)) return null
        return s.filterNot { it == ' ' || it == '(' || it == ')' || it == '-' }
            .takeIf { Regex("[+]?[0-9]{7,15}").matches(it) }
    }
}

/** Local PackageManager metadata only; no package inventory is returned to the voice/provider path.
 * Android allows the label of a launcher activity/alias to differ from its application's label. */
internal data class DeviceLauncherNames(val app:DeviceInstalledApp,val applicationLabel:String?)
internal fun visibleLauncherNames(context: Context, includeApplicationLabels:Boolean=true, allowed: (String) -> Boolean): List<DeviceLauncherNames> {
    val pm = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val labelCache=mutableMapOf<String,String?>() // Only within this single explicit query.
    return pm.queryIntentActivities(launcher, 0).mapNotNull { r ->
        val a = r.activityInfo ?: return@mapNotNull null
        if (!allowed(a.packageName) || !a.enabled || !a.applicationInfo.enabled || !a.exported ||
            (!a.permission.isNullOrBlank() && context.checkSelfPermission(a.permission) != PackageManager.PERMISSION_GRANTED)) return@mapNotNull null
        val label = r.loadLabel(pm).toString().takeIf { DeviceAppMatch.plain(it, 128) } ?: a.packageName
        val appLabel=if(!includeApplicationLabels) null else if(a.packageName in labelCache) labelCache[a.packageName] else
            runCatching { a.applicationInfo.loadLabel(pm).toString() }.getOrNull()
                ?.takeIf { DeviceAppMatch.plain(it,128) && it!=a.packageName && AgentScreenPolicy.permittedLabel(it) }
                .also { labelCache[a.packageName]=it }
        DeviceLauncherNames(DeviceInstalledApp(a.packageName,label,ComponentName(a.packageName,a.name).flattenToString()),appLabel)
    }
}
internal fun visibleLaunchers(context:Context,allowed:(String)->Boolean):List<DeviceInstalledApp> =
    visibleLauncherNames(context,false,allowed).map { it.app }

/** Foreground-only device intent boundary. Caller owns native session authorization and Stop.
 * Discovery and full previews remain local. Raw recipient data is not logged or returned to JS.
 * Intents never send messages, call, take pictures, change settings, or start turn-by-turn navigation.
 */
internal class DeviceAppTools(
    private val activity: Activity,
    private val allowedPackages: () -> Set<String>,
    private val sessionActive: (String) -> Boolean
) {
    private val pm get() = activity.packageManager
    private fun clock() = SystemClock.elapsedRealtime()
    private fun live() = !activity.isFinishing && !activity.isDestroyed
    private fun scoped(pkg: String) = pkg in allowedPackages() && pkg != activity.packageName
    private fun isOrdinary(pkg: String) = scoped(pkg) && AgentScreenPolicy.allowedPackage(pkg)
    private val launcher get() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    private data class Candidate(val review: DeviceAppReview, val intent: Intent)
    private data class Pick(val session: String, val label: String, val number: String, val until: Long)
    private var picked: Pair<String, Pick>? = null
    private var activeDialog: AlertDialog? = null
    // Per-instance defense in depth. The native parent must share this instance per active session.
    // On exhaustion fail closed; never evict a used ID to make a duplicate executable.
    private var seenSession: String? = null
    private val used = mutableSetOf<String>()
    private fun usedOrFull(session: String,id: String): Boolean {
        if (!sessionActive(session)) return true
        if (session != seenSession) { seenSession=session; used.clear() }
        return used.size >= 64 || id.isBlank() || id.length > 128 || id in used
    }
    private fun componentIntent(i: Intent, pkg: String, requested: String? = null): List<ComponentName> {
        if (!scoped(pkg)) return emptyList()
        val flags = if (i.hasCategory(Intent.CATEGORY_LAUNCHER)) 0 else PackageManager.MATCH_DEFAULT_ONLY
        return pm.queryIntentActivities(Intent(i).setPackage(pkg), flags).mapNotNull { r ->
            val a = r.activityInfo ?: return@mapNotNull null
            if (!a.enabled || !a.applicationInfo.enabled || !a.exported || a.packageName != pkg ||
                (!a.permission.isNullOrBlank() && activity.checkSelfPermission(a.permission) != PackageManager.PERMISSION_GRANTED)) null
            else ComponentName(a.packageName, a.name)
        }.distinct().filter { requested == null || it.flattenToString() == requested }
    }
    /** Only allowlisted launchers are returned. Multiple matching components must be disambiguated. */
    fun discover(query: String): List<DeviceInstalledApp> = runCatching {
        val apps = visibleLaunchers(activity, ::isOrdinary)
        DeviceAppMatch.candidates(apps, query)
    }.getOrDefault(emptyList())

    fun contactPickerIntent(): Intent = Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
    /** OS picker result only (single granted data row, no address-book lookup nor READ_CONTACTS). */
    fun readPickedContact(sessionId: String, uri: Uri): DeviceContact? = runCatching {
        if (!live() || !sessionActive(sessionId) || uri.scheme != "content" || uri.authority != ContactsContract.AUTHORITY ||
            uri.query != null || uri.fragment != null ||
            activity.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED ||
            !Regex("/data/(?:phones/)?[1-9][0-9]{0,17}").matches(uri.path.orEmpty())) return null
        val cols = arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        activity.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getLong(0).toString() != uri.lastPathSegment ||
                c.getString(1) != ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE) return null
            val number = DeviceAppMatch.number(c.getString(3).orEmpty()) ?: return null
            val label = c.getString(2).orEmpty().takeIf { DeviceAppMatch.plain(it,128) } ?: "Selected contact"
            if (c.moveToNext()) return null
            val id = UUID.randomUUID().toString()
            picked = id to Pick(sessionId, label, number, clock()+120_000)
            DeviceContact(id,label,"••••" + number.takeLast(4))
        }
    }.getOrNull()

    private fun number(r: DeviceActionRequest): String? {
        val id = r.arguments["contactId"]
        if ((id == null) == (r.arguments["number"] == null)) return null
        val number = if (id == null) DeviceAppMatch.number(r.arguments["number"].orEmpty()) else
            picked?.takeIf { it.first == id && it.second.session == r.sessionId && clock() < it.second.until }?.second?.number
        return number?.takeUnless { PhoneNumberUtils.isLocalEmergencyNumber(activity,it) }
    }
    private var spokenRecipient:String?=null
    fun setSpokenRecipientHint(hint:String?){spokenRecipient=hint?.takeIf{it.length<=48 && AgentScreenPolicy.permittedLabel(it)}}
    private fun recipientReview(r: DeviceActionRequest, number: String): String {
        val match=picked?.takeIf { it.first==r.arguments["contactId"] && it.second.session==r.sessionId &&
            it.second.number==number && clock()<it.second.until }
        if(match==null)return "Number: $number"
        val selected=match.second.label
        val hint=spokenRecipient
        val intro=if(hint==null)"" else if(DeviceAppMatch.key(hint)==DeviceAppMatch.key(selected))"Requested: $hint\n"
            else "Requested: $hint\nPicker name differs. Cancel if this is not your intended person.\n"
        return intro+"Contact: $selected\nNumber: $number"
    }
    private fun systemApp(pkg: String): Boolean =
        pm.getApplicationInfo(pkg,0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    // On Android 12+ require that Android has VERIFIED association of the installed
    // package to wa.me. Merely selecting WhatsApp as user-preferred handler isn't proof.
    private fun officialWhatsAppLink(pkg:String):Boolean = android.os.Build.VERSION.SDK_INT>=31 &&
        pkg=="com.whatsapp" && runCatching {
            val mgr=activity.getSystemService(android.content.pm.verify.domain.DomainVerificationManager::class.java)
            val state=mgr?.getDomainVerificationUserState(pkg)
            state!=null && state.isLinkHandlingAllowed &&
                state.hostToStateMap["wa.me"]==android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED
        }.getOrDefault(false)
    fun hasVerifiedWhatsAppEditor():Boolean=runCatching {
        officialWhatsAppLink("com.whatsapp") && componentIntent(Intent(Intent.ACTION_VIEW,
            Uri.parse("https://wa.me/12025550100?text=Hello")).addCategory(Intent.CATEGORY_BROWSABLE),"com.whatsapp").size==1
    }.getOrDefault(false)
    private fun make(r: DeviceActionRequest): Candidate? {
        if (r.schemaVersion != DEVICE_ENGINE_VERSION || !live() || !sessionActive(r.sessionId) || !scoped(r.targetPackage)) return null
        val pkg = r.targetPackage
        val a = r.arguments
        val keys = when (r.type) {
            DeviceActionType.OPEN_APP -> setOf("component")
            DeviceActionType.PREPARE_DIAL -> setOf("number","contactId")
            DeviceActionType.PREPARE_SMS -> setOf("number","contactId","text")
            DeviceActionType.PREPARE_WHATSAPP_DRAFT -> setOf("contactId","text")
            DeviceActionType.PREPARE_SHARE -> setOf("text")
            DeviceActionType.OPEN_MAPS -> if("origin" in a || "destination" in a)setOf("origin","destination") else setOf("query")
            DeviceActionType.OPEN_CAMERA -> emptySet()
            DeviceActionType.OPEN_SETTINGS -> setOf("page")
            else -> return null
        }
        if (a.keys.any { it !in keys }) return null
        var i: Intent
        val title: String
        val preview: String
        when (r.type) {
            DeviceActionType.OPEN_APP -> {
                if (!isOrdinary(pkg)) return null
                i = launcher; title = "Open application"; preview = "Open the selected home-screen activity."
            }
            DeviceActionType.PREPARE_DIAL -> {
                val dial = (activity.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
                if (pkg != dial) return null
                val n = number(r) ?: return null
                i = Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",n,null))
                title = "Open dialer"; preview = "${recipientReview(r,n)}\nOpening the dialer does not place a call."
            }
            DeviceActionType.PREPARE_SMS -> {
                if (pkg != Telephony.Sms.getDefaultSmsPackage(activity) || !isOrdinary(pkg)) return null
                val n = number(r) ?: return null
                val t = a["text"]?.takeIf { DeviceAppMatch.draft(it) } ?: return null
                i = Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",n,null)).putExtra("sms_body",t)
                title = "Prepare SMS draft"; preview = "${recipientReview(r,n)}\nMessage: $t\nReview in Messages. Arrow will not send."
            }
            DeviceActionType.PREPARE_WHATSAPP_DRAFT -> {
                if(a.keys!=setOf("contactId","text") || !officialWhatsAppLink(pkg))return null
                val n=number(r) ?: return null
                val t=a.getValue("text")
                val link=DeviceAppMatch.whatsAppDraftLink(n,t) ?: return null
                i=Intent(Intent.ACTION_VIEW,Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg)
                title="Prepare WhatsApp draft"
                preview="${recipientReview(r,n)}\nMessage: $t\nWhatsApp receives this number and text and may process them online. Confirm the chat in WhatsApp. Arrow does not press Send or verify delivery."
            }
            DeviceActionType.PREPARE_SHARE -> {
                if (!isOrdinary(pkg)) return null
                val t = a["text"]?.takeIf { DeviceAppMatch.draft(it) } ?: return null
                i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,t)
                title = "Share text with application"; preview = "Text: $t\nThis text will be disclosed to the selected app. Arrow does not choose a recipient or send a message."
            }
            DeviceActionType.OPEN_MAPS -> {
                if (!isOrdinary(pkg)) return null
                if("origin" in a || "destination" in a) {
                    if(a.keys!=setOf("origin","destination") || pkg!="com.google.android.apps.maps" || !systemApp(pkg))return null
                    val origin=a.getValue("origin"); val dest=a.getValue("destination")
                    val route=DeviceAppMatch.routeUrl(origin,dest) ?: return null
                    i=Intent(Intent.ACTION_VIEW,Uri.parse(route)).setPackage(pkg)
                    title="Show route in Google Maps"
                    preview="From: $origin\nTo: $dest\nGoogle Maps may send these places to Google. Arrow requests a route preview only. Start navigation yourself."
                } else {
                    val q = a["query"]?.takeIf { AgentScreenPolicy.permittedQuery(it) } ?: return null
                    i = Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(q)))
                    title = "Search in maps"; preview = "Place: $q\nReview the map results. Navigation will not start."
                }
            }
            DeviceActionType.OPEN_CAMERA -> {
                if (!isOrdinary(pkg)) return null
                i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                title = "Open camera preview"; preview = "No photo or video will be captured by Arrow."
            }
            DeviceActionType.OPEN_SETTINGS -> {
                if (pkg != "com.android.settings" || !systemApp(pkg)) return null
                val p = a["page"] ?: return null
                val action = when(p) {
                    "display" -> Settings.ACTION_DISPLAY_SETTINGS
                    "wifi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    else -> return null
                }
                i = Intent(action); title = "Open settings page"; preview = "Page: $p\nMake changes yourself in Android Settings."
            }
            else -> return null
        }
        val choices = componentIntent(i,pkg,a["component"])
        val comp = choices.singleOrNull() ?: return null
        // Never use a reviewed package/component string across an app replacement or update.
        val install=pm.getPackageInfo(pkg,0)
        val uid=install.applicationInfo?.uid ?: return null
        val review = DeviceAppReview(pkg,comp.flattenToString(),title,preview,uid,install.lastUpdateTime)
        i.component = comp
        if (r.type == DeviceActionType.PREPARE_SHARE) i = Intent.createChooser(i,"Share with selected application")
        return Candidate(review,i)
    }
    fun prepare(request: DeviceActionRequest): DeviceAppReview? = runCatching { make(request)?.review }.getOrNull()
    /** For an existing approved package. Uses production resolver without launching activities or reading contacts.
     * Probe payloads are placeholders and are neither displayed nor dispatched. */
    fun capabilities(sessionId:String, pkg:String):List<DeviceCapability> {
        val probes = listOf(
            DeviceActionType.OPEN_APP to emptyMap(),
            DeviceActionType.PREPARE_DIAL to mapOf("number" to "+12025550100"),
            DeviceActionType.PREPARE_SMS to mapOf("number" to "+12025550100","text" to "Hello"),
            DeviceActionType.PREPARE_SHARE to mapOf("text" to "Hello"),
            DeviceActionType.OPEN_MAPS to mapOf("query" to "park"),
            DeviceActionType.OPEN_CAMERA to emptyMap(),
            DeviceActionType.OPEN_SETTINGS to mapOf("page" to "display")
        )
        return probes.map { (type,args) ->
            val r=DeviceActionRequest(sessionId=sessionId,actionId="capability",observationId=null,
                targetPackage=pkg,type=type,arguments=args)
            val ok=prepare(r)!=null
            DeviceCapability(type.name,ok,if(ok)"Native foreground review required" else "Unscoped, ambiguous or unavailable")
        }
    }
    fun cancel() { activeDialog?.cancel(); picked = null;spokenRecipient=null }
    fun reviewAndLaunch(request: DeviceActionRequest, onResult: (DeviceActionResult) -> Unit) {
        val r = request.copy(arguments = request.arguments.toMap())
        var done = false
        fun finish(s: DeviceStatus, reason: String) {
            if (done) return
            done = true
            onResult(DeviceActionResult(r.sessionId,r.actionId,s,executed=s==DeviceStatus.EXECUTED_UNVERIFIED,
                beforeObservationId=r.observationId,reason=reason))
        }
        if (Looper.myLooper() != Looper.getMainLooper() || !live() || !activity.hasWindowFocus() || activeDialog != null ||
            usedOrFull(r.sessionId,r.actionId)) { finish(DeviceStatus.BLOCKED,"Foreground review unavailable"); return }
        val first = prepare(r) ?: run { finish(DeviceStatus.BLOCKED,"Unapproved, unavailable or ambiguous destination"); return }
        val deadline = clock()+30_000
        try {
            val dialog = AlertDialog.Builder(activity)
                .setTitle(first.title)
                .setMessage(first.preview+"\n\nDestination: "+first.packageName+"\nActivity: "+first.component)
                .setNegativeButton("Cancel") { _,_ -> finish(DeviceStatus.CANCELLED,"Cancelled before handoff") }
                .setPositiveButton("Continue") { d,_ ->
                    // AlertDialog posts button callbacks. Stop/dismiss can win that race.
                    if (done || activeDialog !== d || !d.isShowing) return@setPositiveButton
                    val w = (d as AlertDialog).window
                    val fresh = runCatching { make(r) }.getOrNull()
                    if (clock() >= deadline || w?.decorView?.hasWindowFocus() != true || fresh == null || fresh.review != first ||
                        usedOrFull(r.sessionId,r.actionId)) {
                        finish(DeviceStatus.BLOCKED,"Review expired or destination changed")
                    } else {
                        used.add(r.actionId)
                        if ("contactId" in r.arguments) picked = null
                        try { activity.startActivity(fresh.intent); finish(DeviceStatus.EXECUTED_UNVERIFIED,"Android accepted handoff; verify destination separately") }
                        catch (_: RuntimeException) { finish(DeviceStatus.FAILED,"Destination could not be opened") }
                    }
                }.create()
            activeDialog = dialog
            dialog.setOnCancelListener { finish(DeviceStatus.CANCELLED,"Cancelled before handoff") }
            dialog.setOnDismissListener { if(activeDialog === dialog) activeDialog = null; finish(DeviceStatus.CANCELLED,"Review closed") }
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.show()
            val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            confirm.filterTouchesWhenObscured = true
            // Android can expose a visible accessibility node before the dialog gets input focus.
            // Keep the independent focus and destination checks at dispatch time as well.
            confirm.isEnabled = confirm.hasWindowFocus()
            confirm.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
                confirm.isEnabled = focused && !done && activeDialog === dialog && dialog.isShowing
            }
        } catch (_: RuntimeException) { activeDialog=null; finish(DeviceStatus.FAILED,"Native review unavailable") }
    }
}
