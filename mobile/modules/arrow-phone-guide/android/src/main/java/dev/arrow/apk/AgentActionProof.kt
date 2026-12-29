package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy

/**
 * Per-dispatch verification receipt. A UI match is evidence, never authority for the
 * next action. Stores only two ephemeral sanitized observations for at most four seconds.
 */
internal class AgentActionProof(
    private val before: Policy.Page,
    private val index: Int,
    private val step: AgentStep,
    private val started: Long,
    private val verifySearch: Boolean = false,
    private val goal: AgentStep? = null,
    // Optional, independently authored next step. Never take a second action
    // merely because a preceding tap made a button disappear.
    private val nextStep: AgentStep? = null,
) {
    enum class Result { WAIT, VERIFIED, NAVIGATION_CHANGE, UNRESOLVED }
    private var previous: Policy.Page? = null
    private var last = started
    private var polls = 0
    private var finished = false
    var exposedSearchEntry = false
        private set

    private fun close(result: Result): Result {
        finished = true
        previous = null
        return result
    }

    fun sample(after: Policy.Page?, now: Long): Result {
        if (finished || ++polls > 8 || now < last || now - started !in 0L..4000L ||
            after == null || after.time <= last || after.time > now || after.pkg != before.pkg ||
            after.window != before.window || after.frame != before.frame ||
            after.context.rotation!=before.context.rotation || after.context.screenWidth!=before.context.screenWidth ||
            after.context.screenHeight!=before.context.screenHeight ||
            !Policy.allowedPackage(after.pkg) || after.context.multiWindow ||
            after.nodes.any { it.kind == Policy.Role.DIALOG }) return close(Result.UNRESOLVED)
        last = after.time
        // Two identical frames of a spinner do not prove navigation. Keep the
        // same deadline and action budget; wait for the actual destination without
        // performing anything else. Never interpret a playback seek bar as loading.
        if(loading(after)){previous=null;return Result.WAIT}
        val named = !verifySearch && namedDestination(after)
        val changed = Policy.verified(before, after, index, step.verb, step.text)
        val supported = if (verifySearch) AgentPlanner.openedSearch(before, after, index, goal)
            else named || changed
        if (!supported) { previous = null; return Result.WAIT }
        val candidate = previous
        if (candidate == null || candidate.context != after.context || candidate.nodes != after.nodes) {
            previous = after
            return Result.WAIT
        }
        if (after.time - candidate.time < 250L) return Result.WAIT
        val isExact = step.verb != "tap" || verifySearch || named || exactStateChange(after)
        if (isExact) {
            exposedSearchEntry = verifySearch && goal!=null &&
                AgentPlanner.propose(goal,after,1,true)?.let{ AgentPlanner.opensSearchDirectly(after,it) }==true
            return close(Result.VERIFIED)
        }
        // Keep sampling through loading screens rather than interpreting any
        // stable but unrelated destination as progress toward the next action.
        if (nextStep != null && !nextControlAppeared(after, nextStep)) return Result.WAIT
        return close(Result.NAVIGATION_CHANGE)
    }

    private fun nextControlAppeared(after: Policy.Page, next: AgentStep): Boolean {
        if (before.resolveLabel(next.verb,next.label)!=null || after.context.keyboardVisible ||
            after.nodes.any { it.kind==Policy.Role.WEB_CONTENT }) return false
        val proposal=AgentPlanner.propose(next,after,3)?.takeIf{it.advances && it.step==next} ?: return false
        return Policy.authorized(after, after, proposal.index, next.verb, next.text)
    }

    /** Exact accessibility heading in a small public navigation vocabulary,
     * not arbitrary screen text, an ads tile or an accessibility label on a button. */
    private fun namedDestination(after: Policy.Page): Boolean {
        if(step.verb!="tap" || before.context.multiWindow || after.context.keyboardVisible ||
            before.nodes.any { it.kind==Policy.Role.DIALOG || it.kind==Policy.Role.WEB_CONTENT } ||
            after.nodes.any { it.kind==Policy.Role.WEB_CONTENT } ||
            !Policy.authorized(before,before,index,step.verb,step.text))return false
        val target=before.targets.getOrNull(index) ?: return false
        val requested=step.label.lowercase(java.util.Locale.ROOT)
        if(requested !in navigationTitles || !target.label.equals(step.label,true))return false
        fun headings(page:Policy.Page)=page.nodes.filter { n ->
            n.heading && !n.tap && !n.edit && n.enabled && page.readable(n) && n.box.overlaps(page.frame) &&
                page.context.keyboard?.overlaps(n.box)!=true &&
                n.labels.size==1 && n.labels.first().equals(step.label,true) &&
                n.box.right>n.box.left && n.box.bottom>n.box.top
        }
        return headings(before).isEmpty() && headings(after).size==1
    }

    companion object {
        private val loadNames=setOf("loading","loading results","loading search results","please wait",
            "लोड हो रहा है","लोड हो रहे हैं","खोज परिणाम लोड हो रहे हैं","कृपया प्रतीक्षा करें")
        fun loading(page:Policy.Page)=page.nodes.any { page.readable(it) && it.box.overlaps(page.frame) && explicitlyLoading(it) }
        private fun explicitlyLoading(n:Policy.Node):Boolean {
            if(n.role!="android.widget.ProgressBar" || n.unsafe || !n.enabled || n.edit || n.tap ||
                n.box.left>=n.box.right || n.box.top>=n.box.bottom)return false
            return n.announcesLoading || n.labels.any{it.trimEnd('.', '…','।').trim().lowercase(java.util.Locale.ROOT) in loadNames}
        }
        private val navigationTitles=setOf("library","explore","browse","results","videos","photos",
            "albums","playlists","categories","collections","recent","favorites","downloads",
            "लाइब्रेरी","फ़ोटो","वीडियो","खोज")
    }
    private fun exactStateChange(after: Policy.Page): Boolean {
        val target = before.targets.getOrNull(index) ?: return false
        val original = before.nodes.getOrNull(target.index) ?: return false
        val fresh = after.nodes.singleOrNull { it.path == original.path && it.role == original.role &&
            it.id == original.id && it.box == original.box && it.labels == original.labels && !it.unsafe }
            ?: return false
        return fresh.selected != original.selected ||
            (fresh.checked != null && original.checked != null && fresh.checked != original.checked)
    }
}

