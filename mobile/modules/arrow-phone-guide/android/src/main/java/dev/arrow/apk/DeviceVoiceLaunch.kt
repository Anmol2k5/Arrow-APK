package dev.arrow.apk

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean

/** One local, explicit launcher request. It never grants access to the destination's UI. */
internal object DeviceVoiceLaunch {
    private val prefix = Regex("(?i)^(?:open|launch|start|ओपन) (.+)$")
    private val suffix = Regex("(?i)^(.+) (?:kholo|khol do|kholna|open karo|खोलो|खोल दो|ओपन करो)$")
    private val name = Regex("""[\p{L}\p{M}\p{N} -]{1,60}""")
    private val operation = Regex("(?i)(?:^|[ -])(?:and|then|search|find|play|tap|click|channel|open|launch|start|aur|phir|और|फिर|खोजो)(?:[ -]|$)")

    @JvmStatic fun query(phrase: String): String? {
        val match = prefix.matchEntire(phrase) ?: suffix.matchEntire(phrase) ?: return null
        return match.groupValues[1].takeIf {
            name.matches(it) && it.any(Char::isLetter) && !operation.containsMatchIn(it) &&
                AgentScreenPolicy.permittedLabel(it)
        }
    }

    /** Closed handoff suffix, not a transcription of an arbitrary second action. The query
     * still goes through the ordinary unique launcher and exact app review. */
    @JvmStatic fun guideLaunch(phrase:String):String?{
        if(phrase.length !in 8..120 || phrase.any{it.isISOControl() || it.category==CharCategory.FORMAT})return null
        val s=phrase.trim().trimEnd('?','!','.','।')
        val match=Regex("""(?iu)^(.+?) (?:and (?:show me its controls|guide me|help me use it)|aur (?:uske controls dikhao|guide karo)|और (?:इसके कंट्रोल दिखाओ|मुझे गाइड करो))$""").matchEntire(s) ?:return null
        return match.groupValues[1].takeIf {query(it)!=null}
    }
    /** No screenshot or node data; binds a local Guide offer to the verified installation,
     * window and display. This is not itself authorization for a read, tap or other effect. */
    class GuideScope private constructor(val target:Target,val window:Int,private val context:AgentScreenPolicy.WindowContext,
            private val epoch:Long,private val start:Long){
        fun matches(now:Long,app:Target?,win:Int,geometry:AgentScreenPolicy.WindowContext?,stopEpoch:Long)=
            now-start in 0L until 22_000L && app==target && win==window && geometry==context && stopEpoch==epoch
        companion object {
            fun open(target:Target,win:Int,geometry:AgentScreenPolicy.WindowContext?,stopEpoch:Long,now:Long):GuideScope?{
                if(win<0 || now<0 || stopEpoch<0 || geometry==null || geometry.multiWindow || geometry.keyboardVisible ||
                    geometry.rotation !in 0..3 || (geometry.screenWidth ?:0)<1 || (geometry.screenHeight ?:0)<1 ||
                    !DeviceActionPolicy.allowedPackage(target.app.packageName) || target.uid<0 || target.updated<0)return null
                return GuideScope(target,win,geometry,stopEpoch,now)
            }
        }
    }
    /** Safe clarification options for an unfamiliar selected app. Return only app-independent
     * public names that are unique, accessible and actionable now, never raw labels/IDs/values. */
    fun guideChoices(p:AgentScreenPolicy.Page):List<String>{
        if(!DeviceActionPolicy.allowedPackage(p.pkg) || p.context.multiWindow || p.context.keyboardVisible)return emptyList()
        val o=DeviceScreenProjection.snapshot(p) ?: return emptyList()
        return DevicePublicNavigation.words.keys.filter{goal->guideQuestion(p,o,goal)!=null}.take(4)
    }
    fun guideQuestion(p:AgentScreenPolicy.Page,goal:String):AgentBuddyScreen.Question? {
        if(!DeviceActionPolicy.allowedPackage(p.pkg) || p.context.multiWindow || p.context.keyboardVisible)return null
        return guideQuestion(p,DeviceScreenProjection.snapshot(p) ?: return null,goal)
    }
    private fun guideQuestion(p:AgentScreenPolicy.Page,o:DeviceObservation,goal:String):AgentBuddyScreen.Question? {
        if(goal !in DevicePublicNavigation.words)return null
        val match=o.elements.singleOrNull{DevicePublicNavigation.goal(it.label)==goal} ?:return null
        if(!DevicePublicNavigation.eligible(match,goal))return null
        // Use only the matched, closed-vocabulary localized label. The Guide resolver (not
        // the action resolver) must independently agree on that same currently visible box.
        val question=AgentBuddyScreen.Question(match.label.lowercase(java.util.Locale.ROOT))
        val box=AgentBuddyScreen.answer(p,question)?.box ?:return null
        return question.takeIf{DeviceBounds(box.left,box.top,box.right,box.bottom)==match.bounds}
    }
    /** Query package metadata for the one named installed launcher, not the installed-app list. */
    fun installedGuide(context:Context,original:Target):Target? = installedIdentity(context,original,true)
    /** Also used before reporting a non-catalogue launch. Check only the single reviewed
     * component, current install UID and update time; a new installation cannot inherit proof. */
    @JvmStatic fun installedIdentity(context:Context, original:Target, forGuide:Boolean):Target? = runCatching {
        val pkg=original.app.packageName
        if(pkg==context.packageName || !DeviceActionPolicy.allowedPackage(pkg))return null
        val component=ComponentName.unflattenFromString(original.app.component)?.takeIf{it.packageName==pkg} ?: return null
        val pm=context.packageManager
        @Suppress("DEPRECATION") val app=pm.getPackageInfo(pkg,0)
        @Suppress("DEPRECATION") val launcher=pm.getActivityInfo(component,0)
        val info=app.applicationInfo ?: return null
        val system=android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
        if(!info.enabled || (forGuide && info.flags and system !=0) || info.uid!=original.uid || app.lastUpdateTime!=original.updated ||
            !launcher.enabled || !launcher.exported || launcher.packageName!=pkg ||
            (!launcher.permission.isNullOrEmpty() && (forGuide ||
                context.checkSelfPermission(launcher.permission)!=android.content.pm.PackageManager.PERMISSION_GRANTED)))return null
        return original
    }.getOrNull()

