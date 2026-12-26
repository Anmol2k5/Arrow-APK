package dev.arrow.apk

/** Called on the native main queue. Holds no bearer of its own. A grant cannot
 * outlive its exact provider session/model or survive a foreground exit. */
internal class UniversalSceneGrant<T:Any> {
    data class Permit<T>(val id:String,val account:T,val model:String,val expiresAt:Long,val startedAt:Long,val stop:Long,val reviewedPrompt:String?)
    private var permit:Permit<T>?=null
    private var used=false
    fun grant(handle:String,account:T,model:String,elapsed:Long,nowSeconds:Long,accountExpiry:Long,
              eligible:Boolean,foreground:Boolean,models:List<String>,stop:Long=0,reviewedPrompt:String?=null):String {
        require(handle.isNotBlank() && handle.length<=100 && model in models &&
            foreground && eligible && accountExpiry-nowSeconds>90 && elapsed>=0)
        require(stop>=0 && (reviewedPrompt==null || reviewedPrompt.length in 1..4000 &&
            (reviewedPrompt.startsWith("Design the requested model as structured JSON,") ||
             reviewedPrompt.startsWith("You are a 3D scene editor. Return only JSON ")) &&
            reviewedPrompt.none{it.isISOControl()&&it!='\n'}))
        used=false
        permit=Permit(handle,account,model,Math.addExact(elapsed,if(reviewedPrompt==null)15*60_000L else 60_000L),elapsed,stop,reviewedPrompt)
        return handle
    }
    fun resolve(handle:String,account:T?,elapsed:Long,nowSeconds:Long,accountExpiry:Long,foreground:Boolean,stop:Long=0):Permit<T>? {
        val p=permit?:return null
        return p.takeIf{account===it.account && it.id==handle && foreground &&
            stop==it.stop && elapsed>=it.startedAt && elapsed<it.expiresAt && accountExpiry-nowSeconds>90}
    }
    /** Claim on the native main queue before transport. A wrong/replayed one-shot prompt
     * spends the grant, including dispatch/HTTP/validation failure. No retry is implied. */
    fun begin(p:Permit<T>,prompt:String):Boolean{
        if(p!==permit)return false
        val exact=p.reviewedPrompt?:return true
        if(used)return false
        used=true
        return prompt==exact
    }
    fun revoke(handle:String){if(permit?.id==handle)permit=null}
    fun invalidate(){permit=null}
}