/** Read-only loading recovery. It cannot dispatch or authorize an action. Only
 * layout receipts, not node text, outlive a sample. A timeout never retries input. */
internal class AgentLoadingWait(source:Policy.Page,private val start:Long) {
    enum class Result { WAIT, CLEARED, STOP }
    private val pkg=source.pkg; private val window=source.window;private val bounds=source.frame
    private val display=source.context
    private var stopped=!AgentActionProof.loading(source) || display.multiWindow || window<0 ||
        !Policy.allowedPackage(pkg) || start-source.time !in 0L..2_000L
    private var last=source.time
    private var polls=0
    private var clearAt:Long?=null
    private var revision:Int?=null
    fun sample(page:Policy.Page?,now:Long):Result {
        if(stopped || ++polls>10 || now-start !in 0L until 5_000L || page==null || page.time<=last ||
            now-page.time !in 0L..500L || page.pkg!=pkg || page.window!=window || page.frame!=bounds ||
            page.context!=display || page.nodes.any{it.kind==Policy.Role.DIALOG}){
            stopped=true;return Result.STOP
        }
        last=page.time
        if(AgentActionProof.loading(page)){clearAt=null;revision=null;return Result.WAIT}
        if(revision!=page.layoutFingerprint){revision=page.layoutFingerprint;clearAt=page.time;return Result.WAIT}
        if(page.time-(clearAt?:return Result.WAIT)<250)return Result.WAIT
        stopped=true;return Result.CLEARED
    }
}

/** Closed, local-only stop reports. No exception string, provider output, or third-party screen
 * text can become Buddy status; no member implies an action was undone or a goal completed. */
internal enum class SearchExit(val message:String){
    FOCUS("Search stopped · app or permission changed"),
    TIME("Search stopped · no stable result before timeout"),
    EMPTY("The app shows no matching results"),
    REVIEW("Search changed · review it in the app"),
    PROOF("Search input unverified · check the app")
}
internal interface NativeSearchExit { fun failure():SearchExit? }

/** A settle decision does not issue inputs. The editor owns separate wall-clock, sample and
 * operation budgets; repeated loading/quiet transitions never reset those budgets. */