    fun matches(apps:List<DeviceInstalledApp>,query:String):List<DeviceInstalledApp> =
        namedMatches(apps.map { DeviceLauncherNames(it,null) },query)

    /** All matching activities from either *actual* installed label; same-name apps and
     * multiple aliases remain ambiguous. No fuzzy prefix/package/domain/online lookup. */
    fun namedMatches(apps:List<DeviceLauncherNames>,query:String):List<DeviceInstalledApp> {
        if (!DeviceAppMatch.plain(query,60) || !name.matches(query)) return emptyList()
        fun exact(label:String):List<DeviceInstalledApp> {
            val key=DeviceAppMatch.key(label).replace(" ","")
            if(key.isEmpty()) return emptyList()
            return apps.filter { row ->
                listOfNotNull(row.app.label,row.applicationLabel).any { title ->
                    title!=row.app.packageName && DeviceAppMatch.plain(title,128) &&
                        DeviceAppMatch.key(title).replace(" ","")==key
                }
            }.map { it.app }.distinctBy { it.component }
        }
        // Never strip qualifiers if a literal title resolves, even if that title is ambiguous.
        val literal=exact(query)
        if(literal.isNotEmpty())return literal
        val short=query.replaceFirst(Regex("(?i) (?:app|ऐप)$"),"")
        if(short!=query){ val named=exact(short);if(named.isNotEmpty())return named }
        val noArticle=short.replaceFirst(Regex("(?i)^the "),"")
        return if(noArticle!=short)exact(noArticle) else emptyList()
    }

    data class Target(val app: DeviceInstalledApp, val updated: Long, val uid: Int)
    class Review(val target: Target) {
        private val used = AtomicBoolean()
        fun consume(current: Target?): Intent? {
            if (!used.compareAndSet(false, true) || current != target) return null
            val component = ComponentName.unflattenFromString(target.app.component) ?: return null
            if (component.packageName != target.app.packageName) return null
            return Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    // Run on a worker both before review and again after a deliberate tap.
    @JvmStatic fun resolve(context: Context, spoken: String): Target? = runCatching {
        val label = query(spoken) ?: return null
        val apps = visibleLauncherNames(context) { it != context.packageName }
        val app = namedMatches(apps, label).singleOrNull() ?: return null
        if (!DeviceActionPolicy.allowedPackage(app.packageName) ||
            !AgentScreenPolicy.permittedLabel(app.label)) return null
        val info = context.packageManager.getPackageInfo(app.packageName, 0)
        Target(app, info.lastUpdateTime, info.applicationInfo?.uid ?: return null)
    }.getOrNull()
}

/** One locally reviewed sequence of explicit launcher requests. No UI actions or query transfer.
 * A changed installation, stale review, repeated callback or expired run ends the sequence. */
internal class InstalledSequence private constructor(private val targets:List<DeviceVoiceLaunch.Target>) {
    private var next=0
    private var awaiting=false
    private var ended=false
    fun preview()=targets.joinToString("\n"){it.app.label+" · "+it.app.packageName}+"\nTap to open in order"
    fun size()=targets.size
    fun target(i:Int)=targets[i]
    fun claim(i:Int,current:DeviceVoiceLaunch.Target?):DeviceVoiceLaunch.Review? {
        if(ended || awaiting || i!=next || i !in targets.indices || current!=targets[i]){
            ended=true
            return null
        }
        awaiting=true
        return DeviceVoiceLaunch.Review(targets[i])
    }
    fun verified(i:Int,installed:DeviceVoiceLaunch.Target?,window:Int,currentWindow:Int):Boolean {
        if(ended || !awaiting || next!=i || i !in targets.indices || installed!=targets[i] ||
            window<0 || currentWindow!=window){
            ended=true
            return false
        }
        awaiting=false
        next++
        ended=next==targets.size
        return true
    }
    companion object {
        @JvmStatic fun accepts(parts:Array<String>)=parts.size in 2..3 && parts.all{
            DeviceVoiceLaunch.query(it)!=null && BuddyVoiceChoice.planEligible(it)
        }
        @JvmStatic fun prepare(targets:List<DeviceVoiceLaunch.Target?>):InstalledSequence? {
            val resolved=targets.filterNotNull()
            if(resolved.size !in 2..3 || resolved.size!=targets.size ||
                resolved.distinctBy{it.app.packageName}.size!=resolved.size ||
                resolved.any{!DeviceActionPolicy.allowedPackage(it.app.packageName) ||
                    !DeviceAppMatch.plain(it.app.label,60) || !AgentScreenPolicy.permittedLabel(it.app.label)})return null
            return InstalledSequence(resolved)
        }
    }
}
