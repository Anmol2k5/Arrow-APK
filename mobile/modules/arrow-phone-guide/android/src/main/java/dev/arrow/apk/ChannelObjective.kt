package dev.arrow.apk

import java.util.Locale

/**
 * One voice-owned outcome, not an Android permission or action. The app's existing pinned public
 * YouTube resolver supplies the review object; that very object must return an independent
 * postcondition before another dependent objective is offered. Nothing here clicks, reads a
 * screen, calls a model, grants consent or remembers a result beyond this one voice turn.
 */
internal class ChannelObjective @JvmOverloads constructor(
    private val ticket:Long, private val subject:String, private val play:Boolean, private val opened:Long,
    val ranked:AgentChannel.ResultPick?=null,
    val namedTitle:String?=null,
) {
    enum class Milestone { SEARCH, CHANNEL, SELECT_VIDEO, SELECT_RESULT, START_PLAYBACK, COMPLETE, STOPPED }
    /** User-authored outcome. A search result and a creator are not interchangeable. No
     * runtime node, account, inferred query or model argument is allowed in these types. */
    sealed interface Intent {
        val query:String
        data class Latest(override val query:String):Intent
        data class Ranked(override val query:String,val pick:AgentChannel.ResultPick):Intent
        data class Named(override val query:String,val title:String):Intent
    }
    val searchedVideo get()=ranked!=null || namedTitle!=null
    init {require(!searchedVideo || play);require(ranked==null || namedTitle==null);
        require(namedTitle==null || validVideoTitle(namedTitle))}
    var milestone=Milestone.SEARCH; private set
    private var window=-1
    private val gate=NativeGoalGate(opened,90_000L,if(searchedVideo||!play)1 else 4)
    private var proposed:AgentChannel.Stage?=null
    private var name:String?=null
    private var offeredRefresh=false
    private val completed=mutableSetOf<AgentChannel.Stage>()
    // No independent renewal, even if one of the individual reviews or the provider takes too long.
    private fun live(owner:Long,now:Long)=owner==ticket && gate.live(now) &&
        milestone!=Milestone.COMPLETE && milestone!=Milestone.STOPPED
    fun stop(){if(milestone!=Milestone.COMPLETE)milestone=Milestone.STOPPED;gate.close();proposed=null;name=null}
    fun awaitingSearch(owner:Long,query:String,now:Long)=live(owner,now)&&milestone==Milestone.SEARCH&&query==subject
    fun awaitingEvidence(owner:Long,review:Any,visibleWindow:Int,now:Long)=
        live(owner,now)&&window==visibleWindow&&gate.awaits(review,now,requiresRecordedApproval=true)
    /** Called only after the query-specific native results witness succeeds on two fresh reads. */
    fun results(owner:Long,query:String,visibleWindow:Int,now:Long):Boolean {
        if(!live(owner,now)||milestone!=Milestone.SEARCH||visibleWindow<0||query!=subject)return false
        window=visibleWindow;milestone=if(searchedVideo)Milestone.SELECT_RESULT else Milestone.CHANNEL;return true
    }
    /** Offer at most one *explicitly reviewed* reread before any tap in this ranked goal.
     * No automatic retry after a tap, whether accepted, rejected or uncertain. */
    fun canInspectRank(owner:Long,visibleWindow:Int,now:Long)=live(owner,now)&&window==visibleWindow&&
        milestone==Milestone.SELECT_RESULT&&gate.available(now)
    fun permitRescan(owner:Long,visibleWindow:Int,now:Long):Boolean {
        if(!canInspectRank(owner,visibleWindow,now)||offeredRefresh)return false
        offeredRefresh=true;return true
    }
    /** Replanning is local: if Videos or Latest are already selected, the native resolver can
     * propose a later stage directly. The PLAY resolver independently requires BOTH selections. */
    fun offer(owner:Long,review:Any,stage:AgentChannel.Stage,observedName:String,visibleWindow:Int,now:Long):Boolean {
        if(!live(owner,now)||window!=visibleWindow||!gate.available(now)||stage in completed||completed.size>=4)return false
        val legal=when(milestone){
            Milestone.CHANNEL -> stage==AgentChannel.Stage.CHANNEL && subject.equals(observedName,true)
            Milestone.SELECT_RESULT -> searchedVideo && stage==AgentChannel.Stage.PLAY &&
                (namedTitle==null||namedTitle.equals(observedName,true))
            Milestone.SELECT_VIDEO -> (stage==AgentChannel.Stage.VIDEOS && AgentChannel.Stage.LATEST !in completed) ||
                stage==AgentChannel.Stage.LATEST || stage==AgentChannel.Stage.PLAY
            else -> false
        }
        if(!legal||observedName.isBlank()||observedName.length>180)return false
        if(stage in setOf(AgentChannel.Stage.VIDEOS, AgentChannel.Stage.LATEST) && !subject.equals(observedName,true))return false
        if(!gate.reserve(review,now))return false
        proposed=stage;name=observedName
        if(stage==AgentChannel.Stage.PLAY)milestone=Milestone.START_PLAYBACK
        return true
    }
    /** One-use even if Android subsequently rejects the tap. */
    fun consume(owner:Long,review:Any,visibleWindow:Int,now:Long):Boolean {
        return live(owner,now)&&window==visibleWindow&&gate.confirm(review,now)
    }
    /** Never call from a dispatch callback. The very same native review has to *verify* its
     * named postcondition from the changed app UI, including a real player witness for PLAY. */
    fun observed(owner:Long,review:Any,stage:AgentChannel.Stage,observedName:String,visibleWindow:Int,now:Long):Boolean {
        if(!live(owner,now)||window!=visibleWindow||proposed!=stage||name!=observedName)return false
        if(!gate.settle(review,now,requiresRecordedApproval=true)||!completed.add(stage))return false
        proposed=null;name=null
        milestone=when(stage){
            AgentChannel.Stage.CHANNEL -> if(play)Milestone.SELECT_VIDEO else Milestone.COMPLETE
            AgentChannel.Stage.VIDEOS,AgentChannel.Stage.LATEST -> Milestone.SELECT_VIDEO
            AgentChannel.Stage.PLAY -> Milestone.COMPLETE
            else -> return false
        }
        if(milestone==Milestone.COMPLETE)gate.close()
        return true
    }
    companion object {
        // A few compositional slots, not a list of creator names, coordinates, or commands
        // for individual apps. Require both a named destination and positive playback intent.
        private const val APP="(?:you ?tube|यूट्यूब|यू ट्यूब)"
        private const val LATEST="(?:latest|newest|most recent)"
        // Some device recognizers emit an isolated "s", omit possessive punctuation,
        // or omit the possessive entirely. Keep the exact public name for native matching.
        private const val POS="(?:['’]s| s)?"
        private const val OWNER="([\\p{L}\\p{M}\\p{N}][\\p{L}\\p{M}\\p{N} ’'\\-]{0,78}?)"
        private val forms=listOf(
            """(?:find|look up) ${OWNER}${POS} $LATEST (?:video on $APP|$APP video) and (?:play|start) it""",
            """(?:play|watch) ${OWNER}${POS} $LATEST (?:video on $APP|$APP video)""",
            """(?:play|watch) (?:the )?$LATEST (?:video (?:by|from) $OWNER on $APP|$APP video (?:from|by) $OWNER)""",
            """(?:find|look up) (?:the )?$LATEST (?:video (?:by|from) $OWNER on $APP|$APP video (?:from|by) $OWNER) and (?:play|start) it""",
            """(?:on|in) $APP,? (?:play|watch) (?:the )?$LATEST video (?:by|from) $OWNER""",
            """$APP (?:par|pe|पर|पे) $OWNER (?:ka|ki|का|की) (?:latest|sabse naya|लेटेस्ट|सबसे नया) (?:video|वीडियो) (?:chalao|play karo|चलाओ|प्ले करो)"""
        ).map{Regex(it,RegexOption.IGNORE_CASE)}
        private val excluded=Regex("""(?:^| )(?:and|or|then|instead|except|if|not|never|no|do not|don't|ignore|cancel|stop|send|upload|share|subscribe|like|buy|pay|password|otp|aur|ya|phir|mat|nahi|nahin|और|या|फिर|नहीं|मत|ओटीपी)(?: |$)""",RegexOption.IGNORE_CASE)
        private val rankedEnglish=Regex("""(?:find|look up|search(?: for)?) $OWNER (?:on|in) $APP(?:,? and(?: then)?|,? then|,) (?:play|watch|open|select) (?:the )?(first|second) (video|result)""",RegexOption.IGNORE_CASE)
        private val rankedAppFirst=Regex("""(?:search $APP (?:for )?|(?:on|in) $APP,? (?:search for|look up|find) )$OWNER(?:,? and(?: then)?|,? then|,) (?:play|watch|open|select) (?:the )?(first|second) (video|result)""",RegexOption.IGNORE_CASE)
        private val rankedIndian=Regex("""$APP (?:par|pe|पर|पे) $OWNER (?:search karo|सर्च करो|खोजो)(?:,? (?:aur|phir|और|फिर)|,) (pehla|pahla|doosra|dusra|पहला|दूसरा) (video|result|वीडियो|रिजल्ट) (?:kholo|chalao|खोलो|चलाओ)""",RegexOption.IGNORE_CASE)
        private fun cleanInput(text:String):String? {
            if(text.length !in 7..160||text.any{it.isISOControl()||it.category==CharCategory.FORMAT||
                        it.category==CharCategory.PARAGRAPH_SEPARATOR||it.category==CharCategory.LINE_SEPARATOR})return null
            return text.trim().trimEnd('.','?','!','।').trimEnd().replace(Regex(" +")," ")
        }
        private fun publicSubject(name:String)=name.isNotBlank() && name.split(' ').size<=10 &&
            !excluded.containsMatchIn(name) && AgentScreenPolicy.safeText(name) && AgentScreenPolicy.permittedQuery(name) &&
            name.lowercase(Locale.ROOT) !in setOf("his","her","their","that","it","uska","uski","उसका","उसकी")
        // Reserve the family, not just the currently supported ranks. Otherwise an unsupported
        // "third video" falls into the general search handler AS PART OF THE QUERY, or a model
        // may propose an unrelated tab. This predicate can only produce clarification, never input.
        private val onYoutube=Regex("""(?<![\p{L}\p{N}])$APP(?![\p{L}\p{N}])""",RegexOption.IGNORE_CASE)
        private val compoundMedia=Regex("""(?:^|[ ,])(?:and(?: then)?|then|aur|phir|और|फिर|,) +(?:(?:open|play|watch|select|start) +(?:(?:[\p{L}\p{M}\p{N}-]+ +){0,4}(?:videos?|results?)|it)(?:[ ,]|$)|(?:[\p{L}\p{M}\p{N}-]+ +){0,3}(?:video|result|वीडियो|रिजल्ट) +(?:kholo|chalao|खोलो|चलाओ)(?:[ ,]|$))""",RegexOption.IGNORE_CASE)
        @JvmStatic fun unresolvedMediaRequest(text:String):Boolean {
            val w=cleanInput(text) ?: return false
            return onYoutube.containsMatchIn(w) && (compoundMedia.containsMatchIn(w) ||
                Regex("""(?:aur|phir|और|फिर) .+ (?:naam ka|नाम का|नाम वाला) (?:video|वीडियो)""",RegexOption.IGNORE_CASE).containsMatchIn(w))
        }
        // The requested title is a separate typed constraint. Search terms alone can
        // never establish the title of a result, and an exact-title miss never changes rank.
        private const val TITLE="""([\p{L}\p{M}\p{N}][\p{L}\p{M}\p{N} .,&'()!?-]{1,63})"""
        private val namedForms=listOf(
            Regex("""(?:find|look up|search(?: for)?) $OWNER (?:on|in) $APP(?:,? and(?: then)?|,? then|,) (?:play|watch|open) (?:the )?video (?:named|titled|called) $TITLE""",RegexOption.IGNORE_CASE),
            Regex("""(?:search $APP (?:for )?|(?:on|in) $APP,? (?:search for|look up|find) )$OWNER(?:,? and(?: then)?|,? then|,) (?:play|watch|open) (?:the )?video (?:named|titled|called) $TITLE""",RegexOption.IGNORE_CASE),
            Regex("""$APP (?:par|pe|पर|पे) $OWNER (?:search karo|सर्च करो|खोजो)(?:,? (?:aur|phir|और|फिर)|,) $TITLE (?:naam ka|नाम का|नाम वाला) (?:video|वीडियो) (?:kholo|chalao|खोलो|चलाओ)""",RegexOption.IGNORE_CASE))
        private val titlePattern=Regex(TITLE)
        fun validVideoTitle(s:String)=s.length in 2..64&&titlePattern.matches(s)&&AgentScreenPolicy.permittedLabel(s)&&
            !excluded.containsMatchIn(s)&&s.lowercase(Locale.ROOT) !in setOf("that one","this one","first","second","the latest")
        fun interpret(text:String):Intent? {
            requested(text)?.let{return Intent.Latest(it)}
            val clean=cleanInput(text) ?: return null
            for(form in namedForms){
                val n=form.matchEntire(clean) ?: continue
                val q=n.groupValues[1];val title=n.groupValues[2]
                return if(publicSubject(q)&&validVideoTitle(title))Intent.Named(q,title) else null
            }
            val m=listOf(rankedEnglish,rankedAppFirst,rankedIndian).firstNotNullOfOrNull{it.matchEntire(clean)} ?: return null
            val query=m.groupValues[1].trim()
            if(!publicSubject(query))return null
            val first=m.groupValues[2].lowercase(Locale.ROOT) in setOf("first","pehla","pahla","पहला")
            val video=m.groupValues[3].lowercase(Locale.ROOT) in setOf("video","वीडियो")
            val pick=when {first&&video->AgentChannel.ResultPick.FIRST_VIDEO;video->AgentChannel.ResultPick.SECOND_VIDEO
                first->AgentChannel.ResultPick.FIRST_RESULT;else->AgentChannel.ResultPick.SECOND_RESULT}
            return Intent.Ranked(query,pick)
        }
        fun requested(text:String):String? {
            val normalized=cleanInput(text) ?: return null
            for(form in forms){
                val m=form.matchEntire(normalized) ?: continue
                val name=m.groupValues.drop(1).singleOrNull{it.isNotBlank()}?.trim() ?: return null
                if(!publicSubject(name))return null
                return name
            };return null
        }
    }
}
