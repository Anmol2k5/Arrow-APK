package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy

/** One synchronous receipt. Retains only bounds and counters, never a result title or field value. */
internal object AgentBuddyProof {
    val packageName = "com.google.android.youtube"
    private val fields = setOf("search_box","search_edit_text","search_query","search_text")
    private val results = setOf("video_renderer","video_item","video_card","video_title","compact_video_renderer")
    fun header(id:String) = id in fields
    fun result(id:String) = id in results
    // Channel results are proof of a results page, never playable video targets.
    fun searchRow(id:String) = result(id) || id=="channel_renderer" || id=="channel_item"
    fun accepts(session:Boolean, signer:Boolean, pkg:String, window:Int, context:Policy.WindowContext, query:String) =
        session && signer && pkg==packageName && window>=0 && !context.multiWindow && !context.keyboardVisible &&
            Policy.permittedQuery(query)

    class Receipt {
        private var headerCount=0
        private var headerBottom:Int?=null
        private var resultTop:Int?=null
        fun header(bottom:Int,exact:Boolean) {
            headerCount++
            if(exact)headerBottom=bottom
        }
        fun row(top:Int) { resultTop=resultTop?.let { maxOf(it,top) } ?: top }
        fun complete() = headerCount==1 && headerBottom?.let { end->resultTop?.let { it>=end } }==true
    }
}

/** Explicit, one-shot local title inference. First validate the entire bounded
 * watch window using metadata alone; never read arbitrary descendants. Only a
 * closed lesson identifier can leave this reader. The caller pins signer,
 * consent, lease, window, deadline and requires agreement on a fresh scan. */
internal object AgentVideoTitleReader {
    data class Meta(val id:String,val klass:String,val owned:Boolean,val visible:Boolean,val forbidden:Boolean)
    interface Tree<N:Any> {
        fun meta(n:N):Meta
        fun childCount(n:N):Int
        fun child(n:N,i:Int):N?
        fun title(n:N):CharSequence?
    }
    // Android-owned content roots are common. Unknown foreign resource IDs or
    // framework dialogs may not masquerade as package-owned watch metadata.
    private val frameworkContainers=setOf("android:id/content","android:id/list","android:id/empty","android:id/progress")
    fun knownResourceOwner(raw:String,pkg:String)=raw.isEmpty() || raw in frameworkContainers ||
        (raw.length<=pkg.length+104 && raw.startsWith("$pkg:id/"))
    private val players=setOf("player_view","watch_player","player_container")
    private val titleIds=setOf("watch_title","player_title")
    private val forbiddenIds=Regex("dialog|bottom_sheet|alert_?title|parent_?panel|button_?panel|sign_in|purchase|payment|checkout|credit_card|password|consent",RegexOption.IGNORE_CASE)
    fun <N:Any> infer(root:N,tree:Tree<N>,live:()->Boolean,classify:(String)->String?):String? {
        val candidates=inspect(root,tree,live,false){_,_,_->true} ?:return null
        var first:String?=null
        for(n in candidates){
            if(!live())return null
            val text=tree.title(n) ?: return null
            if(text.length !in 1..180)return null
            val s=text.toString().trim()
            if(s.isEmpty() || !Policy.safeText(s) || (first!=null && first!=s))return null
            first=s
        }
        if(!live())return null
        return first?.let(classify)
    }
    class MatchGate(private val started:Long){
        private var closed=false;private var state=0;private var at=-1L
        fun sample(now:Long,authorized:Boolean,read:()->Int):Int{
            if(closed)return -1
            if(!authorized||started<0||now<started||now<at||now-started>3500L){closed=true;return -1}
            val current=runCatching(read).getOrDefault(-1)
            val result=when{
                current !in 1..2 || state!=0&&state!=current -> -1
                state==0 -> {state=current;at=now;0}
                now-at<300L->0
                else->current
            }
            if(result!=0)closed=true
            return result
        }
    }
    /** Return only a playback enum for a title the owner ALREADY supplied. No screen
     * text leaves this reader. This is not evidence of publication or of audio output. */
    fun <N:Any> matchedPlayer(root:N,tree:Tree<N>,live:()->Boolean,wanted:String,
                control:(N)->CharSequence?):Int{
        if(wanted.length !in 2..64 || !Policy.permittedLabel(wanted)||!Policy.permittedQuery(wanted))return 0
        var playerCount=0;var button:N?=null;var buttonId=""
        val titles=inspect(root,tree,live,true){n,m,inPlayer->
            val id=m.id.lowercase(java.util.Locale.ROOT)
            if(id in players)playerCount++
            if(id in setOf("play_button","pause_button","play_pause_button")){
                if(!inPlayer||button!=null||!m.klass.endsWith("Button"))return@inspect false
                button=n;buttonId=id
            }
            !id.startsWith("ad_") && !listOf("sponsored","promoted","playlist_","shorts_","comment","private_","unlisted","account_","bottomsheet","popup","dialog","sheet_").any(id::contains)
        } ?:return 0
        val target=titles.singleOrNull() ?:return 0
        val b=button ?:return 0;if(playerCount!=1||!live())return 0
        val state=control(b)?.takeIf{it.length in 2..18}?.toString()?.lowercase(java.util.Locale.ROOT) ?:return 0
        val result=when {
            state in setOf("pause","pause video","रोकें")&&buttonId!="play_button"->1
            state in setOf("play","play video","चलाएँ","चलाएं")&&buttonId!="pause_button"->2
            else->0
        }
        if(result==0||!live())return 0
        val t=tree.title(target) ?:return 0
        return if(t.length==wanted.length && t.contentEquals(wanted,ignoreCase=true) && live())result else 0
    }
    private fun <N:Any> inspect(root:N,tree:Tree<N>,live:()->Boolean,matched:Boolean,check:(N,Meta,Boolean)->Boolean):List<N>?{
        val seen=HashSet<N>(); val candidates=ArrayList<N>(4)
        var hasPlayer=false
        fun visit(n:N,depth:Int,inMetadata:Boolean,inPlayer:Boolean):Boolean{
            if(!live() || depth>22 || seen.size>=220 || !seen.add(n))return false
            val m=tree.meta(n)
            if(!m.owned)return false
            if(!m.visible)return true
            if(m.forbidden || m.id.length>100 || m.klass.length>120 || forbiddenIds.containsMatchIn(m.id) ||
                Policy.isDialogClass(m.klass) || isGuideField(m.klass,m.id,0) || Policy.sensitive(m.id))return false
            if(!check(n,m,inPlayer))return false
            if(m.id in players)hasPlayer=true
            val titleSlot=m.id in titleIds || (matched&&m.id=="player_video_title") || (inMetadata && (m.id=="video_title" || m.id=="title"))
            if(titleSlot){
                if(matched&&!inPlayer&&!inMetadata)return false // reject an ambiguous standalone feed title
                if(candidates.size>=4)return false
                candidates+=n
            }
            val count=tree.childCount(n)
            if(count !in 0..80 || count+seen.size>220)return false
            for(i in 0 until count)if(!visit(tree.child(n,i) ?: return false,depth+1,inMetadata || m.id=="watch_metadata",inPlayer||m.id in players))return false
            return true
        }
        return candidates.takeIf{visit(root,0,false,false) && hasPlayer && it.isNotEmpty() && live()}
    }
}
