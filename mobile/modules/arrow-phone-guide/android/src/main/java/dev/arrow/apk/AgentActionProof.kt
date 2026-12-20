package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as Policy

/**
 * Per-dispatch verification receipt. A UI match is evidence, never authority for the
 * next action. Stores only two ephemeral sanitized observations for at most four seconds.
 */
internal class AgentActionProof(
    private val before: Policy.Page,
    private val index: Int,
    private val step: AgentStep,
    private val started: Long,
    private val verifySearch: Boolean = false,
    private val goal: AgentStep? = null,
) {
    enum class Result { WAIT, VERIFIED, NAVIGATION_CHANGE, UNRESOLVED }
    private var previous: Policy.Page? = null
    private var last = started
    private var polls = 0
    private var finished = false

    private fun close(result: Result): Result {
        finished = true
        previous = null
        return result
    }

    fun sample(after: Policy.Page?, now: Long): Result {
        if (finished || ++polls > 8 || now < last || now - started !in 0L..4000L ||
            after == null || after.time <= last || after.time > now || after.pkg != before.pkg ||
            after.window != before.window || after.frame != before.frame ||
            !Policy.allowedPackage(after.pkg)) return close(Result.UNRESOLVED)
        last = after.time
        val supported = if (verifySearch) AgentPlanner.openedSearch(before, after, index, goal)
            else Policy.verified(before, after, index, step.verb, step.text)
        if (!supported) { previous = null; return Result.WAIT }
        val candidate = previous
        if (candidate == null || candidate.context != after.context || candidate.nodes != after.nodes) {
            previous = after
            return Result.WAIT
        }
        if (after.time - candidate.time < 250L) return Result.WAIT
        val isExact = step.verb != "tap" || verifySearch || exactStateChange(after)
        return close(if (isExact) Result.VERIFIED else Result.NAVIGATION_CHANGE)
    }

    private fun exactStateChange(after: Policy.Page): Boolean {
        val target = before.targets.getOrNull(index) ?: return false
        val original = before.nodes.getOrNull(target.index) ?: return false
        val fresh = after.nodes.singleOrNull { it.path == original.path && it.role == original.role &&
            it.id == original.id && it.box == original.box && it.labels == original.labels && !it.unsafe }
            ?: return false
        return fresh.selected != original.selected ||
            (fresh.checked != null && original.checked != null && fresh.checked != original.checked)
    }
}