internal class SearchReadiness {
    private var settling=false
    private var quietSince=-1L
    private var last=-1L
    var clearSamples=0;private set
    fun reset(){settling=false;quietSince=-1L;last=-1L;clearSamples=0}
    fun ready(loading:Boolean,now:Long):Boolean {
        if(now<0L || now<=last)return false
        last=now
        if(loading){settling=true;quietSince=-1L;clearSamples=0;return false}
        if(settling){
            if(quietSince<0L){quietSince=now;return false}
            if(now-quietSince<250L)return false
            settling=false
        }
        clearSamples++
        return true
    }
}

/** Read-only observation fence. Android delivers editor/IME transitions that do not move the
 * original application window. An intervening foreign application window, even briefly, invalidates
 * the entire editing leg; observing the old window again does not resurrect an earlier receipt. */
internal class SearchWindowLease(val pkg:String,val window:Int,private val start:Long) {
    private var alive=window>=0 && start>=0L
    fun valid(now:Long):Boolean {
        if(now<start || now-start>=40_000L)alive=false
        return alive
    }
    fun event(now:Long,foreground:Int?,transition:Boolean,eventIsApplication:Boolean,eventWindow:Int,
        eventPackage:String?):Boolean{
        if(!valid(now))return false
        if(foreground!=window || (transition && eventIsApplication && (eventWindow!=window || eventPackage!=pkg)))alive=false
        return alive
    }
    fun revoke(){alive=false}
}

/** One separately requested local check, after the exact query has been verified. No
 * action, remote payload, result title or query is ever part of the receipt. Not a
 * claim of web origin, playback, ranking, or third-party app compatibility. */
