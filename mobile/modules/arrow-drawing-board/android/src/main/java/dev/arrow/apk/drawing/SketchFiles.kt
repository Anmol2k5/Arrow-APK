package dev.arrow.apk.drawing

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.AtomicFile
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import java.io.File

internal class SketchDocumentContract : AppContextActivityResultContract<String,Uri?> {
  override fun createIntent(context:Context, input:String):Intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    putExtra(Intent.EXTRA_LOCAL_ONLY,true)
    putExtra(Intent.EXTRA_TITLE,when(input){"glb"->"Arrow-scene.glb";"json"->"Arrow-scene.json";"scene-png"->"Arrow-scene.png";"svg"->"Arrow-sketch.svg";else->"Arrow-sketch.png"})
    type=when(input){"glb"->"model/gltf-binary";"json"->"application/json";"svg"->"image/svg+xml";else->"image/png"}
  }
  override fun parseResult(input:String,resultCode:Int,intent:Intent?):Uri?=
    if(resultCode==Activity.RESULT_OK && intent?.clipData==null) intent?.data else null
}
/** App-private, no Android backup. Access granted only to the system
 * document picked by the user; neither URI nor paths leave native code. */
internal class SketchFiles {
  private var generation=0L
  private var pending=0L
  private var until=0L
  private val max= 1_200_000
  @Synchronized fun begin():Long{
    check(pending==0L);pending=++generation;until=SystemClock.elapsedRealtime()+120_000;return pending
  }
  @Synchronized fun owns(value:Long)=pending==value && SystemClock.elapsedRealtime()<until
  @Synchronized fun end(value:Long){if(pending==value)pending=0L}
  @Synchronized fun invalidate(){pending=0L}
  private fun file(a:Activity,draft:Boolean)=AtomicFile(File(a.noBackupFilesDir,if(draft)"arrow-draft-v1.json" else "arrow-sketches-v1.json"))
  @Synchronized fun deleteDraft(a:Activity){file(a,true).delete()}
  @Synchronized fun read(a:Activity,draft:Boolean=false):String? {
    val f=file(a,draft)
    if(!f.baseFile.exists()&&!File(f.baseFile.path+".bak").exists())return null
    return f.openRead().use { input ->
      val out=java.io.ByteArrayOutputStream()
      val block=ByteArray(8192)
      while(true){
        val count=input.read(block); if(count<0)break
        require(out.size()+count<=max);out.write(block,0,count)
      }
      Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString()
    }
  }
  @Synchronized fun write(a:Activity,json:String,draft:Boolean=false){
    val data=json.toByteArray(Charsets.UTF_8);require(data.size in 2..max)
    val f=file(a,draft);val out=f.startWrite()
    try {out.write(data);f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
  }
  fun writeDocument(a:Activity,uri:Uri,data:ByteArray){
    require(uri.scheme=="content" && uri.query==null && uri.fragment==null && DocumentsContract.isDocumentUri(a,uri))
    val expected=when(uri.authority){
      "com.android.externalstorage.documents"->"com.android.externalstorage"
      "com.android.providers.downloads.documents"->"com.android.providers.downloads"
      else->throw IllegalArgumentException("Use Android Files or Downloads to save this drawing.")
    }
    @Suppress("DEPRECATION")
    val provider=a.packageManager.resolveContentProvider(uri.authority!!,0)
    require(provider?.packageName==expected && (provider.applicationInfo.flags and
      (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)
    require(data.size in 1..5_000_000)
    checkNotNull(a.contentResolver.openOutputStream(uri,"wt")).use { it.write(data) }
    // Providers can acknowledge a partial write. Read only our chosen document,
    // compare incrementally and fail on truncation, changed bytes or a stale tail.
    checkNotNull(a.contentResolver.openInputStream(uri)).use { input ->
      ExportCheck.verify(data,input)
    }
  }
}
