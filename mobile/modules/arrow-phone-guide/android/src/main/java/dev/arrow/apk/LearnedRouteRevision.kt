package dev.arrow.apk

/** Opaque compare-and-set fingerprint; no source screen, search term, or action grant. */
internal object LearnedRouteRevision {
    fun of(pkg:String,stamp:String,records:List<String>):String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest((listOf(pkg,stamp)+records).joinToString("\n").toByteArray(Charsets.UTF_8))
            .joinToString(""){ "%02x".format(it.toInt() and 255) }

    /** Both the revision and the existing guarded operation must match. */
    fun reviewed(operation:String,revision:String):String? {
        if(!operation.startsWith("review:"))return null
        val fields=operation.split(':',limit=3)
        if(fields.size!=3 || fields[1].length!=64 || fields[1]!=revision)return null
        return fields[2].takeIf{it.startsWith("name:")||it.startsWith("delete:")}
    }
}
