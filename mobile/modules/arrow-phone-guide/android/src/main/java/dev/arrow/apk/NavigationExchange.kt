package dev.arrow.apk

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Worker-to-UI rendezvous for a single locally consented navigation goal.
 * Does not accept or dispatch device actions. Closing a goal releases a blocked worker even
 * if Android removes its queued Handler messages on detach. Every outstanding callback gets
 * a deadline check independent of Handler scheduling.
 */
internal class NavigationExchange(
    private val now: () -> Long,
    private val onUi: () -> Boolean,
    private val post: (Runnable) -> Boolean
) {
    @Volatile private var closed = false
    @Volatile private var pending: CompletableFuture<*>? = null

    fun close() {
        val waiter = synchronized(this) {
            closed = true
            pending.also { pending = null }
        }
        waiter?.complete(null)
    }

    /** Only the planner worker may wait; submit, stillCurrent and native callbacks run on UI. */
    fun <T : Any> await(timeoutMs: Long, stillCurrent: () -> Boolean,
                        submit: (waiting: () -> Boolean, answer: (T?) -> Unit) -> Unit): T? {
        if (onUi() || timeoutMs !in 1L..30_000L) return null
        val start = now()
        val reply = CompletableFuture<T?>()
        synchronized(this) {
            if (closed || pending != null) return null
            pending = reply
        }
        fun waiting() = !closed && pending === reply && !reply.isDone && now()-start in 0L until timeoutMs
        try {
            if (!post(Runnable {
                try {
                    if (!onUi() || !waiting() || !stillCurrent()) reply.complete(null)
                    else submit(::waiting) { value -> reply.complete(if (waiting()) value else null) }
                } catch (_: Exception) {
                    reply.complete(null)
                }
            })) return null
            val remaining = timeoutMs-(now()-start)
            if (remaining !in 1L..timeoutMs) return null
            return reply.get(remaining, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            return null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } finally {
            synchronized(this) { if (pending === reply) pending = null }
            reply.complete(null)
        }
    }
}
