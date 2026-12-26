package dev.arrow.apk

/** Foreground account skill selection. Each reviewed prompt is single-use and
 * never grants general conversation, navigation, image, or scene access. */
internal class SkillMatchGrant<T:Any> {
    data class Ticket<T:Any>(val id:String,val model:String,val account:T,val prompt:String,val at:Long,val stop:Long)
    private var pending:Ticket<T>?=null
    fun review(id:String,model:String,account:T,prompt:String,time:Long,stop:Long,allowed:Boolean):String?{
        pending=null
        if(!allowed||time<0||stop<0||!id.matches(Regex("skill:[a-z0-9-]{36}"))||model.isBlank()||
            prompt.length !in 1..1800||!prompt.startsWith("Choose a single Arrow first-party review tool")||
            prompt.any{it.isISOControl()&&it!='\n'})return null
        pending=Ticket(id,model,account,prompt,time,stop);return id
    }
    fun consume(id:String,account:T?,time:Long,stop:Long,allowed:Boolean):Ticket<T>?{
        val p=pending?:return null
        if(id!=p.id)return null // An old click cannot discard a replacement's review.
        pending=null
        return p.takeIf{allowed&&p.account===account&&time>=p.at&&time-p.at<30_000&&stop==p.stop}
    }
    fun revoke(id:String){if(pending?.id==id)pending=null}
    fun invalidate(){pending=null}
}