internal class AgentSearchResultCheck(private val app:String,private val window:Int,private val frame:Policy.Box,
    private val query:String,private val start:Long){
    enum class Result{WAIT,MATCH,UNVERIFIED}
    // Ephemeral comparison only; do not retain a result title, raw query, view handle or tap authority.
    // Salt is regenerated for each process. The digest is not logged, serialized or exposed to a model.
    internal data class Witness(val field:String,val list:String,val row:String,val rowIndex:Int,
        val column:Int?,val geometry:Policy.Box,private val labelDigest:List<Byte>,val empty:Boolean=false){
        override fun toString()="Search result observation"
    }
    private var previous:Witness?=null
    private var since=0L
    private var last=start
    private var finished=false
    private var samples=0
    private fun stop(result:Result):Result { finished=true;previous=null;return result }
    fun sample(page:Policy.Page?,now:Long):Result {
        if(finished || ++samples>8 || now-start !in 1L..4_000L || page==null ||
            page.time !in (last+1)..now || page.pkg!=app || page.window!=window || page.frame!=frame ||
            app !in supported || !Policy.permittedQuery(query) || page.context.multiWindow ||
            page.nodes.any{it.kind in setOf(Policy.Role.DIALOG,Policy.Role.WEB_CONTENT)})return stop(Result.UNVERIFIED)
        last=page.time
        val current=evidence(page)
        if(current==null){previous=null;return Result.WAIT}
        if(previous!=current){previous=current;since=page.time;return Result.WAIT}
        return if(page.time-since>=250L)stop(Result.MATCH) else Result.WAIT
    }
    private fun evidence(page:Policy.Page):Witness? {
        if(page.context.keyboardVisible || page.context.multiWindow || page.loading || page.dialogVisible ||
            page.nodes.any{it.kind in setOf(Policy.Role.WEB_CONTENT,Policy.Role.OTHER_FIELD)} || page.nodes.any{n->
            n.id.contains("suggest",true) || n.id.contains("autocomplete",true) ||
                n.labels.any { it.equals("Suggestions",true) || it.equals("Recent searches",true) }
        })return null
        val field=page.nodes.filter{it.edit}.singleOrNull()?.takeIf {
            page.readable(it) && it.enabled && it.kind==Policy.Role.SEARCH_FIELD && it.value==query && it.box.overlaps(page.frame)
        } ?: return null
        fun header(label:String)=resultLabels.any{it.equals(label,true)}
        val lists=page.nodes.filter{n->n.enabled && page.readable(n) && !n.foreignResource &&
            !n.clippedAtWindow && n.box.overlaps(page.frame) && n.kind==Policy.Role.LIST &&
            n.collection in setOf(Policy.CollectionAxis.VERTICAL,Policy.CollectionAxis.GRID) && n.box.top>=field.box.bottom}
        val list=lists.singleOrNull{n->
            n.labels.any(::header) || (lists.size==1 && n.labels.isEmpty() && page.nodes.singleOrNull{h->
                val parent=n.path.substringBeforeLast('/',"")
                parent.isNotBlank() && h.path.substringBeforeLast('/',"")==parent && h.heading &&
                    h.path.substringAfterLast('/').toIntOrNull()?.let{it+1==n.path.substringAfterLast('/').toIntOrNull()}==true &&
                    h.enabled && !h.foreignResource && !h.clippedAtWindow && !h.tap && !h.edit && page.readable(h) &&
                    h.box.left<h.box.right && h.box.top<h.box.bottom && h.box.bottom<=n.box.top && h.box.top>=field.box.bottom &&
                    h.box.left<n.box.right && n.box.left<h.box.right && h.labels.any(::header)
            }!=null)
        } ?: return null
        val rows=page.nodes.filter{n->n.path.startsWith(list.path+"/") && n.row!=null &&
            n.enabled && page.readable(n) && !n.edit && n.box.overlaps(list.box) && n.box.overlaps(page.frame)}
        // A title must be inside a semantically indexed accessible result, not a
        // toolbar, suggestion, duplicated field, unrelated text or offscreen child.
        val tokens=Regex("""[\p{L}\p{M}\p{N}]+""")
        fun words(text:String)=tokens.findAll(text.lowercase(java.util.Locale.ROOT)).map{it.value}.toList()
        val wanted=words(query)
        if(wanted.isEmpty())return null
        for(r in rows.sortedBy{it.row}){
            if(rows.count{it.row==r.row && it.column==r.column}!=1)continue
            val title=page.nodes.firstNotNullOfOrNull{n->
                if(n.edit || !page.readable(n) || !n.enabled || n.foreignResource || !n.box.overlaps(r.box) ||
                    !n.box.overlaps(page.frame) || !(n.path==r.path || n.path.startsWith(r.path+"/")))null
                else n.visibleText?.takeIf{t->Policy.permittedLabel(t) && words(t).windowed(wanted.size).any{it==wanted}}
            } ?: continue
            val digest=java.security.MessageDigest.getInstance("SHA-256").run{update(salt);digest(title.toByteArray(Charsets.UTF_8))}
            return Witness(field.path,list.path,r.path,r.row!!,r.column,r.box,digest.toList())
        }
        return null
    }
    companion object {
        private val salt=ByteArray(32).also(java.security.SecureRandom()::nextBytes)
        fun witness(page:Policy.Page,query:String):Witness? =
            if(!Policy.allowedPackage(page.pkg) || !Policy.permittedQuery(query))null
            else AgentSearchResultCheck(page.pkg,page.window,page.frame,query,page.time).evidence(page)
        val supported=setOf("com.spotify.music","com.google.android.apps.maps")
        /** A single independent local result predicate after the exact native field
         * value was compared. The caller owns observation age and stable two-read proof. */
        fun matchingRow(page:Policy.Page,query:String):Policy.Box? =
            if(page.pkg !in supported || !Policy.permittedQuery(query))null
            else AgentSearchResultCheck(page.pkg,page.window,page.frame,query,page.time).evidence(page)?.geometry
        fun handoffRow(page:Policy.Page,query:String):Policy.Box? =
            if(!Policy.allowedPackage(page.pkg) || !Policy.permittedQuery(query))null
            else AgentSearchResultCheck(page.pkg,page.window,page.frame,query,page.time).evidence(page)?.geometry
        // Never a click target or success receipt. Report only what the inspected native app
        // visibly says, with exact verified editor contents and no competing result/list.
        fun emptyState(page:Policy.Page,query:String):Witness? {
            if(!Policy.allowedPackage(page.pkg) || !Policy.permittedQuery(query) || page.context.keyboardVisible ||
                page.context.multiWindow || page.dialogVisible || page.loading || page.nodes.any{
                    it.unsafe || it.kind in setOf(Policy.Role.OTHER_FIELD,Policy.Role.WEB_CONTENT) ||
                    it.collection!=Policy.CollectionAxis.NONE || it.row!=null || it.id.contains("suggest",true)
                })return null
            val field=page.nodes.filter{it.edit}.singleOrNull()?.takeIf{it.kind==Policy.Role.SEARCH_FIELD &&
                it.enabled && page.readable(it) && !it.clippedAtWindow && !it.foreignResource && it.value==query} ?: return null
            val label=page.nodes.singleOrNull{n-> n.heading && !n.edit && !n.tap && n.enabled && !n.foreignResource &&
                !n.clippedAtWindow && page.readable(n) && n.path.substringBeforeLast('/',"")==field.path.substringBeforeLast('/',"") &&
                n.box.top>=field.box.bottom && n.box.left<field.box.right && n.box.right>field.box.left &&
                n.box.left>=page.frame.left && n.box.right<=page.frame.right && n.box.bottom<=page.frame.bottom &&
                n.box.bottom>n.box.top && n.box.right>n.box.left && n.labels.size==1 && n.labels[0]==n.visibleText &&
                n.visibleText?.lowercase(java.util.Locale.ROOT) in emptyLabels
            } ?: return null
            return Witness(field.path,"",label.path,-1,null,label.box,emptyList(),true)
        }
        private val emptyLabels=setOf("no results","no results found","no matches","कोई परिणाम नहीं","कोई नतीजे नहीं")
        fun matchesOne(page:Policy.Page,query:String)=matchingRow(page,query)!=null
        private val resultLabels=setOf("Search results","Top results","Results","खोज परिणाम","खोज के नतीजे")
    }
}

