package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import org.json.JSONArray
import org.json.JSONObject

internal class AgentRuntime(private val goal:Goal,private val port:Port,private val model:AgentBrain.AdaptiveModel?=null) {
    enum class Mode { REVIEW, SHOW, DO }
    enum class Cue(val language:String,val words:String) {
        TAP("en","Tap the blue ring."), SCROLL("en","Swipe up inside the blue ring."),
        TAP_HI("hi","नीले घेरे पर टैप करें।"), SCROLL_HI("hi","नीले घेरे में ऊपर स्वाइप करें।"),
        TAP_MIX("hi","Blue ring pe tap karo."), SCROLL_MIX("hi","Blue ring mein swipe up karo.")
    }
    // A single verified search may qualify the next local utterance. No stored
    // node, coordinate, permission to act, or provider-facing conversation log.
    class SearchScope(val pkg:String,val window:Int,private val revision:Long,private val stop:Long) {
        fun same(other:SearchScope?)=other!=null && window>=0 && pkg==other.pkg &&
            window==other.window && revision==other.revision && stop==other.stop
    }
    class SearchFollowUp {
        private class Entry(val source:SearchScope,val query:String,val at:Long)
        private var entry:Entry?=null
        class Request(val source:SearchScope,val result:Goal?,val transfer:VoiceAppSearch?)
        fun clear(){entry=null}
        fun verified(source:SearchScope,words:String,now:Long):Boolean {
            clear()
            if(now<0 || !source.same(source) || !P.allowedPackage(source.pkg) ||
                words.length !in 2..64 || !P.permittedLabel(words) || !P.permittedQuery(words))return false
            entry=Entry(source,words,now)
            return true
        }
        fun take(words:String,current:SearchScope?,now:Long):Request? {
            val last=entry ?: return null
            clear()
            if(now-last.at !in 0L until 60_000L || !last.source.same(current))return null
            val phrase=normalize(words)
            if(open.matches(phrase))return Request(last.source,Goal.resumeResult(last.query),null)
            val app=destination(phrase) ?: return null
            val input=VoiceAppSearch.parse("search $app for ${last.query}") ?: return null
            if(input.launch!="open $app" || input.words!=last.query || input.draft)return null
            return Request(last.source,null,input)
        }
        companion object {
            private val open=Regex("""(?iu)(?:open (?:it|that|that result|the exact match)|(?:ise|isko|wahi) kholo|इसे खोलो|वही खोलो)""")
            private val transfer=Regex("""(?iu)search (?:for )?(?:the same(?: thing)?|that|it) (?:in|on) (.+)""")
            private val hindi=Regex("""(?iu)(.+?) (?:mein|me|में) (?:bhi wahi|wahi|वही|भी वही) (?:search karo|सर्च करो|खोजो)""")
            private fun normalize(words:String)=words.trim().replaceFirst(Regex("""(?iu)^(?:now|ab|अब) +"""),"")
            private fun destination(s:String)=(transfer.matchEntire(s) ?: hindi.matchEntire(s))?.groupValues?.get(1)
            @JvmStatic fun requested(words:String)=normalize(words).let{open.matches(it) || destination(it)!=null}
        }
    }
    class Goal private constructor(val labels:List<String>,val ai:Boolean,val tabs:Set<Int>,val taps:Set<Int>,val search:VoiceAppSearch?=null,
        val searchIndex:Int=if(search==null)-1 else labels.lastIndex, val resultIndex:Int=-1, val intent:Boolean=false,
        val mode:Mode=Mode.REVIEW,private val style:String="en",val expectedResult:String?=null,val visibleOnly:Boolean=false) {
        fun cue(scroll:Boolean)=when(style){
            "hi"->if(scroll)Cue.SCROLL_HI else Cue.TAP_HI
            "mix"->if(scroll)Cue.SCROLL_MIX else Cue.TAP_MIX
            else->if(scroll)Cue.SCROLL else Cue.TAP
        }
        val summary=labels.mapIndexed { i,label -> if(i==searchIndex)"$label “${search?.words}”" else label }.joinToString(" → ")
        val localOnly get()=visibleOnly || search!=null || resultIndex>=0
        val startsWithSearch get()=searchIndex==0
        companion object {
            private val first=Regex("""(?iu)(?:please )?(?:navigate to|go to|take me to|switch to|select|tap(?: on)?|open(?: the)?(?= .+ (?:tab|button)$)) (.+)""")
            private val suffix=Regex("""(?iu)(?:mujhe |मुझे )?(.+?) (?:par tap karo|pe tap karo|tab kholo|पर टैप करो|टैब खोलो|par jao|pe jao|पर जाओ)""")
            private val split=Regex("""(?iu) *,? (?:and then|then|aur phir|phir|फिर) """)
            private val unsafe=Regex("""(?iu)(?:^| )(?:not|don't|instead|except|unless|if|or|and|aur|mat|nahi|नहीं|या|और|अगर|stop|cancel|type|search|launch|play|scroll|swipe)(?: |$)""")
            private val meaning=Regex("""(?iu)(?:in this app |here )?(?:i want to see|show me where to find|take me where i can see|help me find|mujhe dikhao|मुझे दिखाओ) (.+)""")
            private val result=Regex("""(?iu)(?:(?:open|select|tap) (?:the )?(?:matching|exact) result|matching result kholo|मिलता हुआ परिणाम खोलो)""")
            @JvmStatic fun resultRequest(text:String)=result.matches(text.trim())
            internal fun resumeResult(query:String)=Goal(listOf("Matching result"),false,emptySet(),emptySet(),
                resultIndex=0,expectedResult=query)
            @JvmStatic fun editor(input:VoiceAppSearch)=Goal(listOf(if(input.draft)"Type in Search" else "Search"),false,emptySet(),emptySet(),input)
            private val show=Regex("""(?iu)^(?:show me(?: where to find| how to)?|guide me(?: to)?|mujhe dikhao|मुझे दिखाओ) +""")
            private val run=Regex("""(?iu)^(?:do it for me|mere liye karo|मेरे लिए करो) *,? +""")
            // Only after the launcher confirms there are zero matching installed apps.
            @JvmStatic fun afterLauncherMiss(raw:String):Goal? {
                val name=DeviceVoiceLaunch.query(raw) ?: return null
                if(name.endsWith(" app",true) || name.endsWith(" ऐप") ||
                    !LocalTabWords.eligibleLabel(name) || !BuddyVoiceChoice.eligible(name) ||
                    unsafe.containsMatchIn(name) || !P.permittedLabel(name))return null
                return Goal(listOf(name),false,emptySet(),emptySet(),visibleOnly=true)
            }
            @JvmStatic fun modeRequest(raw:String)=show.containsMatchIn(raw.trim()) || run.containsMatchIn(raw.trim())
            @JvmStatic fun parse(raw:String):Goal? {
                if(raw.length !in 4..140 || !P.safeText(raw))return null
                val s=raw.trim().trimEnd('.','।')
                if(!modeRequest(s))return parseSteps(s)
                val guide=show.containsMatchIn(s)
                val body=(if(guide)show else run).replaceFirst(s,"")
                val parts=body.split(split)
                if(parts.size !in 1..6 || parts.any{it.isBlank() || modeRequest(it)})return null
                val commands=parts.map{part->
                    if(first.matches(part) || suffix.matches(part))part
                    else "go to "+part.replaceFirst(Regex("""(?iu)^open +"""),"")
                }
                val steps=parseSteps(commands.joinToString(" then ")) ?: return null
                if(steps.localOnly || steps.intent || steps.ai)return null
                val style=when{
                    s.any{it in 'ऀ'..'ॿ'}->"hi"
                    Regex("""(?iu)\b(?:mujhe|dikhao|kholo|karo|phir|jao)\b""").containsMatchIn(s)->"mix"
                    else->"en"
                }
                return Goal(steps.labels,false,steps.tabs,steps.taps,mode=if(guide)Mode.SHOW else Mode.DO,style=style)
            }
            private fun parseSteps(raw:String):Goal? {
                if(raw.length !in 4..140 || !P.safeText(raw))return null
                val s=raw.trim().trimEnd('.','।')
                val ai=s.startsWith("use ai to ",true)
                val parts=(if(ai)s.drop(10) else s).split(split)
                if(parts.size !in 1..6)return null
                if(parts.size==1)meaning.matchEntire(parts.single())?.let{match->
                    val destination=match.groupValues[1]
                    if(destination.length !in 2..56 || !P.permittedLabel(destination) ||
                        unsafe.containsMatchIn(destination) || !BuddyVoiceChoice.eligible(destination) ||
                        !destination.matches(Regex("""[\p{L}\p{M}]+(?:[ -][\p{L}\p{M}]+){0,8}""")))return null
                    return Goal(listOf(destination),ai,emptySet(),emptySet(),intent=true)
                }
                val pick=parts.indexOfFirst(::resultRequest)
                if(pick>=0){
                    if(ai || parts.count(::resultRequest)!=1)return null
                    val prefix=if(pick==0)null else parseSteps(parts.take(pick).joinToString(" then ")) ?: return null
                    if(prefix!=null && (prefix.ai || prefix.search?.draft!=false))return null
                    val suffix=if(pick==parts.lastIndex)null else parseSteps(parts.drop(pick+1).joinToString(" then ")) ?: return null
                    if(suffix!=null && (suffix.ai || suffix.localOnly || suffix.intent))return null
                    val labels=prefix?.labels.orEmpty()+"Matching result"+suffix?.labels.orEmpty()
                    fun shifted(indices:Set<Int>?)=indices.orEmpty().map{it+pick+1}
                    return Goal(labels,false,prefix?.tabs.orEmpty()+shifted(suffix?.tabs),
                        prefix?.taps.orEmpty()+shifted(suffix?.taps),prefix?.search,prefix?.searchIndex ?: -1,pick)
                }
                val input=VoiceAppSearch.parse(parts.last())?.takeIf{it.launch==null}
                if(input!=null){
                    if(ai)return null
                    if(parts.size==1)return editor(input)
                    val firstSteps=parseSteps(parts.dropLast(1).joinToString(" then ")) ?: return null
                    if(firstSteps.ai || firstSteps.search!=null || firstSteps.intent)return null
                    return Goal(firstSteps.labels+editor(input).labels,false,firstSteps.tabs,firstSteps.taps,input)
                }
                val tabs=parts.indices.filter{Regex("""(?iu) (?:tab|tab kholo|टैब खोलो)$""").containsMatchIn(parts[it])}.toSet()
                val labels=parts.mapIndexed { i,part ->
                    val name=(first.matchEntire(part) ?: suffix.matchEntire(part))?.groupValues?.get(1)
                        ?: return null
                    name.replaceFirst(Regex("""(?iu)^the """),"").replace(Regex("""(?iu) (?:tab|button)$"""),"").takeIf {
                        it.length in 2..40 && P.permittedLabel(it) && !unsafe.containsMatchIn(it) &&
                            it.matches(Regex("""[\p{L}\p{M}\p{N}]+(?:[ -][\p{L}\p{M}\p{N}]+){0,5}"""))
                    } ?: return null
                }
                if(tabs.any{DevicePublicNavigation.goal(labels[it])==null && !LocalTabWords.eligibleLabel(labels[it])})return null
                val taps=parts.indices.filter{Regex("""(?iu)^(?:please )?tap | (?:par tap karo|pe tap karo|पर टैप करो)$""").containsMatchIn(parts[it])}.toSet()
                return Goal(labels,ai,tabs,taps)
            }
        }
    }
    enum class SearchState { OPEN, TYPE, SUBMIT, WAIT, TYPED, RESULTS, STOP }
    interface Editor {
        fun sample():SearchState
        fun confirm():Boolean
        fun close()
    }
    data class RouteKey(val pkg:String,val window:Int,val destination:String,val fingerprint:String)
    class Hints {
        private var saved:Pair<RouteKey,String>?=null
        private var at=0L
        fun clear(){saved=null}
        fun save(key:RouteKey,label:String,now:Long){
            if(label !in DevicePublicNavigation.intermediate || DevicePublicNavigation.goal(key.destination)==null)return
            saved=key to label
            at=now
        }
        fun take(key:RouteKey,now:Long):String? {
            val prior=saved ?: return null
            clear()
            return prior.second.takeIf{prior.first==key && now-at in 0L until 60_000L}
        }
    }
    interface Port {
        fun hints():Hints?=null
        fun endEditing(){}
        fun spotlight(page:P.Page,index:Int,cue:Cue):Boolean=false
        fun hideSpotlight(){}
        fun editor(input:VoiceAppSearch):Editor?
        fun reviewSearch(prompt:String,accept:()->Unit)
        fun now():Long
        fun active():Boolean
        fun read():P.Page?
        fun later(ms:Long,run:()->Unit)
        fun review(label:String,accept:()->Unit)
        fun share(labels:List<String>,accept:()->Unit)
        fun locate(page:P.Page,label:String,reply:(Boolean)->Unit)
        fun perform(page:P.Page,index:Int,step:AgentStep):Boolean
        fun plan(work:()->Int,reply:(Int)->Unit)
        fun clear(){}
        fun finish(message:String)
    }
    private data class Choice(val index:Int,val step:AgentStep,val direct:Boolean,val auto:Boolean)
    private data class Attempt(val goal:Int,val verb:String,val label:String,val layout:List<String>)
    private val attempts=linkedSetOf<Attempt>()
    private val history=mutableListOf<String>()
    private val screens=mutableListOf<List<String>>()
    private var next=0
    fun completed(request:Goal)=request===goal && closed && next==goal.labels.size
    private var turns=0
    private var inputs=0
    private var failures=0
    private var calls=0
    private var rescued=false
    private var visualUsed=false
    private var generation=0
    private var closed=false
    private val start=port.now()
    private var initial:P.Page?=null
    private var editing:Editor?=null
    private var learned:Pair<RouteKey,String>?=null
    private fun routeKey(page:P.Page):RouteKey? {
        if(goal.localOnly || goal.labels.size!=1 || port.hints()==null || page.nodes.any{it.edit || it.unsafe})return null
        val destination=DevicePublicNavigation.goal(wanted) ?: return null
        val fingerprint=DeviceScreenProjection.snapshot(page)?.fingerprint ?: return null
        return RouteKey(page.pkg,page.window,destination,fingerprint)
    }
    private var nominated:String?=null
    private val wanted get()=nominated ?: goal.labels[next]

