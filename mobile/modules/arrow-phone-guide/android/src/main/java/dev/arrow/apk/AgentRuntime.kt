package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import org.json.JSONArray
import org.json.JSONObject

internal class AgentRuntime(private val goal:Goal,private val port:Port,private val model:AgentBrain.AdaptiveModel?=null) {
    class Goal private constructor(val labels:List<String>,val ai:Boolean,val tabs:Set<Int>,val taps:Set<Int>,val search:VoiceAppSearch?=null) {
        val summary=labels.joinToString(" → ")+if(search==null)"" else " “${search.words}”"
        companion object {
            private val first=Regex("""(?iu)(?:please )?(?:navigate to|go to|take me to|switch to|select|tap(?: on)?|open(?: the)?(?= .+ (?:tab|button)$)) (.+)""")
            private val suffix=Regex("""(?iu)(.+?) (?:par tap karo|pe tap karo|tab kholo|पर टैप करो|टैब खोलो)""")
            private val split=Regex("""(?iu) *,? (?:and then|then|aur phir|phir|फिर) """)
            private val unsafe=Regex("""(?iu)(?:^| )(?:not|don't|instead|except|unless|if|or|and|aur|mat|nahi|नहीं|या|और|अगर|stop|cancel|type|search|launch|play|scroll|swipe)(?: |$)""")
            @JvmStatic fun editor(input:VoiceAppSearch)=Goal(listOf(if(input.draft)"Type in Search" else "Search"),false,emptySet(),emptySet(),input)
            @JvmStatic fun parse(raw:String):Goal? {
                if(raw.length !in 4..140 || !P.safeText(raw))return null
                val s=raw.trim().trimEnd('.','।')
                val ai=s.startsWith("use ai to ",true)
                val parts=(if(ai)s.drop(10) else s).split(split)
                if(parts.size !in 1..6)return null
                val input=VoiceAppSearch.parse(parts.last())?.takeIf{it.launch==null}
                if(input!=null){
                    if(ai)return null
                    if(parts.size==1)return editor(input)
                    val firstSteps=parse(parts.dropLast(1).joinToString(" then ")) ?: return null
                    if(firstSteps.ai || firstSteps.search!=null)return null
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
    interface Port {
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
    private val wanted get()=goal.labels[next]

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
        return p
    }
    private fun at(p:P.Page,label:String):Boolean {
        val node=p.nodes.singleOrNull{n->n.labels.any{it.equals(label,true)}} ?: return false
        if(next in goal.tabs && label.equals(wanted,true)){
            val local=LocalTabWords.reviewed(label,"local",p.pkg,p.window,0,0,p.time)
            val o=if(local==null)DeviceScreenProjection.snapshot(p)
                else DeviceScreenProjection.snapshotAuthoredTab(p,emptyMap(),false,"local",local)
            return o?.elements?.singleOrNull{it.label.equals(label,true) && it.publicTabMember}?.selected==true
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
        val auto=direct && structural(p,t)
        if(direct && next in goal.tabs && !auto)return null
        return Choice(index,AgentStep("tap",t.label,""),direct,auto)
    }
    private fun layout(p:P.Page)=p.targets.map{it.verbs.joinToString()+"/"+it.label.lowercase()}.sorted() +
        p.nodes.filter{it.selected || it.heading || it.row!=null || it.labels.isNotEmpty() && p.nodes.any{n->n.scrollable && it.path.startsWith(n.path+"/")}}
            .map{it.labels.joinToString()+"@"+it.box.top}
    private fun key(p:P.Page,c:Choice)=Attempt(next,c.step.verb,c.step.label,layout(p))
    private fun choices(p:P.Page):List<Choice> {
        val exact=p.targets.indices.filter{p.targets[it].label.equals(wanted,true) && "tap" in p.targets[it].verbs}
        if(exact.isNotEmpty() || p.findText(wanted))return listOfNotNull(exact.singleOrNull()?.let{control(p,it,true)})
        val list=p.nodes.singleOrNull{it.scrollable}
        val scroll=p.resolveLabel("forward","")?.takeIf { list!=null && p.readable(list) && list===p.nodes[p.targets[it].index] &&
            list.collection!=P.CollectionAxis.HORIZONTAL && list.kind==P.Role.LIST && !list.tap && !list.edit &&
            !list.clippedAtWindow && list.checked==null && p.nodes.any{n->n.path.startsWith(list.path+"/") && n.labels.isNotEmpty()} }
            ?.let{Choice(it,AgentStep("forward","",""),false,true)}
        val options=p.targets.indices.mapNotNull { i ->
            val t=p.targets[i]
            if(t.label in DevicePublicNavigation.intermediate || goal.ai && DeviceScreenProjection.isPublicCaption(t.label.lowercase()))
                control(p,i,false) else null
        }
        val routes=(listOfNotNull(scroll)+options).filter{key(p,it) !in attempts}
        if(routes.isNotEmpty() || !goal.ai || p.nodes.any{it.unsafe || it.edit})return routes
        val named=p.targets.indices.mapNotNull { i ->
            val t=p.targets[i]
            if(!LocalTabWords.eligibleLabel(t.label) || guideLabel(t.label)==null || "tap" !in t.verbs)null
            else control(p,i,false)
        }.filter{key(p,it) !in attempts}
        return named.takeIf{it.size<=5}.orEmpty()
    }
    fun start(){
        if(turns!=0 || closed)return
        if(goal.ai!=(model!=null))return finish("Planner unavailable")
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

    private fun observe(){
        val token=++generation
        if(!current(token))return
        if(!nextTurn())return finish("Navigation limit reached")
        if(goal.search!=null && next==goal.labels.lastIndex){
            val editor=port.editor(goal.search) ?: return finish("Search unavailable here")
            editing=editor
            return searchStep(editor,goal.search,token)
        }
        val page=read() ?: return finish("Screen unavailable or private")
        if(page.loading)return port.later(400){if(current(token))observe()}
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
        val options=choices(page)
        val screen=layout(page)
        val returned=cameBack(screen,screens)
        screens.add(screen)
        if(options.isEmpty()){
            if(!visualUsed && !page.findText(wanted) && AgentBuddyScreen.iconNodes(page).isNotEmpty()){
                visualUsed=true
                port.locate(page,wanted){found->
                    if(current(token)){
                        if(found)watchManual(++generation,0) else finish("No verified visual match")
                    }
                }
                return
            }
            return finish("No unique safe route to $wanted")
        }
        if(options.first().direct || model==null){
            val c=options.firstOrNull{it.auto} ?: options.singleOrNull() ?: return finish("Several routes · name the next control")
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
    private fun watchManual(token:Int,count:Int){
        if(count>=20)return finish("No verified selection")
        port.later(450){
            if(!current(token))return@later
            val p=read() ?: return@later finish("Visual guidance stopped")
            if(!p.loading && at(p,wanted)){
                port.later(300){
                    if(current(token)){
                        val fresh=read()
                        if(fresh!=null && fresh.changeSince(p)==P.Change.STABLE && at(fresh,wanted))advance()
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
            runCatching{AgentBrain.parse(checkNotNull(model).chooseStep(prompt,recovery),options.size) ?: 0}.getOrDefault(0)
        }){n->
            if(current(token)){
                val c=options.getOrNull(n-1)
                if(c==null)finish("No confident route") else offer(page,c,token)
            }
        }
    }
    private fun retry(){
        if(++failures>2)return finish("Screen kept changing · stopped")
        val token=++generation
        port.later(300){if(current(token))observe()}
    }
    private fun offer(page:P.Page,c:Choice,token:Int){
        val action=key(page,c)
        if(action in attempts)return finish("Repeated action stopped")
        fun dispatch(){
            if(!current(token))return
            val fresh=read() ?: return finish("Screen changed")
            if(fresh.changeSince(page)!=P.Change.STABLE || c !in choices(fresh) ||
                !P.authorized(page,fresh,c.index,c.step.verb,c.step.text))return retry()
            if(!current(token) || !attempts.add(action))return
            val lease=++generation
            inputs++
            if(!port.perform(fresh,c.index,c.step))return finish("Action unverified · check the app")
            verify(fresh,c,lease,null,0)
        }
        if(c.auto)dispatch() else port.review(c.step.label,::dispatch)
    }
    private fun verify(before:P.Page,c:Choice,token:Int,prior:P.Page?,count:Int){
        if(count>=9)return finish("Could not verify · check the app")
        port.later(320){
            if(!current(token))return@later
            val after=read() ?: return@later finish("Screen changed · check the app")
            val moved=c.step.verb=="forward"
            val label=goal.labels.getOrNull(next+1)
            val proof=after.revision>before.revision && !after.loading && after.time>before.time && when {
                moved->P.verified(before,after,c.index,"forward","")
                c.direct->at(after,wanted) || label!=null && !before.findText(label) && after.findText(label)
                else->after.findText(wanted) || at(after,c.step.label) && !at(before,c.step.label) ||
                    after.targets.any{it.label in DevicePublicNavigation.intermediate && !before.findText(it.label)}
            }
            if(!proof || prior==null || after.time-prior.time<250 || after.changeSince(prior)!=P.Change.STABLE)
                return@later verify(before,c,token,after.takeIf{proof},count+1)
            history.add(if(moved)"Scrolled down" else if(c.direct)"Requested step verified" else "Route changed")
            failures=0
            if(c.direct)advance() else observe()
        }
    }
    private fun advance(){
        if(++next==goal.labels.size)finish("Verified · "+goal.labels.last()) else observe()
    }
}
