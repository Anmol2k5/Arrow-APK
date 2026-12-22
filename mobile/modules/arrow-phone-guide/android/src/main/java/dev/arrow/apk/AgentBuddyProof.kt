package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy

/** Only a visible matching search header plus a result row counts as success. */
internal object AgentBuddyProof {
    fun matches(page: Policy.Page, query: String): Boolean {
        if (page.pkg != "com.google.android.youtube" || page.context.multiWindow ||
            page.context.keyboardVisible || !Policy.permittedQuery(query)) return false
        val nodes = page.nodes.filter { it.enabled && !it.unsafe }
        val header = nodes.singleOrNull {
            it.id in setOf("search_box", "search_edit_text", "search_query", "search_text") &&
                (it.value ?: it.visibleText)?.equals(query, ignoreCase = true) == true
        } ?: return false
        if (nodes.any { it.kind == Policy.Role.DIALOG || it.id.contains("suggestion") }) return false
        return nodes.any { row ->
            row.box.top >= header.box.bottom && row.tap && !row.edit &&
                row.id in setOf("video_renderer", "video_item", "video_card", "video_title", "compact_video_renderer") &&
                row.labels.any { it.isNotBlank() && !it.equals(query, ignoreCase = true) }
        }
    }
}
