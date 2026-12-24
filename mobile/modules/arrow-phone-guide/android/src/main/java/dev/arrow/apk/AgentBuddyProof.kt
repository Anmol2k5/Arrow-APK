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
