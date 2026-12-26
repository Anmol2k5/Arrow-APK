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
                    else submit(::waiting) { value ->
                        // The native UI can remain alive after this single grant or session
                        // changes. Do not return its delayed result merely because the waiter
                        // still exists. Never evaluate an Android UI scope on a worker.
                        val valid=onUi() && waiting() && runCatching(stillCurrent).getOrDefault(false)
                        synchronized(this){reply.complete(if(valid && waiting()) value else null)}
                    }
                } catch (_: Exception) {
                    reply.complete(null)
                }
            })) return null
            val remaining = timeoutMs-(now()-start)
            if (remaining !in 1L..timeoutMs) return null
            val value=reply.get(remaining, TimeUnit.MILLISECONDS)
            // A value delivered just before timeout or Stop may sit in the queue while this
            // worker is suspended. Check both the tombstone and monotonic elapsed time again.
            return synchronized(this){
                value.takeIf { !closed && pending===reply && now()-start in 0L until timeoutMs }
            }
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
