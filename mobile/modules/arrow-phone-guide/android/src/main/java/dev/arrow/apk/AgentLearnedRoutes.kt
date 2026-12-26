package dev.arrow.apk

import android.content.Context
import android.util.AtomicFile
import java.io.File

/**
 * Local opt-in only. Stores a package enrollment, version stamp, timestamps
 * and a maximum of four scoped sequences (Q/F/B by default; eight separately enabled public tab tokens and optional chosen nickname) under Android's private no-backup
 * directory. No screenshot, text, element ID or provider credentials.
 * All bridge and service calls run on the main queue.
 */
internal object LearnedRoutes {
    val apps=setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.spotify.music",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "com.soundcloud.android",
        "tv.twitch.android.app",
        "com.jio.media.jiobeats",
        "com.bandcamp.android",
        "com.shazam.android",
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.brave.browser",
        "com.microsoft.emmx",
        "org.wikipedia",
        "com.google.android.apps.maps",
        "com.waze",
        "com.airbnb.android",
        "com.booking",
        "com.tripadvisor.tripadvisor",
        "com.google.android.apps.photos",
        "com.google.android.gm",
        "com.google.android.calendar",
        "com.google.android.keep",
        "com.google.android.apps.docs",
        "com.microsoft.office.outlook",
        "com.dropbox.android",
        "com.microsoft.skydrive",
        "com.todoist",
        "notion.id",
        "com.whatsapp",
        "org.telegram.messenger",
        "com.instagram.android",
        "com.linkedin.android",
        "com.facebook.katana",
        "com.facebook.orca",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.pinterest",
        "com.discord",
        "com.slack",
        "com.zhiliaoapp.musically",
        "com.amazon.mShop.android.shopping",
        "in.amazon.mShop.android.shopping",
        "com.flipkart.android",
        "com.ebay.mobile",
        "com.alibaba.aliexpresshd",
        "com.etsy.android",
        "in.swiggy.android",
        "com.application.zomato",
        "com.ubercab.eats",
        "com.dd.doordash",
    )

    private data class Enrollment(val stamp:String,val routes:List<VerifiedRoute.Entry>) {
        val publicTabs get()=stamp.endsWith(":tabs")
    }
    private val bindings=LearnedRouteRevision.Pending<AgentPlan>()

    private fun store(c:Context,pkg:String):AtomicFile {
        require(pkg in apps && AgentScreenPolicy.allowedPackage(pkg))
        return AtomicFile(File(c.noBackupFilesDir,"routes-v1-$pkg"))
    }

    private fun version(c:Context,pkg:String):String {
        val info=c.packageManager.getPackageInfo(pkg,0)
        return "${info.longVersionCode}:${info.firstInstallTime}:${info.lastUpdateTime}:"
    }

    private fun read(c:Context,pkg:String):Enrollment? {
        val file=store(c,pkg)
        if(!file.baseFile.exists())return null
        // Do not allocate an unbounded buffer on a damaged private file.
        val bytes=file.openRead().use { input ->
            val out=java.io.ByteArrayOutputStream();val chunk=ByteArray(128)
            while(true){val n=input.read(chunk);if(n<0)break;require(n>0&&out.size()+n<=512);out.write(chunk,0,n)}
            out.toByteArray()
        }
        require(bytes.size in 1..512)
        val rows=bytes.decodeToString().lines()
        val prefix=version(c,pkg)
        val stamp=rows.first()
        if(!stamp.startsWith(prefix) || stamp.removePrefix(prefix).removeSuffix(":tabs").toLongOrNull()==null){
            file.delete()
            return null
        }
        return Enrollment(stamp,VerifiedRoute.read(rows.drop(1),System.currentTimeMillis(),stamp.endsWith(":tabs")))
    }

    private fun write(c:Context,pkg:String,state:Enrollment){
        val data=(listOf(state.stamp)+state.routes.map{it.record()}).joinToString("\n")
        val file=store(c,pkg)
        val stream=file.startWrite()
        try{
            stream.write(data.toByteArray())
            file.finishWrite(stream)
            bindings.retire(pkg)
        }catch(e:Exception){
            file.failWrite(stream)
            throw e
        }
    }

    private fun revision(pkg:String,state:Enrollment?) =
        LearnedRouteRevision.of(pkg,state?.stamp.orEmpty(),state?.routes.orEmpty().map{it.record()})

    fun settings(c:Context,pkg:String):Map<String,Any> {
        val state=read(c,pkg)
        return mapOf("revision" to revision(pkg,state),"enabled" to (state!=null),"publicTabs" to (state?.publicTabs ?: false),"routes" to (state?.routes?.map{it.shape} ?: emptyList<String>()),
            "names" to state?.routes.orEmpty().mapNotNull { route->route.name?.let { route.shape to it } }.toMap())
    }

    /** A second, previously verified demonstration can repair a nickname after a layout
     * change. Private, one-use, main queue only. This operation never runs the workflow. */
    private data class Repair(val owner:android.app.Activity,val pkg:String,val review:VerifiedRoute.RepairReview,
        val token:String,val clear:()->Unit)
    private var repair:Repair?=null
    fun cancelRepair(){
        val r=repair;repair=null;r?.clear?.invoke()
    }
    fun dismissRepair(token:String){if(repair?.token==token)cancelRepair()}
    fun prepareRepair(owner:android.app.Activity,pkg:String,from:String,to:String):String? {
        cancelRepair()
        if(!owner.hasWindowFocus()||owner.isDestroyed||owner.isFinishing||WakeService.locked(owner))return null
        val s=read(owner,pkg)?.takeIf{it.publicTabs} ?:return null
        val review=VerifiedRoute.RepairReview.prepare(s.stamp,s.routes,from,to,ArrowIslandSessions.stopEpoch(),android.os.SystemClock.elapsedRealtime()) ?:return null
        val token=java.util.UUID.randomUUID().toString()
        val tree=owner.window.decorView.viewTreeObserver
        if(!tree.isAlive)return null
        val lost=android.view.ViewTreeObserver.OnWindowFocusChangeListener { focus->if(!focus&&repair?.token==token)cancelRepair() }
        val handler=android.os.Handler(android.os.Looper.getMainLooper())
        val expiry=Runnable{if(repair?.token==token)cancelRepair()}
        tree.addOnWindowFocusChangeListener(lost)
        repair=Repair(owner,pkg,review,token){
            handler.removeCallbacks(expiry);if(tree.isAlive)tree.removeOnWindowFocusChangeListener(lost)
        }
        handler.postDelayed(expiry,30_000)
        return token
    }
    fun confirmRepair(owner:android.app.Activity,pkg:String,token:String):Boolean {
        val r=repair?.takeIf{it.token==token} ?:return false
        cancelRepair()
        if(r.owner!==owner || r.pkg!=pkg || !owner.hasWindowFocus() || owner.isDestroyed || owner.isFinishing ||
            WakeService.locked(owner))return false
        val s=read(owner,pkg)?.takeIf{it.publicTabs} ?:return false
        val updated=r.review.consume(s.stamp,s.routes,ArrowIslandSessions.stopEpoch(),android.os.SystemClock.elapsedRealtime()) ?:return false
        val changed=Enrollment(version(owner,pkg)+System.nanoTime()+":tabs",updated)
        write(owner,pkg,changed)
        return read(owner,pkg)==changed
    }

    fun change(c:Context,pkg:String,operation:String):Boolean {
        cancelRepair()
        val file=store(c,pkg)
        when(operation){
            "enable" -> if(read(c,pkg)==null){
                write(c,pkg,Enrollment(version(c,pkg)+System.nanoTime(),emptyList()))
            }
            "enableTabs","forgetTabs" -> {
                val current=read(c,pkg) ?: return false
                val enable=operation=="enableTabs"
                if(current.publicTabs!=enable){
                    val fresh=version(c,pkg)+System.nanoTime()+(if(enable)":tabs" else "")
                    // Rotate the enrollment identity: a demonstration started under old consent
                    // cannot be recorded even if the user disables then re-enables the feature.
                    write(c,pkg,Enrollment(fresh,current.routes.filter{VerifiedRoute.valid(it.shape,enable)}))
                }
            }
            "disable" -> {
                file.delete();bindings.retire(pkg)
                return !file.baseFile.exists()
            }
            "clearAll" -> {
                for(app in apps){store(c,app).delete();bindings.retire(app)}
                return apps.none{store(c,it).baseFile.exists()}
            }
            else -> {
                val state=read(c,pkg) ?: return false
                val mutation=LearnedRouteRevision.reviewed(operation,revision(pkg,state)) ?:return false
                if(mutation.startsWith("name:")){
                    val fields=mutation.split(':')
                    if(fields.size!=3 || !VerifiedRoute.valid(fields[1],state.publicTabs))return false
                    val renamed=VerifiedRoute.rename(state.routes,fields[1],fields[2].takeUnless(String::isEmpty)) ?: return false
                    // Rename → delete → recreate must not revive a previously shown review.
                    if(renamed!=state.routes)write(c,pkg,Enrollment(version(c,pkg)+System.nanoTime()+(if(state.publicTabs)":tabs" else ""),renamed))
                    return true
                }
                val shape=mutation.removePrefix("delete:")
                if(mutation==shape || !VerifiedRoute.valid(shape,state.publicTabs))return false
                val kept=state.routes.filterNot{it.shape==shape}
                if(kept!=state.routes)write(c,pkg,Enrollment(version(c,pkg)+System.nanoTime()+(if(state.publicTabs)":tabs" else ""),kept))
            }
        }
        return true
    }

    /** Bound to the existing explicit per-app opt-in for these eight tab names.
     * Neither the permit nor recorded geometry leaves native code. */
    fun tabPermit(c:Context,pkg:String):String? = if(pkg !in apps)null else
        runCatching { read(c,pkg)?.takeIf { it.publicTabs }?.stamp }.getOrNull()

    fun namedTabs(c:Context,pkg:String,name:String):NavigationJourney.Source? {
        if(pkg !in apps || !VerifiedRoute.validName(name))return null
        return runCatching {
            val state=read(c,pkg)?.takeIf { it.publicTabs } ?: return null
            val key=VerifiedRoute.nameKey(name) ?: return null
            val entry=state.routes.singleOrNull { VerifiedRoute.nameKey(it.name)==key } ?: return null
            val order=VerifiedRoute.tabOrder(entry.shape) ?: return null
            if(!NavigationJourney.permitted(order))return null
            NavigationJourney.Source(entry.name ?:return null,entry.shape,state.stamp)
        }.getOrNull()
    }

    fun saveDemonstration(c:Context,pkg:String,demo:TabDemonstration,owner:String,epoch:Long,now:Long):Boolean =
        runCatching {
            val state=read(c,pkg) ?: return false
            val shape=demo.consume(owner,state.stamp.takeIf {state.publicTabs},epoch,now) ?: return false
            // Explicit Save must never silently evict a different existing shortcut.
            if(state.routes.size>=4 && state.routes.none { it.shape==shape })return false
            write(c,pkg,state.copy(routes=VerifiedRoute.remember(state.routes,shape,System.currentTimeMillis(),true)))
            read(c,pkg)?.let { it.stamp==state.stamp && it.routes.any { route -> route.shape==shape } }==true
        }.getOrDefault(false)

    fun bind(c:Context,pkg:String,run:AgentPlan){
        if(pkg !in apps)return
        val state=runCatching { read(c,pkg) }.getOrNull() ?: return
        if(run.learnedShape(state.publicTabs)==null)return
        bindings.bind(run,pkg,revision(pkg,state))
    }

    private fun finish(c:Context,pkg:String,run:AgentPlan,verified:Boolean):Boolean {
        if(!bindings.has(run))return false // no enrollment: never read app storage
        val state=runCatching { read(c,pkg) }.getOrNull()
        if(state==null){bindings.discard(run);return false}
        if(!bindings.claim(run,pkg,revision(pkg,state)))return false
        return runCatching {
            val shape=(if(verified)run.consumeVerifiedRoute(state.publicTabs) else run.learnedShape(state.publicTabs)) ?: return false
            val routes=if(verified)VerifiedRoute.remember(state.routes,shape,System.currentTimeMillis(),state.publicTabs)
                else state.routes.filterNot{it.shape==shape}
            write(c,pkg,state.copy(routes=routes))
            true
        }.getOrDefault(false)
    }

    fun record(c:Context,pkg:String,run:AgentPlan)=finish(c,pkg,run,true)
    fun invalidate(c:Context,pkg:String,run:AgentPlan)=finish(c,pkg,run,false)
}
