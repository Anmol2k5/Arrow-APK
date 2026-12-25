package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import java.lang.management.ManagementFactory
import java.util.Locale

/** Synthetic JVM microbenchmark. No accessibility lease, binder, pixels or real user content.
 * Compile with DeviceScreenProjection and its normal policy sources. Not a device latency SLA. */
fun main() {
    val frame=P.Box(0,0,720,1600)
    val ctx=P.WindowContext(false,null,0,720,1600)
    val data=buildList {
        add(P.Node("r","android.widget.LinearLayout","container",frame))
        add(P.Node("r/0","android.widget.EditText","search_box",P.Box(10,10,710,60),listOf("Search"),edit=true,value=""))
        add(P.Node("r/1","androidx.recyclerview.widget.RecyclerView","results",P.Box(10,64,710,1564),
            listOf("Results"),forward=true,collection=P.CollectionAxis.VERTICAL))
        repeat(48){i ->
            val path="r/1/$i";val y=64+30*i
            add(P.Node(path,"android.widget.LinearLayout","item",P.Box(10,y,710,y+30),tap=true,row=i,column=0))
            add(P.Node("$path/0","android.widget.ImageView","icon",P.Box(10,y,36,y+26)))
            add(P.Node("$path/1","android.widget.TextView","title",P.Box(40,y,600,y+26),listOf("Example row $i")))
        }
    }
    val bean=(ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean)
        ?.takeIf { it.isThreadAllocatedMemorySupported && it.isThreadAllocatedMemoryEnabled }
    fun run(i:Int){
        val p=P.Page("org.arrow.fixture",42,frame,data,100L+i,ctx)
        val result=checkNotNull(DeviceScreenProjection.snapshot(p,receipt="bench"))
        check(result.elements.size==147 && result.elements.count{it.editable}==1 && result.fingerprint.length==64)
    }
    repeat(60,::run)
    val times=LongArray(150);val allocations=LongArray(times.size)
    for(i in times.indices){
        val mem=bean?.getThreadAllocatedBytes(Thread.currentThread().id) ?: 0L
        val start=System.nanoTime();run(i);times[i]=System.nanoTime()-start
        allocations[i]=(bean?.getThreadAllocatedBytes(Thread.currentThread().id) ?: 0L)-mem
    }
    times.sort();allocations.sort()
    println(String.format(Locale.ROOT,"147-node page + native DTO projection; JVM only; trials=%d p50=%.3fms p95=%.3fms p50 allocated=%.1fKiB",
        times.size,times[75]/1e6,times[142]/1e6,allocations[75]/1024.0))
}
