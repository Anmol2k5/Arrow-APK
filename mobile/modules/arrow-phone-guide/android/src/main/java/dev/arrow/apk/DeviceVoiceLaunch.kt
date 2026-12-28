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

    @JvmStatic fun noLauncherMatch(context:Context,spoken:String):Boolean=runCatching {
        val label=query(spoken) ?: return false
        val apps=visibleLauncherNames(context){it!=context.packageName}
        apps.isNotEmpty() && namedMatches(apps,label).isEmpty()
    }.getOrDefault(false)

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

/** Locally reviewed launches. A navigation leg needs its own verified runtime result.
 * A changed installation, stale review, repeated callback or expired run ends the sequence. */
internal class InstalledSequence private constructor(private val targets:List<DeviceVoiceLaunch.Target>,val tab:String?,private val goals:List<AgentRuntime.Goal> = emptyList()) {
    private var next=0
    private var awaiting=false
    private var ended=false
    private var pendingGoal:AgentRuntime.Goal?=null
    fun goal(i:Int)=goals.getOrNull(i)
    private var covered=false
    private fun routine(step:AgentRuntime.Goal)=step.mode==AgentRuntime.Mode.REVIEW &&
        !step.ai && !step.intent && !step.localOnly && step.taps.isEmpty()
    fun consumeNavigation(i:Int,step:AgentRuntime.Goal,local:Boolean):Boolean {
        if(covered || !local || pendingGoal!==step || goals.getOrNull(i)!==step ||
            next!=i+1 || !routine(step))return false
        covered=true
        return true
    }
    fun settle(i:Int,run:AgentRuntime):Boolean {
        val step=pendingGoal ?: return false
        if(next!=i+1 || goals.getOrNull(i)!==step || !run.completed(step))return false
        pendingGoal=null
        return true
    }
    fun preview()=if(goals.isNotEmpty())targets.indices.joinToString("\n"){
        targets[it].app.packageName+" → "+goals[it].summary
    }+(if(goals.any(::routine))"\nOpen in order · local auto-scroll & named tabs. Review other actions and AI separately."
        else "\nOpen in order · review each app") else targets.joinToString("\n"){it.app.label+" · "+it.app.packageName}+
        (tab?.let{"\nThen inspect “$it” locally. Tap separately to select."} ?: "\nTap to open in order")
    fun size()=targets.size
    fun target(i:Int)=targets[i]
    fun claim(i:Int,current:DeviceVoiceLaunch.Target?):DeviceVoiceLaunch.Review? {
        if(ended || pendingGoal!=null || awaiting || i!=next || i !in targets.indices || current!=targets[i]){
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
        covered=false
        pendingGoal=goal(i)
        next++
        ended=next==targets.size
        return true
    }
    companion object {
        class Route(val launches:Array<String>,val goals:List<AgentRuntime.Goal>)
        @JvmStatic fun route(parts:Array<String>):Route? {
            if(parts.size !in 2..9 || parts.any{AgentRuntime.Goal.modeRequest(it)} || finalTab(parts)!=null)return null
            val launches=mutableListOf<String>()
            val goals=mutableListOf<AgentRuntime.Goal>()
            var i=0
            while(i<parts.size){
                val launch=parts[i++]
                if(DeviceVoiceLaunch.query(launch)==null || !BuddyVoiceChoice.planEligible(launch) ||
                    DeviceBrain.explicitTabWords(launch)!=null || launches.size==3)return null
                val start=i
                while(i<parts.size && AgentRuntime.Goal.parse(parts[i])!=null)i++
                if(i==start)return null
                goals+=AgentRuntime.Goal.parse(parts.slice(start until i).joinToString(" then ")) ?: return null
                launches+=launch
            }
            return Route(launches.toTypedArray(),goals.toList())
        }
        @JvmStatic fun accepts(parts:Array<String>)=parts.size in 2..3 && parts.all{
            DeviceVoiceLaunch.query(it)!=null && BuddyVoiceChoice.planEligible(it) && DeviceBrain.explicitTabWords(it)==null
        }
        // Only a final explicitly named tab can follow the launches. Never interpret
        // a rejected tab as a launcher, a general button or a model instruction.
        @JvmStatic fun finalTab(parts:Array<String>):String? {
            if(parts.size !in 2..4 || !parts.dropLast(1).all {
                    DeviceVoiceLaunch.query(it)!=null && BuddyVoiceChoice.planEligible(it) &&
                    DeviceBrain.explicitTabWords(it)==null })return null
            return DeviceBrain.explicitTabWords(parts.last())?.takeIf(::eligibleTab)
        }
        private fun eligibleTab(words:String)=DevicePublicNavigation.goal(words)?.let{it!="Search"}
            ?: LocalTabWords.eligibleLabel(words)
        @JvmStatic @JvmOverloads fun prepare(targets:List<DeviceVoiceLaunch.Target?>,tab:String?=null):InstalledSequence? {
            return build(targets,tab,emptyList())
        }
        @JvmStatic fun prepareRoute(targets:List<DeviceVoiceLaunch.Target?>,route:Route):InstalledSequence? {
            if(targets.size!=route.goals.size)return null
            return build(targets,null,route.goals)
        }
        private fun build(targets:List<DeviceVoiceLaunch.Target?>,tab:String?,goals:List<AgentRuntime.Goal>):InstalledSequence? {
            val resolved=targets.filterNotNull()
            if(resolved.size !in 1..3 || resolved.size!=targets.size ||
                (tab==null && goals.isEmpty() && resolved.size<2) || (tab!=null && !eligibleTab(tab)) ||
                resolved.distinctBy{it.app.packageName}.size!=resolved.size ||
                resolved.any{!DeviceActionPolicy.allowedPackage(it.app.packageName) ||
                    !DeviceAppMatch.plain(it.app.label,60) || !AgentScreenPolicy.permittedLabel(it.app.label)})return null
            return InstalledSequence(resolved,tab,goals.toList())
        }
    }
}

/** Only the explicitly requested tab in this launch window, with no generic button fallback. */
internal object LaunchTab {
    fun alreadySelected(before:DeviceObservation,after:DeviceObservation,pkg:String,window:Int,words:String):Boolean {
        val first=target(before,pkg,window,words) ?: return false
        val last=target(after,pkg,window,words) ?: return false
        return first.selected && last.selected && first.label==last.label && first.bounds==last.bounds &&
            before.id!=after.id && after.createdAtMs-before.createdAtMs in 250L..4000L &&
            before.fingerprint==after.fingerprint && before.rotation==after.rotation && before.bounds==after.bounds &&
            before.localTabWords===after.localTabWords && before.localTabShape==after.localTabShape
    }
    fun target(page:DeviceObservation,pkg:String,window:Int,words:String):DeviceElement? {
        if(page.packageName!=pkg || page.windowId!=window || window<0 || page.protected ||
            page.multiWindow || page.keyboardVisible || page.elements.any{it.sensitive})return null
        val goal=DevicePublicNavigation.goal(words)
        if(goal=="Search")return null
        if(goal==null){
            val receipt=page.localTabWords ?: return null
            if(receipt.label!=words || receipt.pkg!=pkg || receipt.window!=window || page.localTabShape.isNullOrBlank())return null
        }else if(page.localTabWords!=null)return null
        return page.elements.singleOrNull{ e->
            if(goal==null)e.label==words else DevicePublicNavigation.goal(e.label)==goal
        }?.takeIf{e->e.publicTabMember && e.role=="button" && e.enabled && e.visible && e.packageName==pkg &&
            e.windowId==window && e.source=="accessibility" && !e.editable && e.checked==null &&
            (e.selected || (e.clickable && "TAP" in e.actions))}
    }
}

/** Local speech only. Preserve the user's exact query and never infer a second operation. */
internal class VoiceAppSearch private constructor(val launch:String?,val words:String,val draft:Boolean) {
    companion object {
        private val split=Regex("""(?iu) (?:and then|then|and|aur phir|aur|phir|और फिर|और|फिर) """)
        private val named=Regex("""(?iu)search (?!for )(.+?) for (.+)""")
        private val inApp=Regex("""(?iu)(.+?) (?:mein|me|में) (.+?) (?:search karo|सर्च करो|ढूँढो|ढूंढो|खोजो)""")
        private val search=Regex("""(?iu)(?:search(?: for)?|find|dhundo|dhoondho|khojo|सर्च|खोजो|ढूँढो|ढूंढो) (.+)""")
        private val hindi=Regex("""(?iu)(.+?) (?:search karo|सर्च करो|ढूँढो|ढूंढो|खोजो)""")
        private val type=Regex("""(?iu)(?:type|enter) (.+?) (?:in|into) (?:the )?search (?:box|field|bar)""")
        private val conditional=Regex("""(?iu)(?:^| )(?:if|unless|then|phir|फिर|अगर|cancel|stop|mat|नहीं|and (?:open|launch|share|play|tap|type|search|select|call|send|delete))(?: |$)""")
        @JvmStatic fun parse(raw:String):VoiceAppSearch? {
            if(raw.length !in 3..160 || raw.any{it.isISOControl() || it.category==CharCategory.FORMAT})return null
            val phrase=raw.trim().replaceFirst(Regex("""(?iu)^(?:now|ab|अब) +"""),"")
            val parts=phrase.split(split,limit=2)
            val first=parts.first().trimEnd(',')
            val combined=parts.size==2 && DeviceVoiceLaunch.query(first)!=null
            val command=if(combined)parts.last() else phrase
            val app=if(combined)null else named.matchEntire(command) ?: inApp.matchEntire(command)
            if(combined && named.matches(command))return null
            val launcher=when {
                combined->first
                app!=null->"open "+app.groupValues[1]
                else->null
            }
            if(launcher!=null && (DeviceVoiceLaunch.query(launcher)==null || !BuddyVoiceChoice.planEligible(launcher)))return null
            val typing=type.matchEntire(command)
            val query=app?.groupValues?.get(2) ?: (typing ?: search.matchEntire(command) ?: hindi.matchEntire(command))
                ?.groupValues?.get(1) ?: return null
            if(query.lowercase(java.util.Locale.ROOT) in setOf("for","this","it","same","again","karo","करो"))return null
            if(query.length !in 1..64 || !query.any(Char::isLetterOrDigit) || conditional.containsMatchIn(query) ||
                !AgentScreenPolicy.permittedLabel(query) || !AgentScreenPolicy.permittedQuery(query) ||
                runCatching{AgentStep("type","Search",query)}.isFailure)return null
            return VoiceAppSearch(launcher,query,typing!=null)
        }
    }
    class Plan(val input:VoiceAppSearch,val target:DeviceVoiceLaunch.Target,val handler:ComponentName?) {
        private val used=AtomicBoolean()
        fun claim(current:Plan?):Boolean=used.compareAndSet(false,true) && current!=null &&
            current.input===input && current.target==target && current.handler==handler
        fun searchIntent():Intent?=handler?.let{
            Intent(Intent.ACTION_SEARCH).setComponent(it).putExtra(android.app.SearchManager.QUERY,input.words)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    fun resolve(context:Context,foreground:String?):Plan?=runCatching {
        val target=if(launch!=null)DeviceVoiceLaunch.resolve(context,launch) ?: return null else {
            val pkg=foreground ?: return null
            val app=visibleLaunchers(context){it==pkg}.distinctBy{it.component}.singleOrNull() ?: return null
            val info=context.packageManager.getPackageInfo(pkg,0)
            DeviceVoiceLaunch.Target(app,info.lastUpdateTime,info.applicationInfo?.uid ?: return null)
        }
        if(DeviceVoiceLaunch.installedGuide(context,target)==null ||
            !DeviceAppMatch.plain(target.app.label,60) || !AgentScreenPolicy.permittedLabel(target.app.label))return null
        val pkg=target.app.packageName
        val handler=if(draft)null else context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEARCH).setPackage(pkg),0)
            .mapNotNull{it.activityInfo}.filter{it.enabled && it.exported && it.packageName==pkg &&
                it.applicationInfo.uid==target.uid && it.permission.isNullOrEmpty()}
            .map{ComponentName(pkg,it.name)}.distinct().singleOrNull()
        Plan(this,target,handler)
    }.getOrNull()
    fun submitButton(session:String,page:DeviceObservation):DeviceActionRequest? {
        if(draft || page.protected || page.multiWindow || page.windowId<0 || !page.keyboardVisible ||
            !DeviceActionPolicy.allowedPackage(page.packageName) || page.elements.any{it.sensitive ||
                it.packageName!=page.packageName || it.windowId!=page.windowId ||
                it.role in setOf("dialog","web_content","other_field")})return null
        val field=page.elements.singleOrNull{it.editable} ?: return null
        if(field.role!="search_field" || !field.enabled || !field.visible || !field.focused ||
            field.source!="accessibility" || !AgentScreenPolicy.searchField(listOf(field.resourceId)))return null
        val button=page.elements.singleOrNull{!it.editable && DevicePublicNavigation.goal(it.label)=="Search"} ?: return null
        if(button.role!="button" || !button.enabled || !button.visible || button.source!="accessibility" ||
            !button.clickable || button.selected || button.checked!=null || "TAP" !in button.actions ||
            button.resourceId.isBlank() || !AgentScreenPolicy.searchField(listOf(button.resourceId)) ||
            button.bounds.overlaps(field.bounds) || button.bounds.top>=field.bounds.bottom ||
            button.bounds.bottom<=field.bounds.top || page.elements.any{it!==button && it.clickable && it.bounds.overlaps(button.bounds)})return null
        return DeviceActionRequest(sessionId=session,actionId=java.util.UUID.randomUUID().toString(),
            observationId=page.id,targetPackage=page.packageName,type=DeviceActionType.TAP,targetElementId=button.id,
            expected=DeviceExpected(keyboardVisible=false))
    }
    fun request(session:String,page:DeviceObservation,allowOpen:Boolean):DeviceActionRequest? {
        if(page.protected || page.multiWindow || page.windowId<0 || !DeviceActionPolicy.allowedPackage(page.packageName) ||
            page.elements.any{it.sensitive || it.role in setOf("dialog","web_content","other_field")})return null
        val editors=page.elements.filter{it.editable}
        val node=if(editors.isEmpty() && allowOpen && !page.keyboardVisible)
            page.elements.singleOrNull{DevicePublicNavigation.goal(it.label)=="Search" && it.clickable &&
                it.checked==null && !it.selected && "TAP" in it.actions}
        else editors.singleOrNull()?.takeIf{it.role=="search_field" && "TYPE_TEXT" in it.actions}
        if(node==null || !node.enabled || !node.visible || node.source!="accessibility" ||
            node.packageName!=page.packageName || node.windowId!=page.windowId)return null
        return DeviceActionRequest(sessionId=session,actionId=java.util.UUID.randomUUID().toString(),
            observationId=page.id,targetPackage=page.packageName,targetElementId=node.id,
            type=if(node.editable)DeviceActionType.TYPE_TEXT else DeviceActionType.TAP,
            arguments=if(node.editable)mapOf("text" to words) else emptyMap(),
            expected=if(node.editable)DeviceExpected(textEquals=words) else DeviceExpected(keyboardVisible=true))
    }
}