/** One native, reviewed navigation step. Only exact, public query matches of the spoken
 * type can leave search. Never starts route guidance, calls, playback or a transaction. */
internal class PublicResultStep private constructor(
    val before: Policy.Page, val index:Int, val kind:Kind, val query:String
){
    enum class Kind(val pkg:String,val noun:String){
        ARTIST("com.spotify.music","artist"), ALBUM("com.spotify.music","album"),
        PLACE("com.google.android.apps.maps","place")
    }
    private var claimed=false
    private var sent=-1L
    private var proofConsumed=false
    private var first:Pair<String,Long>?=null
    fun claim(now:Long):Boolean {
        if(claimed)return false
        claimed=true
        if(now-before.time !in 650L..11_999L)return false
        sent=now;return true
    }
    // Two independent fresh snapshots of a typed detail screen. No dispatch receipt
    // or mere disappearance of the tapped button can complete the step.
    fun verified(p:Policy.Page,now:Long):Boolean {
        if(proofConsumed)return false
        val title=when {
            sent<0L || now-sent !in 1L..4000L || p.time<=sent || now-p.time !in 0L..450L ||
                p.pkg!=before.pkg || p.window!=before.window || p.context!=before.context || p.frame!=before.frame ||
                !eligible(p,kind) || p.nodes.any { it.edit || isResults(it) } -> null
            else -> p.nodes.singleOrNull { n -> n.id in details.getValue(kind) && p.readable(n) && n.enabled &&
                    !n.tap && !n.edit && n.visibleText?.equals(query,true)==true }?.takeIf { title ->
                // A result row rendered again as text is not a detail page.
                p.nodes.none { (title.path.startsWith(it.path+"/") || title.path==it.path) && (it.row!=null || it.collection!=Policy.CollectionAxis.NONE) } &&
                    p.nodes.any{n->p.readable(n) && n.enabled && n.id in detailEvidence.getValue(kind) &&
                        n.path!=title.path }
            }
        }
        if(title==null){first=null;return false}
        val last=first
        if(last==null || last.first!=title.path){first=title.path to p.time;return false}
        if(p.time-last.second !in 300L..3000L)return false
        proofConsumed=true;return true
    }
    companion object{
        private val kinds=mapOf(Kind.ARTIST to setOf("artist","कलाकार"),Kind.ALBUM to setOf("album","एल्बम"),
            Kind.PLACE to setOf("place","स्थान","जगह"))
        private val details=mapOf(Kind.ARTIST to setOf("artist_name","artist_title","artist_header_title"),
            Kind.ALBUM to setOf("album_name","album_title","album_header_title"),
            Kind.PLACE to setOf("place_name","place_title","placepage_title"))
        private val detailEvidence=mapOf(Kind.ARTIST to setOf("artist_header","artist_discography","artist_top_tracks"),
            Kind.ALBUM to setOf("album_header","album_tracks","track_list"),
            Kind.PLACE to setOf("place_sheet","placepage_sheet","place_actions","place_overview"))
        private val resultLists=setOf("search results","top results","results","खोज परिणाम","खोज के नतीजे")
        private fun isResults(n:Policy.Node)=n.collection!=Policy.CollectionAxis.NONE && n.labels.any{it.lowercase(java.util.Locale.ROOT) in resultLists}
        private fun eligible(p:Policy.Page,k:Kind)=p.pkg==k.pkg && p.window>=0 && !p.context.multiWindow &&
            !p.context.keyboardVisible && p.nodes.none{it.announcesLoading || it.kind in setOf(Policy.Role.WEB_CONTENT,Policy.Role.DIALOG,Policy.Role.DROPDOWN,Policy.Role.OTHER_FIELD) ||
                it.id.contains("suggest") || it.id.contains("autocomplete")}
        @JvmStatic fun requested(raw:String):Kind?=when(raw.trim().lowercase(java.util.Locale.ROOT).removePrefix("ab ").removePrefix("अब ")){
            "open the artist","open this artist","artist kholo","कलाकार खोलो"->Kind.ARTIST
            "open the album","open this album","album kholo","एल्बम खोलो"->Kind.ALBUM
            "open this place","open the place","place kholo","jagah kholo","जगह खोलो"->Kind.PLACE
            else->null
        }
        fun resolve(p:Policy.Page,kind:Kind,query:String):PublicResultStep?{
            if(!eligible(p,kind) || !Policy.permittedQuery(query) || !Policy.permittedLabel(query))return null
            val field=p.nodes.filter{it.edit}.singleOrNull()?.takeIf { n -> p.readable(n) && n.enabled &&
                n.kind==Policy.Role.SEARCH_FIELD && n.value==query } ?: return null
            fun inside(a:Policy.Box,b:Policy.Box)=b.left>=a.left&&b.top>=a.top&&b.right<=a.right&&b.bottom<=a.bottom&&b.left<b.right&&b.top<b.bottom
            val list=p.nodes.singleOrNull{isResults(it)}?.takeIf{p.readable(it)&&it.enabled&&inside(p.frame,it.box)&&it.box.top>=field.box.bottom} ?: return null
            val rows=p.nodes.filter{it.row!=null && it.path.startsWith(list.path+"/")}
            val matching=rows.mapNotNull{row->
                val members=p.nodes.filter{it.path==row.path || it.path.startsWith(row.path+"/")}
                val named=members.any{it.visibleText?.equals(query,true)==true}
                if(!named)return@mapNotNull null
                // Multiple rows matching even if another row is clipped, disabled or ad-marked
                // count as competing matches until the user resolves the ambiguity manually.
                row to members
            }.singleOrNull() ?: return null
            val (row,group)=matching
            if(rows.count{it.row==row.row && it.column==row.column}!=1 || !inside(list.box,row.box) ||
                group.any{!p.readable(it) || !it.enabled || it.edit || it.collection!=Policy.CollectionAxis.NONE ||
                    !inside(row.box,it.box) || it.id.startsWith("ad_") || it.id.startsWith("sponsor") || it.id.startsWith("promoted") ||
                    it.labels.any{s->s.lowercase(java.util.Locale.ROOT) in setOf("ad","sponsored","advertisement","promoted","प्रायोजित","विज्ञापन")}})return null
            // Distinguish artist vs album vs place by an explicit type inside that
            // very result. Unknown and contradictory categories are not inferred.
            val found=kinds.keys.filter{k -> row.id in setOf(k.noun+"_row",k.noun+"_item",k.noun+"_result") ||
                group.any{n->n.visibleText?.lowercase(java.util.Locale.ROOT) in kinds.getValue(k)} }
            if(found.singleOrNull()!=kind)return null
            val index=p.targets.indices.singleOrNull{i->val t=p.targets[i];val n=p.nodes[t.index]
                n in group && n.kind==Policy.Role.BUTTON && !n.selected && t.label.equals(query,true) &&
                    "tap" in t.verbs && p.resolveLabel("tap",t.label)==i && Policy.authorized(p,p,i,"tap","")
            } ?: return null
            return PublicResultStep(p,index,kind,query)
        }
    }
}


