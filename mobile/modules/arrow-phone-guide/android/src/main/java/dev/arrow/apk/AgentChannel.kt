package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy
import java.util.Locale

/** A local, reviewed YouTube search result. No model, coordinates or retained Android nodes. */
internal class AgentChannel private constructor(
    val before: Policy.Page, val index: Int, val name: String, val stage: Stage = Stage.CHANNEL
) {
    enum class Stage { CHANNEL, VIDEOS, LATEST, PLAY }
    val video get() = stage == Stage.PLAY
    var next: AgentChannel? = null
        private set
    val actionLabel get() = before.targets[index].label
    private var consumed = false
    private var firstProof: Long? = null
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
        next = null
        val tab = videoTab(page)
        val onChannel = channelName(page)?.equals(name,true) == true && tab != null && !page.conflictingSelection(tab,tabs)
        val same = eligible(page) && page.window == before.window && page.frame == before.frame &&
            page.context == before.context && page.nodes != before.nodes && page.time > sent &&
            now - sent in 1..5_000 && now - page.time in 0..500 &&
            page.nodes.none { AgentBuddyProof.header(it.id) } &&
            when(stage) {
                Stage.CHANNEL -> onChannel
                Stage.VIDEOS -> onChannel && tab?.selected == true
                Stage.LATEST -> onChannel && tab?.selected == true && latestChip(page)?.let { it.active() && !page.conflictingSelection(it,sortChips) } == true
                Stage.PLAY -> playback(page,name)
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
        return true
    }

    companion object {
        private val channels = setOf("channel_renderer","channel_item","channel_name","channel_title","channel_avatar")
        private val titles = setOf("channel_header_title","channel_page_title","channel_header_name","channel_title")
        private val tabs = setOf("channel_tab","channel_tabs","tab_title","tab_text","tabs")
        private val sortChips = setOf("sort_chip","chip","chip_text")
        private val playerControls = setOf("pause_button","play_button","play_pause_button")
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
        class Sequence(val prefix:String,val play:Boolean)
        private val join=Regex("""(?iu)(?: *, *| +(?:(?:and )?then|and|aur phir|phir|aur|और फिर|फिर|और) +)(?:(?:and then|then|and|aur|phir|और|फिर) +)?""")
        @JvmStatic fun sequence(text:String):Sequence? {
            if(text.length !in 1..160)return null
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

        private fun playback(page: Policy.Page, title: String) =
            page.nodes.singleOrNull { it.id in setOf("watch_title","player_video_title") }
                ?.let { !it.unsafe && it.enabled && it.labels.distinct().singleOrNull() == title } == true &&
            page.nodes.filter { it.id in playerControls }.singleOrNull()?.let { node ->
                !node.unsafe && node.enabled && node.tap && !node.edit && node.kind == Policy.Role.BUTTON &&
                    node.id != "play_button" && node.labels.isNotEmpty() &&
                    node.labels.all { it.lowercase(Locale.ROOT) in pauseLabels }
            } == true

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
                node.kind != Policy.Role.BUTTON || !AgentBuddyProof.result(node.id) ||
                node.selected || target.label.length !in 2..64 ||
                page.resolveLabel("tap",target.label)!=index ||
                !Policy.authorized(page,page,index,"tap","")) return null
            return AgentChannel(page,index,target.label,Stage.PLAY)
        }

        private fun eligible(page: Policy.Page) =
            page.pkg == AgentBuddyProof.packageName && page.window >= 0 &&
                !page.context.multiWindow && !page.context.keyboardVisible &&
                page.nodes.none { it.kind in setOf(Policy.Role.DIALOG, Policy.Role.WEB_CONTENT,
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
                (named || described) && node.kind == Policy.Role.BUTTON && !node.selected &&
                    node.box.top >= header.box.bottom && "tap" in target.verbs &&
                    page.resolveLabel("tap",target.label)==i &&
                    Policy.authorized(page,page,i,"tap","")
            }
            val index = matches.singleOrNull() ?: return null
            // A channel byline on a video card is not an independent channel result.
            val node = page.nodes[page.targets[index].index]
            if (page.nodes.any { ancestor -> node.path.startsWith(ancestor.path+"/") &&
                    (AgentBuddyProof.result(ancestor.id) || ancestor.tap || ancestor.unsafe) }) return null
            return AgentChannel(page,index,name)
        }
    }
}
