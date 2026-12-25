package dev.arrow.apk

/** Local application selection is not launch authorization. Keep one bounded owner
 * from chooser presentation through the window-focus return, consuming the exact
 * row at most once. Results contain only the user's explicitly selected value. */
internal class NativePickerReturn<T:Any>(private val opened:Long,private val stopEpoch:Long) {
    sealed interface Poll<out T> {
        data object Waiting:Poll<Nothing>
        data class Done<T>(val value:T?):Poll<T>
    }
    enum class Focus { WAIT, READY, CANCEL }
    companion object {
        /** Shared with the private Android contact-picker focus return; an elapsed
         * deadline cannot be renewed by delayed main-thread focus delivery. */
        fun focusReturn(start:Long,now:Long,limit:Long,eligible:Boolean,focused:Boolean):Focus =
            if(!eligible||start<0||now<start||limit !in 1L..2_000L||now-start>=limit)Focus.CANCEL
            else if(focused)Focus.READY else Focus.WAIT
    }
    private enum class Phase { VISIBLE, RETURNING, CLOSED }
    private var phase=Phase.VISIBLE
    private var picked:T?=null
    private var dismissedAt=-1L
    private fun visible(now:Long,epoch:Long)=phase==Phase.VISIBLE&&opened>=0&&now>=opened&&
        now-opened<30_000L&&epoch==stopEpoch
    fun select(value:T,now:Long,epoch:Long):Boolean {
        if(!visible(now,epoch)||picked!=null)return false
        picked=value
        return true
    }
    fun dismiss(now:Long,epoch:Long):Boolean {
        if(!visible(now,epoch)||picked==null){cancel();return false}
        phase=Phase.RETURNING
        dismissedAt=now
        return true
    }
    fun poll(now:Long,epoch:Long,sameOwner:Boolean,focused:Boolean):Poll<T> {
        return when(focusReturn(dismissedAt,now,1_000L,phase==Phase.RETURNING&&sameOwner&&epoch==stopEpoch,focused)){
            Focus.CANCEL->{cancel();Poll.Done(null)}
            Focus.WAIT->Poll.Waiting
            Focus.READY->{val selected=picked;cancel();Poll.Done(selected)}
        }
    }
    fun cancel(){phase=Phase.CLOSED;picked=null}
}
