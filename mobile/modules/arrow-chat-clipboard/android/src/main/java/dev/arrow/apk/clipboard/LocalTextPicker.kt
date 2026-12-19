package dev.arrow.apk.clipboard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import java.util.UUID

internal class LocalTextContract : AppContextActivityResultContract<String, Uri?> {
  override fun createIntent(context: Context, input: String): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    type="text/plain"
    putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
  }
  override fun parseResult(input: String, resultCode: Int, intent: Intent?): Uri? =
    if (resultCode == Activity.RESULT_OK && intent?.clipData == null) intent?.data else null
}

/** An opaque one-use grant to inspect one regular file from Android's local Files/Downloads providers.
 * No persistent permission, URI in JS, filename, raw logs, or provider-controlled network endpoint.
 */
internal class LocalTextSelection {
  private data class Ticket(val key:String, val uri:Uri, val until:Long, val owner: Activity)
  private var slot:Ticket?=null
  private var generation=0L
  private var choosing=false
  private val timer=Handler(Looper.getMainLooper())
  @Synchronized fun begin(): Long {
    check(!choosing) { "The file picker is already open." }
    choosing=true;slot=null;return ++generation
  }
  @Synchronized fun ended() {choosing=false}
  @Synchronized fun stage(ctx:Activity, gen:Long, uri:Uri?):String? {
    if(gen!=generation || uri==null)return null
    require(uri.scheme=="content" && uri.query==null && uri.fragment==null)
    val pkg=when(uri.authority){
      "com.android.externalstorage.documents"->"com.android.externalstorage"
      "com.android.providers.downloads.documents"->"com.android.providers.downloads"
      else->throw IllegalArgumentException("Select a local plain-text document from Files or Downloads.")
    }
    @Suppress("DEPRECATION")
    val provider=ctx.packageManager.resolveContentProvider(uri.authority!!,0)
    require(provider?.packageName==pkg && (provider.applicationInfo.flags and
      (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0) { "A verified local document provider is required." }
    require(DocumentsContract.isDocumentUri(ctx,uri)) { "Choose a local document." }
    val key=UUID.randomUUID().toString()
    slot=Ticket(key,uri,SystemClock.elapsedRealtime()+60_000,ctx)
    timer.postDelayed({discard(key)},60_000)
    return key
  }
  @Synchronized fun discard(key:String){if(slot?.key==key)slot=null}
  @Synchronized fun cancelAll(){generation++;slot=null}
  @Synchronized private fun take(ctx:Activity,key:String):Uri {
    val pick=slot
    require(pick!=null && pick.key==key && pick.owner===ctx && SystemClock.elapsedRealtime()<pick.until) {"Selection expired."}
    slot=null
    return pick.uri
  }
  fun review(ctx:Activity,key:String):String {
    val uri=take(ctx,key)
    try {
      val cr=ctx.contentResolver
      require(cr.getType(uri)?.lowercase(java.util.Locale.ROOT)=="text/plain")
      val fd=cr.openFileDescriptor(uri,"r") ?: throw IllegalStateException()
      fd.use {
        val info=Os.fstat(fd.fileDescriptor)
        require(OsConstants.S_ISREG(info.st_mode) && info.st_size in 0L..16_000L)
        // Reject pipes, sockets, virtual documents, directories or oversized regular files before reading.
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { stream -> TextAttachment.decode(stream) }
      }
    } catch (_: Exception){throw IllegalArgumentException("Choose a local UTF-8 plain-text file within 16 KB and 4,000 characters.")}
  }
}