/** A typed public place/artist/album outcome. User words only, with scope to an
 * already supported explicit search action and one human-reviewed exact public row.
 * The search witness and detail verifier independently own the proof; this parent
 * neither reads a screen nor grants Android permission nor executes a tool. */
internal class PublicDetailGoal(
    private val ticket:Long, val intent:Intent,private val started:Long
){
    data class Intent(val kind:PublicResultStep.Kind,val query:String){
        val pkg get()=kind.pkg
    }
    enum class Stage { SEARCH_REVIEW, SEARCH_OBSERVATION, DETAIL_REVIEW, VERIFYING_DETAIL, COMPLETE, STOPPED }
    var stage=Stage.SEARCH_REVIEW;private set
    private val gate=NativeGoalGate(started,60_000,1)
    private var window=-1
    private var reread=false
    private fun live(owner:Long,now:Long)=owner==ticket && gate.live(now)
    fun beginSearch(owner:Long,pkg:String,query:String,now:Long):Boolean {
        if(!live(owner,now)||pkg!=intent.pkg||query!=intent.query||stage!=Stage.SEARCH_REVIEW)return false
        stage=Stage.SEARCH_OBSERVATION
        return true
    }
    fun awaitingResults(owner:Long,pkg:String,query:String,now:Long)=
        live(owner,now)&&stage==Stage.SEARCH_OBSERVATION&&pkg==intent.pkg&&query==intent.query
    fun results(owner:Long,pkg:String,query:String,frame:Int,now:Long):Boolean {
        if(!awaitingResults(owner,pkg,query,now)||frame<0)return false
        window=frame
        stage=Stage.DETAIL_REVIEW
        return true
    }
    fun inspecting(owner:Long,pkg:String,query:String,frame:Int,now:Long)=
        live(owner,now)&&stage==Stage.DETAIL_REVIEW&&pkg==intent.pkg&&query==intent.query&&frame==window&&gate.available(now)
    fun review(owner:Long,receipt:Any,pkg:String,query:String,frame:Int,now:Long)=
        inspecting(owner,pkg,query,frame,now)&&gate.reserve(receipt,now)
    fun permitRescan(owner:Long,pkg:String,query:String,frame:Int,now:Long):Boolean {
        if(reread||!inspecting(owner,pkg,query,frame,now))return false
        reread=true;return true
    }
    fun approve(owner:Long,receipt:Any,pkg:String,frame:Int,now:Long):Boolean {
        if(!live(owner,now)||stage!=Stage.DETAIL_REVIEW||pkg!=intent.pkg||frame!=window||!gate.confirm(receipt,now))return false
        stage=Stage.VERIFYING_DETAIL
        return true
    }
    fun awaitingDetail(owner:Long,receipt:Any,pkg:String,frame:Int,now:Long)=
        live(owner,now)&&stage==Stage.VERIFYING_DETAIL&&pkg==intent.pkg&&frame==window&&gate.awaits(receipt,now,true)
    fun detail(owner:Long,receipt:Any,pkg:String,frame:Int,now:Long):Boolean {
        if(!awaitingDetail(owner,receipt,pkg,frame,now)||!gate.settle(receipt,now,true))return false
        stage=Stage.COMPLETE;gate.close()
        return true
    }
    fun stop(){if(stage!=Stage.COMPLETE)stage=Stage.STOPPED;gate.close()}
    companion object {
        private const val NAME="""([\p{L}\p{M}\p{N}][\p{L}\p{M}\p{N} &'.-]{0,76}?)"""
        private const val KIND="""(artist|album|place|कलाकार|एल्बम|जगह|स्थान)"""
        private const val APP="""(spotify|स्पॉटिफाई|google maps|maps|गूगल मैप्स|मैप्स)"""
        private val nounRegex=listOf(
            Regex("""(?:find|look up|search for) (?:the )?$KIND $NAME (?:on|in) $APP(?:,? and(?: then)?|,? then|,) (?:open|show)(?: me)? (?:it|the details|the $KIND)""",RegexOption.IGNORE_CASE),
            Regex("""(?:find|look up|search for) $NAME (?:on|in) $APP(?:,? and(?: then)?|,? then|,) (?:open|show)(?: me)? (?:the|this) $KIND""",RegexOption.IGNORE_CASE),
            Regex("""$APP (?:par|pe|mein|पर|पे|में) $NAME (?:search karo|सर्च करो|खोजो)(?:,? (?:aur|phir|और|फिर)|,) $KIND (?:kholo|dikhao|खोलो|दिखाओ)""",RegexOption.IGNORE_CASE),
            Regex("""(?:open|show me) (?:the )?$KIND $NAME (?:on|in) $APP""",RegexOption.IGNORE_CASE),
            Regex("""$APP (?:par|pe|mein|पर|पे|में) $KIND $NAME (?:kholo|dikhao|खोलो|दिखाओ)""",RegexOption.IGNORE_CASE)
        )
        private fun clean(raw:String)=raw.takeIf{it.length in 6..160&&it.none{c->c.isISOControl()||c.category in setOf(
            CharCategory.FORMAT,CharCategory.LINE_SEPARATOR,CharCategory.PARAGRAPH_SEPARATOR)}}?.trim()?.trimEnd('.','?','!','।')?.trim()
        private fun kind(s:String)=when(s.lowercase(java.util.Locale.ROOT)){
            "artist","कलाकार"->PublicResultStep.Kind.ARTIST
            "album","एल्बम"->PublicResultStep.Kind.ALBUM
            "place","जगह","स्थान"->PublicResultStep.Kind.PLACE
            else->null
        }
        private fun app(s:String)=when(s.lowercase(java.util.Locale.ROOT)){
            "spotify","स्पॉटिफाई"->"com.spotify.music"
            "maps","google maps","मैप्स","गूगल मैप्स"->"com.google.android.apps.maps"
            else->null
        }
        private val ambiguous=Regex("""(?:^| )(?:and|or|then|not|never|cancel|stop|send|share|call|buy|pay|from here|near me|nearby|current location|my home|my office|my work|aur|ya|phir|nahi|mat|mera ghar|meri location|और|या|फिर|नहीं|मत|मेरा घर|मेरी लोकेशन)(?: |$)""",RegexOption.IGNORE_CASE)
        private fun query(s:String)=s.trim().takeIf{it==s&&it.length in 2..76&&Policy.permittedQuery(it)&&Policy.permittedLabel(it)&&
            !ambiguous.containsMatchIn(it)&&it.lowercase(java.util.Locale.ROOT) !in setOf("this","it","that","here","there","same","वही","यह","वहाँ")}
        @JvmStatic fun interpret(raw:String):Intent?{
            val text=clean(raw) ?: return null
            for((i,form) in nounRegex.withIndex()){
                val m=form.matchEntire(text) ?: continue
                // The grammar maps distinct semantic roles; never infer a result type from a generic noun.
                val (ki,qi,ai)=when(i){0,3->Triple(1,2,3);1->Triple(3,1,2);2->Triple(3,2,1);else->Triple(2,3,1)}
                val k=kind(m.groupValues[ki]) ?: return null
                val q=query(m.groupValues[qi]) ?: return null
                val a=app(m.groupValues[ai])
                if(k.pkg!=a)return null
                if(i==0 && m.groupValues[4].isNotEmpty()&&kind(m.groupValues[4])!=k)return null
                return Intent(k,q)
            }
            return null
        }
        // Own unsupported versions too, without launching anything or sending to a model.
        // A natural "find an artist then play a song" isn't a request to search for those words.
        @JvmStatic fun unresolved(raw:String):Boolean {
            val text=clean(raw) ?: return false
            // Unsupported or private direct detail requests cannot become a fuzzy installed-app
            // name or be passed to the public-tab provider nomination.
            if(Regex("""(?:open|show me) (?:the )?$KIND .+ (?:on|in) $APP""",RegexOption.IGNORE_CASE).matches(text) ||
                Regex("""$APP (?:par|pe|mein|पर|पे|में) $KIND .+ (?:kholo|dikhao|खोलो|दिखाओ)""",RegexOption.IGNORE_CASE).matches(text))return true
            return Regex("""(?:^| )$APP(?:[ ,]|$)""",RegexOption.IGNORE_CASE).containsMatchIn(text)&&
                Regex("""(?:^|[ ,])(?:and(?: then)?|then|aur|phir|और|फिर) +(?:(?:open|show|play|call|start|select|navigate|send)(?: +[\p{L}\p{M}]+){0,3} +(?:artists?|albums?|places?|songs?|tracks?|results?|details|directions|navigation|it|there|messages?)|(?:[\p{L}\p{M}]+ +){0,3}(?:artist|album|place|song|result|कलाकार|एल्बम|जगह|गाना|रिजल्ट) +(?:kholo|dikhao|chalao|खोलो|दिखाओ|चलाओ))(?:[ ,]|$)""",RegexOption.IGNORE_CASE).containsMatchIn(text)&&
                Regex("""(?:^|[ ,])(?:find|look up|search|खोजो|सर्च)(?:[ ,]|$)""",RegexOption.IGNORE_CASE).containsMatchIn(text)
        }
    }
}
