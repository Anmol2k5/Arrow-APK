package dev.arrow.apk

import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Exercise production worker/UI handoff without an Android looper, model or real inputs. */
fun main() {
    val ui = Thread.currentThread()
    val mailbox = LinkedBlockingQueue<Runnable>()
    val clock = AtomicLong(100)
    fun exchange() = NavigationExchange(clock::get,{ Thread.currentThread() === ui }, mailbox::offer)
    fun work(f: ()->String?): FutureTask<String?> = FutureTask(f).also { Thread(it).apply { isDaemon=true }.start() }
    fun dequeue() = checkNotNull(mailbox.poll(3,TimeUnit.SECONDS))
    fun result(task:FutureTask<String?>) = task.get(3,TimeUnit.SECONDS)
    var submissions = 0
    val gate = exchange()
    check(gate.await<String>(100,{ true }) { _,_-> error("UI must not wait") }==null)
    check(mailbox.isEmpty())

    val ok = work { gate.await(10_000,{ true }) { waiting,reply ->
        submissions++
        check(Thread.currentThread() === ui && waiting())
        reply("observed"); check(!waiting()); reply("duplicate")
    } }
    dequeue().run()
    check(result(ok)=="observed" && submissions==1)

    val current = AtomicBoolean(true)
    val revoked = work { gate.await(10_000,current::get) { _,_->error("revoked scope") } }
    val staged = dequeue()
    current.set(false); staged.run()
    check(result(revoked)==null)

    val expired = work { gate.await(10_000,{ true }) { _,_->error("expired handler ticket") } }
    val blockedUi = dequeue()
    clock.addAndGet(10_000); blockedUi.run()
    check(result(expired)==null)

    var waiting: (()->Boolean)? = null
    var reply: ((String?)->Unit)? = null
    val visible = work { gate.await(10_000,{ true }) { w,r -> waiting=w;reply=r } }
    dequeue().run();check(waiting!!())
    // A second turn cannot take this visible card or make a second dispatch.
    val duplicate=work { gate.await(10_000,{true}) { _,_->error("duplicate waiter") } }
    check(result(duplicate)==null && mailbox.isEmpty())
    clock.addAndGet(10_000)
    check(!waiting!!());reply!!("late");check(result(visible)==null)

    val replaced=AtomicBoolean(true)
    val oldGrant=work { gate.await(5_000,replaced::get){_,answer->reply=answer} }
    dequeue().run();replaced.set(false);reply!!("valid only for earlier grant")
    check(result(oldGrant)==null)
    val wrongThread=work { gate.await(5_000,{true}){_,answer->reply=answer} }
    dequeue().run()
    Thread{reply!!("wrong callback owner")}.apply { start();join() }
    check(result(wrongThread)==null)
    val removed = work { gate.await(20_000,{true}) { _,_->error("session ended") } }
    val stale = dequeue()
    gate.close(); check(result(removed)==null); stale.run()
    check(result(work { gate.await(20_000,{true}) { _,_->error("closed") } })==null && mailbox.isEmpty())

    val gate2=exchange()
    val pending = work { gate2.await(20_000,{true}) { w,r->waiting=w;reply=r } }
    dequeue().run();check(waiting!!());gate2.close()
    check(!waiting!!() && result(pending)==null);reply!!("late after stop")
    // Posting to a destroyed Handler can fail without running the block.
    val failedPost = NavigationExchange(clock::get,{false},{false})
    check(result(work { failedPost.await(20_000,{true}) { _,_->error("queue rejected work") } })==null)
    println("NavigationExchange: UI refusal, worker delivery, duplicate guards, revoked scope, late queue/card, Stop and rejected post passed")
}
