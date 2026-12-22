package dev.arrow.apk

import android.content.Context
import android.util.AtomicFile
import java.io.File

/**
 * Local opt-in only. Stores a package enrollment, version stamp, timestamps
 * and a maximum of four Q/F/B sequences under Android's private no-backup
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

    private data class Enrollment(val stamp:String,val routes:List<VerifiedRoute.Entry>)
    private val bindings=java.util.WeakHashMap<AgentPlan,String>()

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
        val bytes=file.readFully()
        require(bytes.size in 1..512)
        val rows=bytes.decodeToString().lines()
        val prefix=version(c,pkg)
        val stamp=rows.first()
        if(!stamp.startsWith(prefix) || stamp.removePrefix(prefix).toLongOrNull()==null){
            file.delete()
            return null
        }
        return Enrollment(stamp,VerifiedRoute.read(rows.drop(1),System.currentTimeMillis()))
    }

    private fun write(c:Context,pkg:String,state:Enrollment){
        val data=(listOf(state.stamp)+state.routes.map{"${it.shape}:${it.created}"}).joinToString("\n")
        val file=store(c,pkg)
        val stream=file.startWrite()
        try{
            stream.write(data.toByteArray())
            file.finishWrite(stream)
        }catch(e:Exception){
            file.failWrite(stream)
            throw e
        }
    }

    fun settings(c:Context,pkg:String):Map<String,Any> {
        val state=read(c,pkg)
        return mapOf("enabled" to (state!=null),"routes" to (state?.routes?.map{it.shape} ?: emptyList<String>()))
    }

    fun change(c:Context,pkg:String,operation:String):Boolean {
        val file=store(c,pkg)
        when(operation){
            "enable" -> if(read(c,pkg)==null){
                write(c,pkg,Enrollment(version(c,pkg)+System.nanoTime(),emptyList()))
            }
            "disable" -> {
                file.delete()
                return !file.baseFile.exists()
            }
            "clearAll" -> {
                for(app in apps)store(c,app).delete()
                return apps.none{store(c,it).baseFile.exists()}
            }
            else -> {
                val shape=operation.removePrefix("delete:")
                if(operation==shape || !VerifiedRoute.valid(shape))return false
                val state=read(c,pkg) ?: return false
                write(c,pkg,state.copy(routes=state.routes.filterNot{it.shape==shape}))
            }
        }
        return true
    }

    fun bind(c:Context,pkg:String,run:AgentPlan){
        if(pkg !in apps || run.learnedShape()==null)return
        val state=runCatching { read(c,pkg) }.getOrNull() ?: return
        bindings[run]=pkg+"|"+state.stamp
    }

    private fun finish(c:Context,pkg:String,run:AgentPlan,verified:Boolean):Boolean {
        val binding=bindings.remove(run) ?: return false
        return runCatching {
            val state=read(c,pkg) ?: return false
            if(binding!=pkg+"|"+state.stamp)return false
            val shape=(if(verified)run.consumeVerifiedRoute() else run.learnedShape()) ?: return false
            val routes=if(verified)VerifiedRoute.remember(state.routes,shape,System.currentTimeMillis())
                else state.routes.filterNot{it.shape==shape}
            write(c,pkg,state.copy(routes=routes))
            true
        }.getOrDefault(false)
    }

    fun record(c:Context,pkg:String,run:AgentPlan)=finish(c,pkg,run,true)
    fun invalidate(c:Context,pkg:String,run:AgentPlan)=finish(c,pkg,run,false)
}