    fun cancel(){
        if(closed)return
        closed=true
        generation++
        editing?.close();editing=null
        port.clear()
        model?.cancel()
    }
    private fun finish(message:String){
        if(closed)return
        cancel()
        port.finish(message)
    }
    private fun current(token:Int):Boolean {
        if(closed || token!=generation)return false
        if(port.now()-start !in 0L until 75_000L || !port.active() || model?.active()==false){
            finish("Navigation stopped · scope changed or expired")
            return false
        }
        return true
    }
    private fun read():P.Page? {
        val p=port.read() ?: return null
        val origin=initial
        if(origin!=null && (p.pkg!=origin.pkg || p.window!=origin.window || p.frame!=origin.frame || p.context!=origin.context))return null
        if(!P.allowedPackage(p.pkg) || p.window<0 || p.context.multiWindow || p.context.keyboardVisible ||
            p.dialogVisible || p.nodes.size !in 1..220 || port.now()-p.time !in 0L..750L ||
            p.nodes.any{it.foreignResource || it.kind in setOf(P.Role.WEB_CONTENT,P.Role.OTHER_FIELD) ||
                it.labels.any(P::sensitive)})return null
        if(origin==null)initial=p
        return if(goal.localOnly || p.loading)p else P.navigationIcon(p,wanted)
    }
    // Some apps expose a repeated group of buttons without TabWidget semantics.
    // This is a review-only fallback. Never treat it as a structural tab grant.
    private fun grouped(p:P.Page,node:P.Node):List<String>? {
        val parent=node.path.substringBeforeLast('/',"")
        if(parent.isEmpty() || node.id.isBlank() || p.nodes.any{it.edit || it.unsafe || it.foreignResource ||
            it.tabSemantic || it.role=="android.widget.TabWidget" || it.checked!=null})return null
        val peers=p.nodes.filter{it.path.substringBeforeLast('/',"")==parent && it.tap}
        if(peers.size !in 2..12 || node !in peers || peers.count{it.selected}>1)return null
        val names=mutableSetOf<String>()
        for(n in peers){
            val name=n.labels.singleOrNull() ?: return null
            if(n.kind!=P.Role.BUTTON || n.id!=node.id || n.role!=node.role || !p.readable(n) ||
                !n.enabled || n.row!=null || n.column!=null || n.clippedAtWindow || !P.permittedLabel(name) ||
                !names.add(name.lowercase()) || p.nodes.any{other->other!==n &&
                    (other.path.startsWith(n.path+"/") || other.tap && other.box.overlaps(n.box))})return null
        }
        return listOf(parent,node.id,node.role)+names.sorted()
    }
    private fun at(p:P.Page,label:String):Boolean {
        val node=p.nodes.singleOrNull{n->n.labels.any{it.equals(label,true)}} ?: return false
        if(next in goal.tabs && label.equals(wanted,true)){
            val local=LocalTabWords.reviewed(label,"local",p.pkg,p.window,0,0,p.time)
            val o=if(local==null)DeviceScreenProjection.snapshot(p)
                else DeviceScreenProjection.snapshotAuthoredTab(p,emptyMap(),false,"local",local)
            return o?.elements?.singleOrNull{it.label.equals(label,true) && it.publicTabMember}?.selected==true ||
                node.selected && grouped(p,node)!=null
        }
        return p.readable(node) && node.enabled && !node.clippedAtWindow && node.checked==null &&
            (node.heading || node.selected && node.kind==P.Role.BUTTON)
    }
    private fun structural(p:P.Page,t:P.Target):Boolean {
        val receipt=LocalTabWords.reviewed(t.label,"local",p.pkg,p.window,0,0,p.time)
        val page=if(receipt==null)DeviceScreenProjection.snapshot(p)
            else DeviceScreenProjection.snapshotAuthoredTab(p,emptyMap(),false,"local",receipt)
        return page?.elements?.singleOrNull{it.publicTabMember && it.label.equals(t.label,true)}?.let{
            it.enabled && !it.selected && it.clickable && it.checked==null && "TAP" in it.actions
        }==true
    }
    private fun control(p:P.Page,index:Int,direct:Boolean):Choice? {
        val t=p.targets[index]
        val n=p.nodes[t.index]
        if(!p.readable(n) || n.kind!=P.Role.BUTTON || n.checked!=null || n.selected || n.clippedAtWindow ||
            !P.permittedLabel(t.label) || n.id.isNotBlank() && !P.permittedLabel(n.id) ||
            p.resolveLabel("tap",t.label)!=index || p.nodes.count{it.labels.any{v->v.equals(t.label,true)}}!=1 ||
            p.nodes.any { it!==n && (it.tap || it.edit || it.checked!=null) && it.box.overlaps(n.box) })return null
        val auto=direct && !goal.visibleOnly && nominated==null && structural(p,t)
        if(direct && next in goal.tabs && !auto && grouped(p,n)==null)return null
        return Choice(index,AgentStep("tap",t.label,""),direct,auto)
    }
    private fun layout(p:P.Page)=p.targets.map{it.verbs.joinToString()+"/"+it.label.lowercase()}.sorted() +
        p.nodes.filter{it.selected || it.heading || it.row!=null || it.labels.isNotEmpty() && p.nodes.any{n->n.scrollable && it.path.startsWith(n.path+"/")}}
            .map{it.labels.joinToString()+"@"+it.box.top}
    private fun key(p:P.Page,c:Choice)=Attempt(next,c.step.verb,c.step.label,layout(p))
    private fun resultChoice(p:P.Page):Choice? {
        val field=p.nodes.singleOrNull{it.edit && it.kind==P.Role.SEARCH_FIELD && it.appOwnedId} ?: return null
        val query=goal.expectedResult ?: goal.search?.words ?: field.value ?: return null
        if(query.length !in 2..64 || !P.permittedQuery(query) || !P.permittedLabel(query) ||
            field.value!=query || !P.searchField(listOf(field.id)))return null
        val bounds=AgentSearchResultCheck.handoffRow(p,query) ?: return null
        val row=p.nodes.singleOrNull{it.row!=null && it.box==bounds} ?: return null
        val i=p.resolveLabel("tap",query) ?: return null
        val target=p.targets[i]
        val node=p.nodes[target.index]
        fun within(n:P.Node)=n.path==row.path || n.path.startsWith(row.path+"/")
        if(!target.label.equals(query,true) || !within(node) || !row.box.overlaps(node.box) ||
            p.nodes.any{within(it) && (it.unsafe || it.checked!=null || it.edit || it.tap && it!==node)} ||
            p.nodes.count{within(it) && p.readable(it) && it.visibleText?.equals(query,true)==true}!=1)return null
        return control(p,i,true)
    }
    private fun detail(p:P.Page,name:String):Boolean {
        if(p.nodes.any{it.edit || it.labels.any{v->v.equals("Search results",true)}})return false
        val title=p.nodes.singleOrNull{it.heading && !it.tap && it.enabled && p.readable(it) &&
            !it.clippedAtWindow && it.visibleText?.equals(name,true)==true} ?: return false
        return p.nodes.none{(it===title || title.path.startsWith(it.path+"/")) &&
            (it.row!=null || it.collection!=P.CollectionAxis.NONE)}
    }
    // Only the verified new panel can supply these candidates. A persistent toolbar
    // must not hide newly revealed routes or get selected a second time.
    private var panel:Pair<P.Page,List<Choice>>?=null
    private var localDetours=0
    private fun revealed(before:P.Page,after:P.Page):List<Choice>{
        if(goal.localOnly || after.nodes.any{it.unsafe || it.edit} ||
            after.findText(wanted) || after.loading)return emptyList()
        val visible=after.targets.indices.mapNotNull { i->
            val t=after.targets[i]
            val public=DeviceScreenProjection.isPublicCaption(t.label.lowercase())
            if("tap" !in t.verbs || before.findText(t.label) ||
                !public && (!LocalTabWords.eligibleLabel(t.label) || guideLabel(t.label)==null))null
            else control(after,i,false)
        }
        if(model==null){
            // A new panel can contain unrelated actions. Only suggest a single
            // newly exposed button, never the last survivor of filtering a list.
            if(goal.mode==Mode.SHOW || localDetours>=2 || visible.size!=1)return emptyList()
            val candidate=after.nodes[after.targets[visible.single().index].index]
            val added=after.nodes.singleOrNull{n->n.tap && before.nodes.none{
                it.tap && it.path==n.path && it.labels==n.labels && it.id==n.id
            }}
            if(added!==candidate || candidate.labels.size!=1 || candidate.row!=null ||
                candidate.column!=null || candidate.scrollable || after.iconCaption!=null ||
                !LocalTabWords.eligibleLabel(visible.single().step.label))return emptyList()
        }
        return visible.takeIf{it.size<=5}.orEmpty()
    }
    private fun choices(p:P.Page):List<Choice> {
        if(next==goal.resultIndex)return listOfNotNull(resultChoice(p))
        val exact=p.targets.indices.filter{p.targets[it].label.equals(wanted,true) && "tap" in p.targets[it].verbs}
        if(exact.isNotEmpty() || p.findText(wanted))return listOfNotNull(exact.singleOrNull()?.let{control(p,it,true)})
        panel?.let{(snapshot,candidates)->
            if(p.changeSince(snapshot)==P.Change.STABLE)
                return candidates.filter{key(p,it) !in attempts && control(p,it.index,false)==it}
        }
        if(goal.visibleOnly)return emptyList()
        val list=p.nodes.singleOrNull{it.scrollable}
        val scroll=p.resolveLabel("forward","")?.takeIf { list!=null && p.readable(list) && list===p.nodes[p.targets[it].index] &&
            list.collection!=P.CollectionAxis.HORIZONTAL && list.kind==P.Role.LIST && !list.tap && !list.edit &&
            !list.clippedAtWindow && list.checked==null && p.nodes.any{n->n.path.startsWith(list.path+"/") && n.labels.isNotEmpty()} }
            ?.let{Choice(it,AgentStep("forward","",""),false,true)}
        val options=p.targets.indices.mapNotNull { i ->
            val t=p.targets[i]
            if(t.label in DevicePublicNavigation.intermediate || model!=null && DeviceScreenProjection.isPublicCaption(t.label.lowercase()))
                control(p,i,false) else null
        }
        val routes=(listOfNotNull(scroll)+options).filter{key(p,it) !in attempts}
        if(!goal.intent && routes.isNotEmpty() || model==null || p.nodes.any{it.unsafe || it.edit})return routes
        val named=p.targets.indices.mapNotNull { i ->
            val t=p.targets[i]
            if(!LocalTabWords.eligibleLabel(t.label) || guideLabel(t.label)==null || "tap" !in t.verbs)null
            else control(p,i,false)
        }.filter{key(p,it) !in attempts}
        val additional=named.filter{it !in routes}
        return routes+additional.takeIf{it.size<=5}.orEmpty()
    }
    fun start(){
        if(turns!=0 || closed)return
        if(goal.ai && model==null || goal.localOnly && model!=null)return finish("Planner unavailable")
        port.later(75_000){finish("Navigation timed out")}
        observe()
    }
    private fun <T> cameBack(screen: T, earlier: List<T>): Boolean =
        earlier.size >= 2 && earlier.last() != screen && screen in earlier.dropLast(1)

