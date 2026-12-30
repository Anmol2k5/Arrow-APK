package dev.arrow.apk

/** Opaque compare-and-set fingerprint; no source screen, search term, or action grant. */
internal object LearnedRouteRevision {
    fun of(pkg:String,stamp:String,records:List<String>):String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest((listOf(pkg,stamp)+records).joinToString("\n").toByteArray(Charsets.UTF_8))
            .joinToString(""){ "%02x".format(it.toInt() and 255) }

    /**
     * A verified run may update or invalidate the learned shape only if the reviewed
     * enrollment AND its route set still match. Never retain the plan as a strong key;
     * identity comes from the production AgentPlan instance, not a remote string.
     * Writes retire all earlier bindings in that app, even same-millisecond re-saves.
     * This capability changes inert local learning data only; it cannot dispatch input.
     * Calls are serialized by the native owner on the Android main looper.
     */
    class Pending<T:Any> {
        private data class Bound(val pkg:String,val revision:String)
        private val values=java.util.WeakHashMap<T,Bound>()
        fun bind(owner:T,pkg:String,revision:String){values[owner]=Bound(pkg,revision)}
        fun has(owner:T)=values.containsKey(owner)
        fun retire(pkg:String){values.entries.removeAll{it.value.pkg==pkg}}
        fun discard(owner:T){values.remove(owner)}
        fun claim(owner:T,pkg:String,revision:String)=values.remove(owner)==Bound(pkg,revision)
        /** A released run must never even open the store following a late receipt.
         * Read, compare, claim and persist run on the native owner queue. */
        fun <S:Any> recordIfCurrent(owner:T,pkg:String,read:()->S?,revision:(S)->String,
                recordVerified:(S)->Boolean):Boolean {
            if(!has(owner))return false
            val state=runCatching(read).getOrNull()
            if(state==null){discard(owner);return false}
            if(!claim(owner,pkg,revision(state)))return false
            return runCatching{recordVerified(state)}.getOrDefault(false)
        }
    }
    /** Both the revision and the existing guarded operation must match. */
    fun reviewed(operation:String,revision:String):String? {
        if(!operation.startsWith("review:"))return null
        val fields=operation.split(':',limit=3)
        if(fields.size!=3 || fields[1].length!=64 || fields[1]!=revision)return null
        return fields[2].takeIf{it.startsWith("name:")||it.startsWith("delete:")}
    }
}
