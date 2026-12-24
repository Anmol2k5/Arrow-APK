package dev.arrow.apk

/** Called on the native main queue. Holds no bearer of its own. A grant cannot
 * outlive its exact provider session/model or survive a foreground exit. */
internal class UniversalSceneGrant<T:Any> {
    data class Permit<T>(val id:String,val account:T,val model:String,val expiresAt:Long)
    private var permit:Permit<T>?=null
    fun grant(handle:String,account:T,model:String,elapsed:Long,nowSeconds:Long,accountExpiry:Long,
              eligible:Boolean,foreground:Boolean,models:List<String>):String {
        require(handle.isNotBlank() && handle.length<=100 && model in models &&
            foreground && eligible && accountExpiry-nowSeconds>90 && elapsed>=0)
        permit=Permit(handle,account,model,Math.addExact(elapsed,15*60_000L))
        return handle
    }
    fun resolve(handle:String,account:T?,elapsed:Long,nowSeconds:Long,accountExpiry:Long,foreground:Boolean):Permit<T>? {
        val p=permit?:return null
        return p.takeIf{account===it.account && it.id==handle && foreground &&
            elapsed>=it.expiresAt-15*60_000L && elapsed<it.expiresAt && accountExpiry-nowSeconds>90}
    }
    fun revoke(handle:String){if(permit?.id==handle)permit=null}
    fun invalidate(){permit=null}
}
