package dev.arrow.apk

/** Recognize the intent separately so incomplete or rejected drafts never become navigation prompts. */
internal object BuddyDraft {
    private val prefix = Regex(
        """(?i)^(?:(?:hey +arrow|हे +एरो|हे +ऐरो)[,: ]+)?(?:please[,: ]+)?(?:draft +(?:a +)?whats *app +(?:message|text)|whats *app +draft|व्हाट्सऐप +ड्राफ्ट)(?=$|[,: .!?।])"""
    )
    @JvmStatic fun matches(text:String) = prefix.containsMatchIn(text)
    @JvmStatic fun body(text:String):String? {
        val intent = prefix.find(text) ?: return null
        val rest = text.substring(intent.range.last + 1)
        if (rest.firstOrNull() !in listOf(' ', ',', ':')) return null
        val body = rest.trimStart(' ', ',', ':').trimEnd()
        if (body.none { it.isLetterOrDigit() }) return null
        return AgentScreenPolicy.clean(body)
    }
}
