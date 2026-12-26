package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import java.util.Locale

/** A local, reviewed YouTube search result. No model, coordinates or retained Android nodes. */
internal class AgentChannel private constructor(
    val before: Policy.Page, val index: Int, val name: String, val stage: Stage = Stage.CHANNEL
) {
    enum class Stage { CHANNEL, VIDEOS, LATEST, PLAY, RESUME, NEXT, PREVIOUS, PAUSE, BACK_RESULTS, BACK_CHANNEL }
    enum class ResultPick(val position:Int,val videosOnly:Boolean) { FIRST_VIDEO(0,true), SECOND_VIDEO(1,true), FIRST_RESULT(0,false), SECOND_RESULT(1,false) }
    val video get() = stage == Stage.PLAY
    var next: AgentChannel? = null
        private set
    val actionLabel get() = before.targets[index].label
    private var consumed = false
    private var firstProof: Long? = null
    private var proofConsumed=false
    fun takeNext():AgentChannel? {val n=next;next=null;return n}
    fun reachedChannel()=proofConsumed && stage==Stage.CHANNEL
    private var dispatchedAt: Long? = null

    // Claim before calling Android. A failed dispatch cannot be retried with the same consent.
    fun claim(now: Long): Boolean {
        if (consumed) return false
        consumed = true
        if (now - before.time !in 650L..11_999L) return false
        dispatchedAt = now
        return true
    }

    /** A changed layout alone proves nothing. Require two samples of a named channel header and tabs. */
    fun verified(page: Policy.Page, now: Long): Boolean {
        val sent = dispatchedAt ?: return false
        if(proofConsumed)return false
        next = null
        val tab = videoTab(page)
        val onChannel = channelName(page)?.equals(name,true) == true && tab != null && !page.conflictingSelection(tab,tabs)
        val same = eligible(page) && page.window == before.window && page.frame == before.frame &&
            page.context == before.context && page.nodes != before.nodes && page.time > sent &&
            now - sent in 1..5_000 && now - page.time in 0..500 &&
            (stage==Stage.BACK_RESULTS || page.nodes.none { AgentBuddyProof.header(it.id) }) &&
            when(stage) {
                Stage.BACK_RESULTS -> searchVideo(page,ResultPick.FIRST_VIDEO,name)!=null || match(page)?.name?.equals(name,true)==true
                Stage.CHANNEL, Stage.BACK_CHANNEL -> onChannel
                Stage.VIDEOS -> onChannel && tab?.selected == true
                Stage.LATEST -> onChannel && tab?.selected == true && latestChip(page)?.let { it.active() && !page.conflictingSelection(it,sortChips) } == true
                Stage.PAUSE -> playback(page,name,false)
                Stage.PLAY, Stage.RESUME, Stage.NEXT, Stage.PREVIOUS -> playback(page,name)
            }
        if (!same) { firstProof = null; return false }
        val prior = firstProof
        if (prior == null) firstProof = page.time
        if (prior == null || page.time - prior < 300) return false
        // Only move forward. A new action always needs its own review against the new screen.
        if (stage == Stage.VIDEOS || stage == Stage.LATEST) {
            val candidate = planLatest(page) ?: return false
            if (candidate.stage != Stage.PLAY && !(stage == Stage.VIDEOS && candidate.stage == Stage.LATEST)) return false
            next = candidate
        }
        proofConsumed=true
        return true
    }

    companion object {
        @JvmStatic fun sameSearch(expected:String?,current:String?)=!expected.isNullOrBlank() && expected==current
        private val channels = setOf("channel_renderer","channel_item","channel_name","channel_title","channel_avatar")
        private val titles = setOf("channel_header_title","channel_page_title","channel_header_name","channel_title")
        private val tabs = setOf("channel_tab","channel_tabs","tab_title","tab_text","tabs")
        private val sortChips = setOf("sort_chip","chip","chip_text")
        private val playerControls = setOf("pause_button","play_button","play_pause_button")
        @JvmStatic fun resultRequested(text:String):ResultPick?=when(followup(text.trim())) {
            "play first video","play the first video","open the first video","pehla video chalao","पहला वीडियो चलाओ" -> ResultPick.FIRST_VIDEO
            "play second video","play the second video","open the second video","doosra video chalao","dusra video chalao","दूसरा वीडियो चलाओ" -> ResultPick.SECOND_VIDEO
            "open first result","open the first result","pehla wala kholo","पहला वाला खोलो" -> ResultPick.FIRST_RESULT
            "open second result","open the second result","doosra wala kholo","dusra wala kholo","दूसरा वाला खोलो" -> ResultPick.SECOND_RESULT
            else->null
        }
        @JvmStatic fun playerRequested(text:String):Stage?=when(followup(text.trim())){
            "resume video","resume the video","resume this video","video resume karo","वीडियो फिर चलाओ" -> Stage.RESUME
            "play next video","play the next video","agla video chalao","अगला वीडियो चलाओ" -> Stage.NEXT
            "play previous video","play the previous video","open the previous video","pichla video chalao","पिछला वीडियो चलाओ" -> Stage.PREVIOUS
            else->null
        }
        private val previousControls=setOf("previous_button","previous_video_button","player_previous")
        private val previousLabels=setOf("previous","previous video","पिछला वीडियो")
        private val nextControls=setOf("next_button","next_video_button","player_next")
        private val nextLabels=setOf("next","next video","अगला वीडियो")
        private val playLabels=setOf("play","play video","चलाएँ","चलाएं")
        private val watchTitles=setOf("watch_title","player_video_title")
        private val resultContainers=setOf("results","search_results","results_list","search_results_list","video_results","videos")
        private val channelRow=setOf("channel_renderer","channel_item")
        private val playlistRow=setOf("playlist_renderer","playlist_item","playlist_title","radio_renderer","shorts_shelf")
        private val advertising=setOf("ad","ad_badge","ad_renderer","ad_container","sponsored","sponsored_badge","sponsored_label","promoted_video_renderer","promoted_video_item","promoted_renderer")
        private val advertisingLabels=setOf("ad","sponsored","advertisement","promoted","प्रायोजित","विज्ञापन")
        private fun flagged(n:Policy.Node)=n.id in advertising || n.id.startsWith("promoted_") || n.id.startsWith("sponsored_") ||
            n.labels.any{it.lowercase(Locale.ROOT) in advertisingLabels}
        private fun Policy.Page.advertisingNear(n:Policy.Node)=nodes.any {
            (it.path==n.path || n.path.startsWith(it.path+"/") || it.path.startsWith(n.path+"/") ||
              (it.row!=null && n.row!=null && it.row==n.row && it.path.substringBeforeLast('/')==n.path.substringBeforeLast('/'))) && flagged(it)
        }
        private val pauseLabels = setOf("pause","pause video","रोकें")
        private val videoTabs = setOf("videos","वीडियो")
        private val commands = setOf("open channel","open his channel","open her channel","open their channel",
            "open the channel","go to his channel","go to her channel","go to their channel","open this channel","open that channel","channel kholo","uska channel kholo",
            "iska channel kholo","चैनल खोलो","उसका चैनल खोलो","इसका चैनल खोलो")
        // Voice normalizes punctuation separately. Allow one conversational prefix,
        // but never accept substrings or instructions tagged onto a reviewed command.
        private fun followup(text:String):String {
            val key=text.lowercase(Locale.ROOT)
            return listOf("now ","ab ","अब ").firstOrNull(key::startsWith)?.let(key::removePrefix) ?: key
        }
        @JvmStatic fun requested(text: String) = followup(text) in commands

        private val playCommands = setOf("play latest video","play his latest video","play her latest video",
            "play their latest video","play the latest video","latest video chalao","uska latest video chalao","uski latest video chalao","latest video play karo","uski latest video play karo",
            "uska sabse naya video chalao","लेटेस्ट वीडियो चलाओ","उसका लेटेस्ट वीडियो चलाओ","उसका सबसे नया वीडियो चलाओ")
        @JvmStatic fun playRequested(text: String) = followup(text) in playCommands

        // Consume only complete navigation clauses at the end. The launcher separately
        // checks that the remaining words are a single valid YouTube search.
        class Sequence(val prefix:String,val play:Boolean,val namedOutcome:Boolean=false,val ranked:ResultPick?=null,val namedTitle:String?=null)
        private val join=Regex("""(?iu)(?: *, *| +(?:(?:and )?then|and|aur phir|phir|aur|और फिर|फिर|और) +)(?:(?:and then|then|and|aur|phir|और|फिर) +)?""")
        @JvmStatic fun sequence(text:String):Sequence? {
            if(text.length !in 1..160)return null
            ChannelObjective.interpret(text)?.let { intent->return Sequence("Search YouTube for ${intent.query}",true,true,
                (intent as? ChannelObjective.Intent.Ranked)?.pick,(intent as? ChannelObjective.Intent.Named)?.title) }
            val cuts=join.findAll(text).toList()
            val last=cuts.lastOrNull() ?: return null
            val tail=text.substring(last.range.last+1)
            val play=playRequested(tail)
            if(!play && !requested(tail))return null
            var prefix=text.take(last.range.first)
            if(play){
                if(requested(prefix))return Sequence("",true)
                val before=cuts.dropLast(1).lastOrNull()
                if(before!=null && requested(prefix.substring(before.range.last+1)))
                    prefix=prefix.take(before.range.first)
            }
            if(prefix.isBlank())return null
            val clauses=join.split(prefix)
            val search=if(clauses.size==2 && clauses[0].matches(Regex(
                """(?iu)(?:(?:open|launch|start) (?:you ?tube|यूट्यूब)|(?:you ?tube|यूट्यूब) (?:kholo|खोलो))""")))
                clauses.joinToString(" ") else prefix
            return Sequence(search,play)
        }

        // A validated subject is a constraint, never permission to pick a similar channel.
        fun plan(page:Policy.Page,video:Boolean,expected:String?):AgentChannel? {
            // A user may already have opened the requested channel between voice turns.
            // Only a known subject permits expanding a play request into a channel visit.
            if(!video || (expected!=null && page.nodes.any { AgentBuddyProof.header(it.id) }))
                return match(page)?.takeIf { expected==null || expected.equals(it.name,true) }
            if(expected!=null && !expected.equals(channelName(page),true))return null
            return planLatest(page)
        }

        private fun channelName(page: Policy.Page) = page.nodes.singleOrNull {
            !it.unsafe && it.enabled && it.id in titles
        }?.labels?.distinct()?.singleOrNull()?.takeIf { Policy.permittedLabel(it) }

        private fun videoTab(page: Policy.Page) = page.nodes.singleOrNull { node ->
            !node.unsafe && node.enabled && node.id in tabs &&
                node.labels.any { it.lowercase(Locale.ROOT) in videoTabs }
        }

        private fun playback(page: Policy.Page, title: String,playing:Boolean=true) =
            page.nodes.none(::flagged) && page.nodes.singleOrNull { it.id in watchTitles }
                ?.let { page.readable(it) && it.enabled && it.labels.distinct().singleOrNull() == title } == true &&
            page.nodes.filter { it.id in playerControls }.singleOrNull()?.let { node ->
                page.readable(node) && node.enabled && node.tap && !node.edit && node.kind == Policy.Role.BUTTON &&
                    node.id != (if(playing)"play_button" else "pause_button") && node.labels.isNotEmpty() &&
                    node.labels.all { it.lowercase(Locale.ROOT) in (if(playing)pauseLabels else playLabels) }
            } == true

        private fun safeTitle(page:Policy.Page):String?=page.nodes.singleOrNull { it.id in watchTitles }
            ?.takeIf{page.readable(it) && it.enabled}?.labels?.distinct()?.singleOrNull()?.takeIf{it.length in 2..64 && Policy.permittedLabel(it)}
        /** A current visible, named control, not global MEDIA_PLAY/NEXT. The latter can act on a
         * different app. Expected next title is required for Next, not inferred from changed geometry. */
        fun player(page:Policy.Page,stage:Stage):AgentChannel?{
            if(!eligible(page) || stage !in setOf(Stage.NEXT,Stage.PREVIOUS,Stage.RESUME,Stage.PAUSE) || page.nodes.any(::flagged) ||
                page.nodes.any{AgentBuddyProof.header(it.id)})return null
            val now=safeTitle(page) ?: return null
            val allowedIds=when(stage){Stage.NEXT->nextControls;Stage.PREVIOUS->previousControls;else->playerControls}
            val labels=when(stage){Stage.RESUME->playLabels;Stage.PAUSE->pauseLabels;Stage.PREVIOUS->previousLabels;else->nextLabels}
            val row=page.nodes.singleOrNull{it.id in allowedIds}?.takeIf{page.readable(it) && it.enabled && it.tap &&
                it.kind==Policy.Role.BUTTON && !it.edit && !it.active() && (stage!=Stage.RESUME || it.id!="pause_button") && (stage!=Stage.PAUSE || it.id!="play_button")} ?: return null
            val label=row.labels.distinct().singleOrNull()?.takeIf{it.lowercase(Locale.ROOT) in labels} ?: return null
            val title=if(stage!=Stage.NEXT && stage!=Stage.PREVIOUS)now else {
                // Previous can mean restart, back or an earlier search result. Never infer its
                // destination: require a distinct, package-owned named item paired with this control.
                val ids=if(stage==Stage.NEXT)setOf("up_next_title","next_video_title")
                    else setOf("previous_video_title","player_previous_title")
                val next=page.nodes.singleOrNull{it.id in ids}
                    ?.takeIf{page.readable(it) && it.enabled}?.labels?.distinct()?.singleOrNull() ?: return null
                if(next.length !in 2..64 || !Policy.permittedLabel(next) || next.equals(now,true))return null
                next
            }
            val i=page.resolveLabel("tap",label) ?: return null
            if(page.nodes[page.targets[i].index]!==row || !Policy.authorized(page,page,i,"tap",""))return null
            return AgentChannel(page,i,title,stage)
        }
        @JvmStatic fun backRequested(text:String)=followup(text.trim()) in setOf("go back","back jao","पीछे जाओ","वापस जाओ","wapas jao")
        /** App-local Up/Back, never a global system Back or an arbitrary unlabelled arrow.
         * Taking the user to a different surface is not enough; verify their original context. */
        fun back(page:Policy.Page,subject:String,toChannel:Boolean):AgentChannel?{
            if(!eligible(page)||!Policy.permittedQuery(subject)||!Policy.permittedLabel(subject)||safeTitle(page)==null ||
                page.nodes.any(::flagged) || page.nodes.any{AgentBuddyProof.header(it.id)})return null
            val controls=setOf("back_button","navigate_up","player_back_button","player_collapse_button")
            val labels=setOf("back","go back","navigate up","collapse player","वापस","पीछे जाएं","पीछे जाएँ")
            val n=page.nodes.singleOrNull{it.id in controls}?.takeIf{page.readable(it)&&it.kind==Policy.Role.BUTTON&&it.enabled&&it.tap&&!it.active()} ?: return null
            val label=n.labels.distinct().singleOrNull()?.takeIf{it.lowercase(Locale.ROOT) in labels} ?: return null
            val index=page.resolveLabel("tap",label) ?: return null
            if(page.nodes[page.targets[index].index]!==n || !Policy.authorized(page,page,index,"tap",""))return null
            return AgentChannel(page,index,subject,if(toChannel)Stage.BACK_CHANNEL else Stage.BACK_RESULTS)
        }

        /** Resolve only an original, verified query on a single ordered, visible list. A mixed
         * result may contain a channel, ad, video, playlist or unknown layout: never tap a different
         * row just because an ordinal is missing, or treat an ad title as an ordinary video. */
        fun searchVideo(page:Policy.Page,pick:ResultPick,expected:String):AgentChannel? {
            if(!eligible(page) || !Policy.permittedQuery(expected))return null
            val header=page.nodes.singleOrNull{AgentBuddyProof.header(it.id)} ?: return null
            if(!page.readable(header)||!header.enabled||!(if(header.edit)header.value else header.visibleText).equals(expected,true))return null
            fun inside(a:Policy.Box,b:Policy.Box)=b.left>=a.left && b.top>=a.top && b.right<=a.right && b.bottom<=a.bottom && b.left<b.right && b.top<b.bottom
            val list=page.nodes.singleOrNull{page.readable(it)&&it.enabled&&it.collection==Policy.CollectionAxis.VERTICAL&&it.id in resultContainers&&inside(page.frame,it.box)} ?: return null
            val prefix=list.path+"/"
            val rows=page.nodes.filter{it.path.startsWith(prefix) && it.row!=null &&
                page.nodes.none{a->a.path.startsWith(prefix) && it.path.startsWith(a.path+"/") &&
                    (a.row!=null || a.collection!=Policy.CollectionAxis.NONE)}}
            var videos=0
            var end=header.box.bottom
            for(pos in 0..minOf(31,rows.size-1)){
                val row=rows.singleOrNull{it.row==pos} ?: return null
                if(!row.enabled || !page.readable(row) || row.column !in listOf(null,0) || row.box.top<end || !inside(list.box,row.box))return null
                end=row.box.bottom
                val group=page.nodes.filter{it.path==row.path||it.path.startsWith(row.path+"/")}
                val ad=page.advertisingNear(row)
                val isVideo=group.any{AgentBuddyProof.result(it.id)}
                val other=group.any{it.id in playlistRow || it.id in channelRow}
                // Unknown classification, a private row or nested collection prevents safe counting.
                if(group.any{!page.readable(it)||it.edit||it.collection!=Policy.CollectionAxis.NONE} ||
                    !ad && isVideo==other)return null
                if(ad||other){if(!pick.videosOnly && pos==pick.position)return null;continue}
                if((if(pick.videosOnly)videos++ else pos)!=pick.position)continue
                val i=page.targets.indices.singleOrNull{i->
                    val t=page.targets[i];val n=page.nodes[t.index]
                    n in group && n.id in setOf("video_renderer","video_item","video_card","video_title","compact_video_renderer") &&
                        n.kind==Policy.Role.BUTTON && !n.active() && "tap" in t.verbs &&
                        t.label.length in 2..64 && page.resolveLabel("tap",t.label)==i && Policy.authorized(page,page,i,"tap","")
                } ?: return null
                return AgentChannel(page,i,page.targets[i].label,Stage.PLAY)
            }
            return null
        }

        /** Select an exact user-named video on the current visible list, not an inferred
         * title, creator channel, similar result, playlist, ad or position. Unlike an ordinal,
         * this can match a later visible segment of an indexed list. No global uniqueness
         * outside the current fully inspected public list is claimed. */
        fun searchNamedVideo(page:Policy.Page,expected:String,requestedTitle:String):AgentChannel?{
            if(!eligible(page)||!Policy.permittedQuery(expected)||!ChannelObjective.validVideoTitle(requestedTitle))return null
            val header=page.nodes.singleOrNull{AgentBuddyProof.header(it.id)} ?: return null
            if(!page.readable(header)||!header.enabled||!(if(header.edit)header.value else header.visibleText).equals(expected,true))return null
            fun inside(a:Policy.Box,b:Policy.Box)=b.left>=a.left&&b.top>=a.top&&b.right<=a.right&&b.bottom<=a.bottom&&b.left<b.right&&b.top<b.bottom
            val list=page.nodes.singleOrNull{page.readable(it)&&it.enabled&&it.collection==Policy.CollectionAxis.VERTICAL&&it.id in resultContainers&&inside(page.frame,it.box)} ?: return null
            val prefix=list.path+"/"
            val rows=page.nodes.filter{it.path.startsWith(prefix)&&it.row!=null&&
                page.nodes.none{a->a.path.startsWith(prefix)&&it.path.startsWith(a.path+"/")&&
                    (a.row!=null||a.collection!=Policy.CollectionAxis.NONE)}}
            if(rows.size !in 1..32||rows.distinctBy{it.row}.size!=rows.size)return null
            fun named(n:Policy.Node)=n.labels.any{it.equals(requestedTitle,true)}||n.visibleText?.equals(requestedTitle,true)==true
            val listNodes=page.nodes.filter { it.path.startsWith(prefix) }
            if(listNodes.distinctBy { it.path }.size!=listNodes.size ||
                listNodes.any { n-> named(n)&&rows.none { r->n.path==r.path||n.path.startsWith(r.path+"/") } })return null
            var end=header.box.bottom
            var found:Int?=null
            var exactRows=0
            for(row in rows.sortedBy { it.row }){
                if(row.row!!<0||row.column !in listOf(null,0)||!row.enabled||!page.readable(row)||
                    row.box.top<end||!inside(list.box,row.box))return null
                end=row.box.bottom
                val group=page.nodes.filter{it.path==row.path||it.path.startsWith(row.path+"/")}
                if(group.any{!page.readable(it)||it.edit||it.collection!=Policy.CollectionAxis.NONE||!inside(row.box,it.box)})return null
                val ad=page.advertisingNear(row)
                val video=group.any{AgentBuddyProof.result(it.id)}
                val other=group.any{it.id in playlistRow||it.id in channelRow}
                if(!ad&&video==other)return null // ambiguous/unknown type
                if(!group.any(::named))continue
                if(++exactRows!=1||ad||other||!video)return null
                val index=page.targets.indices.singleOrNull{i->
                    val t=page.targets[i];val n=page.nodes[t.index]
                    n in group && n.enabled && AgentBuddyProof.result(n.id) && n.kind==Policy.Role.BUTTON && !n.active() &&
                        "tap" in t.verbs&&t.label.equals(requestedTitle,true)&&ChannelObjective.validVideoTitle(t.label)&&
                        page.resolveLabel("tap",t.label)==i&&Policy.authorized(page,page,i,"tap","")
                } ?: return null
                found=index
            }
            val i=found ?: return null
            return AgentChannel(page,i,page.targets[i].label,Stage.PLAY)
        }

        private fun Policy.Node.active() = selected || checked == true
        // Some transitions briefly expose both old and new sort states. A "Latest"
        // label alone cannot establish the order while another chip in its strip is active.
        private fun Policy.Page.conflictingSelection(anchor: Policy.Node, family: Set<String>) =
            nodes.any { it.path != anchor.path && it.id in family && it.active() &&
                it.box.top < anchor.box.bottom && anchor.box.top < it.box.bottom }
        private fun latestChip(page: Policy.Page) = page.nodes.singleOrNull { node ->
            !node.unsafe && node.enabled && node.id in sortChips &&
                node.labels.any { it.lowercase(Locale.ROOT) in setOf("latest","सबसे नए","नवीनतम") }
        }

        fun planLatest(page: Policy.Page): AgentChannel? {
            if (!eligible(page) || page.nodes.any { AgentBuddyProof.header(it.id) }) return null
            val channel = channelName(page) ?: return null
            val tab = videoTab(page) ?: return null
            fun navigation(node: Policy.Node, stage: Stage): AgentChannel? {
                if (node.kind != Policy.Role.BUTTON || node.active()) return null
                val label = node.labels.distinct().singleOrNull() ?: return null
                val i = page.resolveLabel("tap",label) ?: return null
                if (page.nodes[page.targets[i].index] !== node || !Policy.authorized(page,page,i,"tap","")) return null
                return AgentChannel(page,i,channel,stage)
            }
            if (!tab.selected) return navigation(tab,Stage.VIDEOS)
            if (page.conflictingSelection(tab,tabs)) return null
            val sort = latestChip(page) ?: return null
            if (sort.box.top < tab.box.bottom) return null
            if (!sort.active()) return navigation(sort,Stage.LATEST)
            return latest(page)
        }

        /** Never infer upload order from geometry or a recommended video on Home. */
        fun latest(page: Policy.Page): AgentChannel? {
            if (!eligible(page) || channelName(page)==null || page.nodes.any { AgentBuddyProof.header(it.id) }) return null
            val tab = videoTab(page)?.takeIf { it.selected && !page.conflictingSelection(it,tabs) } ?: return null
            val sort = latestChip(page)?.takeIf { it.active() && !page.conflictingSelection(it,sortChips) } ?: return null
            val index = page.resolveLabel("tap","first video") ?: return null
            val target = page.targets[index]
            val node = page.nodes[target.index]
            if (sort.box.top < tab.box.bottom || node.box.top < sort.box.bottom ||
                node.kind != Policy.Role.BUTTON || page.advertisingNear(node) || !AgentBuddyProof.result(node.id) ||
                node.selected || target.label.length !in 2..64 ||
                page.resolveLabel("tap",target.label)!=index ||
                !Policy.authorized(page,page,index,"tap","")) return null
            return AgentChannel(page,index,target.label,Stage.PLAY)
        }

        private fun eligible(page: Policy.Page) =
            page.pkg == AgentBuddyProof.packageName && page.window >= 0 &&
                !page.context.multiWindow && !page.context.keyboardVisible &&
                page.nodes.none { it.announcesLoading || it.kind in setOf(Policy.Role.DIALOG, Policy.Role.WEB_CONTENT,
                    Policy.Role.OTHER_FIELD, Policy.Role.DROPDOWN) || "suggestion" in it.id }

        fun match(page: Policy.Page): AgentChannel? {
            if (!eligible(page)) return null
            val header = page.nodes.singleOrNull { AgentBuddyProof.header(it.id) } ?: return null
            if (header.unsafe || !header.enabled) return null
            val name = (if (header.edit) header.value else header.visibleText) ?: return null
            if (name.length !in 2..52 || !Policy.permittedQuery(name) || !Policy.permittedLabel(name)) return null
            // Some builds label the navigation action rather than the name alone.
            // Never use a substring, fuzzy match or an ordinal fallback.
            val descriptions = listOf("Go to channel $name","Go to channel, $name","Open channel $name",
                "View channel $name","$name चैनल खोलें")
            val matches = page.targets.indices.filter { i ->
                val target = page.targets[i]
                val node = page.nodes[target.index]
                val named = node.id in channels && target.label.equals(name,true)
                val described = (node.id.isEmpty() || node.id in channels) &&
                    descriptions.any { it.equals(target.label,true) }
                (named || described) && !page.advertisingNear(node) && node.kind == Policy.Role.BUTTON && !node.selected &&
                    node.box.top >= header.box.bottom && "tap" in target.verbs &&
                    page.resolveLabel("tap",target.label)==i &&
                    Policy.authorized(page,page,i,"tap","")
            }
            val index = matches.singleOrNull() ?: return null
            // A channel byline on a video card is not an independent channel result.
            val node = page.nodes[page.targets[index].index]
            if (page.nodes.any { ancestor -> node.path.startsWith(ancestor.path+"/") &&
                    (AgentBuddyProof.result(ancestor.id) || ancestor.id in playlistRow || flagged(ancestor) || ancestor.tap || ancestor.unsafe) }) return null
            return AgentChannel(page,index,name)
        }
    }
}