    private fun nextTurn(): Boolean {
        if (turns == 18) return false
        turns++
        return true
    }

    private fun observe(expected:P.Page?=null){
        val token=++generation
        if(!current(token))return
        if(!nextTurn())return finish("Navigation limit reached")
        if(goal.search!=null && next==goal.searchIndex){
            val editor=port.editor(goal.search) ?: return finish("Search unavailable here")
            editing=editor
            return searchStep(editor,goal.search,token)
        }
        val page=read() ?: return finish("Screen unavailable or private")
        if(expected!=null && page.changeSince(expected)!=P.Change.STABLE)
            return finish("Action unverified · screen changed")
        if(page.loading)return port.later(400){if(current(token))observe()}
        if(next==goal.resultIndex){
            val match=resultChoice(page) ?: return finish("No unique exact result · choose in the app")
            if(inputs>=10)return finish("Action limit reached")
            return offer(page,match,token)
        }
        val reached=at(page,wanted)
        if(reached && next in goal.taps)return finish("Already visible · no tap sent")
        if(reached)return port.later(300){
            if(current(token)){
                val after=read()
                if(after!=null && after.changeSince(page)==P.Change.STABLE && at(after,wanted))advance()
                else retry()
            }
        }
        if(inputs>=10)return finish("Action limit reached")
        if(next in goal.taps && page.findText(wanted) && !page.targets.any{it.label.equals(wanted,true) && "tap" in it.verbs})
            return finish("No unique tappable control")
        if(panel?.first?.let{page.changeSince(it)!=P.Change.STABLE}==true)panel=null
        val options=choices(page)
        val screen=layout(page)
        val returned=cameBack(screen,screens)
        screens.add(screen)
        if(options.isEmpty() || !options.first().direct && AgentBuddyScreen.iconGuide(page,wanted)!=null)
            return guideOrStop(page,token,"No unique safe route to $wanted")
        if(!options.first().direct && attempts.isEmpty()){
            val hint=routeKey(page)?.let{port.hints()?.take(it,port.now())}
            options.singleOrNull{it.step.label==hint}?.let{return offer(page,it,token)}
        }
        if(goal.intent && !options.first().direct && model==null)return finish("Name a visible control or connect a planner")
        if(options.first().direct || model==null){
            val c=options.firstOrNull{it.auto} ?: options.singleOrNull()
                ?: options.singleOrNull{it.step.label in setOf("Menu","Open menu","More options")}
                ?: return finish("Several routes · name the next control")
            return offer(page,c,token)
        }
        val extra=options.map{it.step.label}.filter{it.isNotBlank() && !DeviceScreenProjection.isPublicCaption(it.lowercase())}
        if(extra.isEmpty())return plan(page,options,token,returned)
        port.share(extra){
            if(current(token)){
                if(read()?.changeSince(page)!=P.Change.STABLE)retry()
                else plan(page,options,++generation,returned)
            }
        }
    }
    private var opened=false
    private var typed=false
    private var submitted=false
    private var samples=0
    private fun searchStep(editor:Editor,input:VoiceAppSearch,token:Int){
        if(!current(token))return
        if(++samples>36)return finish("Search timed out")
        val state=editor.sample()
        if(!current(token))return
        val prompt=when(state){
            SearchState.STOP->return finish("Search unverified · check the app")
            SearchState.WAIT->return port.later(350){searchStep(editor,input,token)}
            SearchState.TYPED->{
                if(!typed || submitted)return finish("Edit unverified")
                if(!input.draft)return finish("Text verified · submit in app if needed")
                next++
                return finish("Verified · search draft")
            }
            SearchState.RESULTS->{
                if(!typed || input.draft)return finish("Unexpected results")
                editor.close()
                editing=null
                port.endEditing()
                if(goal.resultIndex==next+1)return advance()
                next++
                return finish("Verified · matching search results")
            }
            SearchState.OPEN->if(opened || typed)null else "Open Search?"
            SearchState.TYPE->if(typed)null else "Type “${input.words}”? App may search as you type."
            SearchState.SUBMIT->if(!typed || submitted || input.draft)null else "Submit “${input.words}” with Search?"
        }
        if(prompt==null || inputs>=10)return finish("Search stopped · no repeat")
        val review=++generation
        port.reviewSearch(prompt){
            if(current(review)){
                val lease=++generation
                inputs++
                if(!editor.confirm())finish("Search changed · check the app")
                else {
                    when(state){
                        SearchState.OPEN->opened=true
                        SearchState.TYPE->typed=true
                        SearchState.SUBMIT->submitted=true
                        else->error("Unexpected review")
                    }
                    port.later(350){searchStep(editor,input,lease)}
                }
            }
        }
    }
    private fun guideOrStop(page:P.Page,token:Int,reason:String){
        if(!current(token))return
        if(visualUsed || goal.intent || goal.localOnly || page.findText(wanted) ||
            AgentBuddyScreen.iconGuide(page,wanted)==null && AgentBuddyScreen.iconNodes(page).isEmpty())
            return finish(reason)
        val fresh=read() ?: return finish("Screen unavailable")
        if(fresh.changeSince(page)!=P.Change.STABLE)return retry()
        visualUsed=true
        val lease=++generation
        port.locate(fresh,wanted){found->
            if(current(lease)){
                if(found)watchManual(++generation,0) else finish("No verified visual match")
            }
        }
    }
    private fun watchManual(token:Int,count:Int){
        if(count>=20)return finish("No verified selection")
        port.later(450){
            if(!current(token))return@later
            val p=read() ?: return@later finish("Visual guidance stopped")
            if(!p.loading && at(p,wanted)){
                port.later(300){
                    if(current(token)){
                        val fresh=read()
                        if(fresh!=null && fresh.changeSince(p)==P.Change.STABLE && at(fresh,wanted)){
                            port.hideSpotlight()
                            advance()
                        }
                        else watchManual(token,count+1)
                    }
                }
            }else watchManual(token,count+1)
        }
    }
    private fun plan(page:P.Page,options:List<Choice>,token:Int,returned:Boolean){
        if(++calls>3)return finish("Planning limit reached")
        val recovery=!rescued && (returned || failures>0)
        rescued=rescued || recovery
        val prompt=JSONObject().put("goal",wanted).put("verified",JSONArray(history.takeLast(6)))
            .put("choices",JSONArray().apply{ options.forEachIndexed{i,c->
                put(JSONObject().put("choice",i+1).put("action",c.step.verb).put("label",c.step.label))
            }}).toString()
        port.plan({
            try {
                AgentBrain.parse(checkNotNull(model).chooseStep(prompt,recovery),options.size) ?: 0
            } catch(e:AgentBrain.ProviderException) {
                if(e.issue in setOf(AgentBrain.ProviderIssue.TEMPORARY,AgentBrain.ProviderIssue.TIMEOUT,AgentBrain.ProviderIssue.NETWORK)) -1 else 0
            } catch(_:Exception){0}
        }) response@{n->
            if(current(token)){
                // The model may have been thinking through a screen transition.
                // Discard even a refusal or a network error from an obsolete page.
                val now=read() ?: return@response finish("Screen unavailable or private")
                if(now.changeSince(page)!=P.Change.STABLE){
                    history.add("Screen changed while planning · no action sent")
                    return@response retry()
                }
                val c=options.getOrNull(n-1)
                if(c!=null && goal.intent && c.step.verb=="tap" &&
                    DevicePublicNavigation.meaning(c.step.label) !in setOf("Menu","More options")){
                    nominated=c.step.label
                    val chosen=control(page,c.index,true) ?: return@response finish("Destination unavailable")
                    offer(page,chosen.copy(auto=false),++generation)
                } else if(c!=null)offer(page,c,token)
                else if(n==-1 && !rescued && calls<3 && options.all{it.step.label.isBlank() ||
                    DeviceScreenProjection.isPublicCaption(it.step.label.lowercase())})
                    plan(page,options,++generation,true)
                else guideOrStop(page,token,"No confident route")
            }
        }
    }
    private fun retry(expected:P.Page?=null){
        nominated=null
        if(++failures>2)return finish("Screen kept changing · stopped")
        val token=++generation
        port.later(300){if(current(token))observe(expected)}
    }
    private fun offer(page:P.Page,c:Choice,token:Int){
        val action=key(page,c)
        if(action in attempts)return finish("Repeated action stopped")
        if(goal.mode==Mode.SHOW){
            val fresh=read() ?: return finish("Screen changed")
            if(fresh.changeSince(page)!=P.Change.STABLE || c !in choices(fresh))return retry()
            val lease=++generation
            if(!port.spotlight(fresh,c.index,goal.cue(c.step.verb=="forward")))return finish("Highlight unavailable")
            attempts.add(action)
            return verify(fresh,c,lease,null,0)
        }
        val detour=model==null && !c.direct && panel?.second?.contains(c)==true
        fun dispatch(){
            if(!current(token))return
            val fresh=read() ?: return finish("Screen changed")
            if(fresh.changeSince(page)!=P.Change.STABLE || c !in choices(fresh) ||
                !P.authorized(page,fresh,c.index,c.step.verb,c.step.text))return retry()
            if(!current(token) || !attempts.add(action))return
            val lease=++generation
            inputs++
            if(detour)localDetours++
            val accepted=port.perform(fresh,c.index,c.step)
            if(!accepted){
                if(c.direct)return finish("Action unverified · check the app")
                // A failed callback is not proof that the app did nothing. Observe
                // the same screen for the full verification interval before replanning.
                return verify(fresh,c,lease,null,0,rejected=true)
            }
            verify(fresh,c,lease,null,0)
        }
        val node=page.nodes[page.targets[c.index].index]
        val routine=goal.mode==Mode.DO && c.direct && c.step.verb=="tap" &&
            page.iconCaption==null && node.appOwnedId && node.labels.size==1 &&
            DevicePublicNavigation.goal(c.step.label) in setOf("Photos","Albums","Library","Videos","Explore","Music","Trending") &&
            node.id.lowercase() in setOf(c.step.label.lowercase(),"nav_"+c.step.label.lowercase(),c.step.label.lowercase()+"_tab") &&
            page.nodes.none{it.unsafe || it.edit || it.path.startsWith(node.path+"/")}
        if(detour)port.review("${c.step.label} · possible route to $wanted",::dispatch)
        else if(c.direct && next in goal.tabs && !c.auto)
            port.review("${c.step.label} · button, tab role unavailable",::dispatch)
        else if(c.auto || routine)dispatch()
        else if(page.iconCaption==c.step.label)port.review("${c.step.label} · inferred from navigation ID",::dispatch)
        else port.review(c.step.label,::dispatch)
    }
    private fun verify(before:P.Page,c:Choice,token:Int,prior:P.Page?,count:Int,rejected:Boolean=false){
        val guide=goal.mode==Mode.SHOW
        if(count>=(if(guide)45 else 9) && prior==null)return finish("Could not verify · check the app")
        if(count>=(if(guide)47 else 11))return finish("Could not verify · check the app")
        port.later(320){
            if(!current(token))return@later
            val after=read() ?: return@later finish("Screen changed · check the app")
            val moved=c.step.verb=="forward"
            val label=goal.labels.getOrNull(next+1)
            val newControls=if(!rejected && !c.direct && !moved && after.revision>before.revision &&
                after.time>before.time && (!after.findText(c.step.label) ||
                    c.step.label in DevicePublicNavigation.intermediate))revealed(before,after) else emptyList()
            val proof=!rejected && after.revision>before.revision && !after.loading && after.time>before.time && when {
                next==goal.resultIndex->detail(after,c.step.label)
                moved->P.verified(before,after,c.index,"forward","")
                c.direct && next in goal.tabs && !c.auto->{
                    val priorGroup=grouped(before,before.nodes[before.targets[c.index].index])
                    val selected=after.nodes.singleOrNull{it.selected && it.labels.singleOrNull()?.equals(wanted,true)==true}
                    priorGroup!=null && selected!=null && grouped(after,selected)==priorGroup && at(after,wanted)
                }
                c.direct->at(after,wanted) || label!=null && !before.findText(label) && after.findText(label)
                else->after.findText(wanted) || newControls.isNotEmpty() || goal.intent && after.targets.any{
                    "tap" in it.verbs && !before.findText(it.label) && P.permittedLabel(it.label)
                } || at(after,c.step.label) && !at(before,c.step.label) ||
                    after.targets.any{it.label in DevicePublicNavigation.intermediate && !before.findText(it.label)}
            }
            if(rejected && after.changeSince(before)!=P.Change.STABLE)
                return@later finish("Action unverified · screen changed")
            if(guide && after.changeSince(before)!=P.Change.STABLE){
                port.hideSpotlight()
                if(!after.loading && !proof && prior==null)return@later finish("Screen changed · ask for a new guide")
            }
            if(!guide && !proof && count==8 && !c.direct && !after.loading &&
                after.changeSince(before)==P.Change.STABLE && choices(after).isNotEmpty()){
                history.add("Unchanged screen after ${c.step.verb} · use a different route")
                return@later retry(after)
            }
            if(!proof || prior==null || after.time-prior.time<250 || after.changeSince(prior)!=P.Change.STABLE)
                return@later verify(before,c,token,after.takeIf{proof},count+1,rejected)
            if(guide)port.hideSpotlight()
            panel=if(newControls.isEmpty())null else after to newControls
            history.add(if(newControls.isNotEmpty())"New navigation controls appeared" else if(moved)"Scrolled down" else if(c.direct)"Requested step verified" else "Route changed")
            if(!c.direct && !moved && c.step.label in DevicePublicNavigation.intermediate && after.findText(wanted))
                learned=routeKey(before)?.let{it to c.step.label}
            failures=0
            if(c.direct)advance() else observe()
        }
    }
    private fun advance(){
        panel=null
        visualUsed=false
        if(++next==goal.labels.size){
            learned?.let{(key,label)->port.hints()?.save(key,label,port.now())}
            finish("Verified · "+(nominated ?: goal.labels.last()))
        } else observe()
    }
}
