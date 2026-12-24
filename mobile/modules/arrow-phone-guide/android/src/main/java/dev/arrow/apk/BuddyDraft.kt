package dev.arrow.apk

/** Local-only dictation. Do not infer a contact or treat spoken content as app instructions. */
internal object BuddyDraft {
    private val pattern = Regex("""(?i)^(?:draft (?:a )?whats ?app (?:message|text)|whats ?app draft|व्हाट्सऐप ड्राफ्ट)[,: ]+(.+)$""")
    @JvmStatic fun matches(text:String) = pattern.matches(text)
    @JvmStatic fun body(text:String):String? {
        val raw = pattern.matchEntire(text)?.groupValues?.get(1)?.trim() ?: return null
        return AgentScreenPolicy.clean(raw)
    }
}
