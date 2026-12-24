package dev.arrow.apk.drawing

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** System SAF only. Local Files and Downloads are allowed; never pass any URI to JS,
 * retain a document permission, follow a reference in a file, or request storage access. */
internal class UniversalAssetDocumentContract:AppContextActivityResultContract<String,Uri?> {
  override fun createIntent(context:Context,input:String):Intent {
    require(input=="open" || input=="save")
    return Intent(if(input=="open") Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).apply {
      addCategory(Intent.CATEGORY_OPENABLE)
      putExtra(Intent.EXTRA_LOCAL_ONLY,true)
      if(input=="open"){
        type="*/*"
        putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("model/gltf-binary","model/gltf+json","application/json","application/octet-stream"))
      } else {type="model/gltf-binary";putExtra(Intent.EXTRA_TITLE,"Arrow-scene.glb")}
    }
  }
  override fun parseResult(input:String,resultCode:Int,intent:Intent?):Uri? =
    if(resultCode==Activity.RESULT_OK && intent?.clipData==null) intent?.data else null
}

class ArrowUniversalAssetModule:Module(){
  private lateinit var picker:AppContextActivityResultLauncher<String,Uri?>
  private var seq=0L
  private var pending=0L
  private var until=0L
  @Synchronized private fun begin():Long{
    val now=SystemClock.elapsedRealtime()
    check(pending==0L || now>=until){"Another document is open"}
    pending=++seq;until=now+120_000;return pending
  }
  @Synchronized private fun owns(id:Long)=pending==id && SystemClock.elapsedRealtime()<until
  @Synchronized private fun end(id:Long){if(pending==id)pending=0L}
  @Synchronized private fun invalidate(){pending=0L}
  private fun actual(a:Activity,token:Long):Boolean=owns(token)&&appContext.currentActivity===a&&!a.isFinishing&&!a.isDestroyed&&
    a.getSystemService(KeyguardManager::class.java)?.isDeviceLocked==false
  private fun focused():Activity{
    val a=checkNotNull(appContext.currentActivity)
    check(a.hasWindowFocus()&&!a.isFinishing&&!a.isDestroyed&&a.getSystemService(KeyguardManager::class.java)?.isDeviceLocked==false)
    return a
  }
  private fun allowed(a:Activity,uri:Uri){
    require(uri.scheme=="content" && uri.query==null && uri.fragment==null && DocumentsContract.isDocumentUri(a,uri)){"Select a local document in Files"}
    val pkg=when(uri.authority){
      "com.android.externalstorage.documents"->"com.android.externalstorage"
      "com.android.providers.downloads.documents"->"com.android.providers.downloads"
      else->throw IllegalArgumentException("Select a local file in Files or Downloads")
    }
    @Suppress("DEPRECATION") val info=a.packageManager.resolveContentProvider(uri.authority!!,0)
    require(info?.packageName==pkg && (info.applicationInfo.flags and
      (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0){"Select a local document in Files"}
  }
  private fun read(a:Activity,t:Long,input:InputStream,limit:Int):ByteArray=input.use { source ->
    val out=ByteArrayOutputStream();val chunk=ByteArray(16384)
    while(true){
      check(actual(a,t)){"Asset operation stopped"}
      val n=source.read(chunk);if(n==-1)break
      require(n>0 && out.size()+n<=limit){"Asset exceeds the local file budget"}
      out.write(chunk,0,n)
    }
    out.toByteArray()
  }
  override fun definition()=ModuleDefinition{
    Name("ArrowUniversalAsset")
    RegisterActivityContracts { picker=registerForActivityResult(UniversalAssetDocumentContract()) }
    OnDestroy { invalidate() }
    Function("cancel"){ invalidate() }
    AsyncFunction("pickAsset") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){focused()};val t=begin()
      try {
        val uri=withContext(Dispatchers.Main.immediate){check(actual(a,t));picker.launch("open")}
        if(uri==null)null else withContext(Dispatchers.IO){
          check(actual(a,t));allowed(a,uri)
          val input=read(a,t,checkNotNull(a.contentResolver.openInputStream(uri)),UniversalAssetGuard.MAX_INPUT)
          val asset=UniversalAssetGuard.inspect(input)
          check(actual(a,t));val id=UniversalAssetFiles.store(a,asset)
          // Never hold the cancellation lock across file IO. A completed private cache write
          // may persist, but a late result cannot reopen or replace the visible scene.
          check(actual(a,t))
          mapOf("id" to id,"bytes" to asset.glb.size,"meshes" to asset.meshes,"triangles" to asset.triangles)
        }
      }finally{end(t)}
    }
    AsyncFunction("openCatalogAsset") Coroutine { assetId:String ->
      val catalog=when(assetId){
        "rotation-axes" -> arrayOf("rotation-axes.gltf","e03c667bb6c00f44d3172d5219adb3e406c4428fa5aaf275e8b45e6589795427","Rotation axes","Orientation Test · Khronos · CC BY 4.0")
        "joint-animation" -> arrayOf("joint-animation.gltf","ab50835c678af3c6eb4335ba0a50d462300ee198fe307dbf886e74d6a2501ff9","Two-joint ribbon","Simple Skin · Marco Hutter · CC0 1.0")
        else -> throw IllegalArgumentException("Unknown bundled asset")
      }
      val a=withContext(Dispatchers.Main.immediate){focused()};val t=begin()
      try { withContext(Dispatchers.IO){
        // Closed catalogue identifier: no path, external URL, remote request or arbitrary file lookup.
        val data=read(a,t,a.assets.open("catalog/"+catalog[0]),48_000)
        check(UniversalAssetFiles.sha(data)==catalog[1])
        val verified=UniversalAssetGuard.inspect(data);check(actual(a,t))
        val id=UniversalAssetFiles.store(a,verified);check(actual(a,t))
        mapOf("id" to id,"bytes" to verified.glb.size,"meshes" to verified.meshes,"triangles" to verified.triangles,
          "title" to catalog[2],"credit" to catalog[3])
      }}finally{end(t)}
    }
    AsyncFunction("exportScene") Coroutine { json:String,quality:Int ->
      val a=withContext(Dispatchers.Main.immediate){focused()};val t=begin()
      try {
        val bytes=withContext(Dispatchers.Default){UniversalGlb.encodeForExport(json,quality)}
        val uri=withContext(Dispatchers.Main.immediate){check(actual(a,t));picker.launch("save")}
        if(uri==null) false else withContext(Dispatchers.IO){
          check(actual(a,t));allowed(a,uri)
          checkNotNull(a.contentResolver.openOutputStream(uri,"wt")).use{out->
            var pos=0;while(pos<bytes.size){check(actual(a,t));val n=minOf(16384,bytes.size-pos);out.write(bytes,pos,n);pos+=n}
          }
          // A provider acknowledging the write alone is not proof: reopen and verify bytes.
          val written=read(a,t,checkNotNull(a.contentResolver.openInputStream(uri)),UniversalAssetGuard.MAX_INPUT)
          check(written.contentEquals(bytes)){"Saved GLB did not match"}
          check(actual(a,t));true
        }
      }finally{end(t)}
    }
    AsyncFunction("listAssets") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){focused()}
      withContext(Dispatchers.IO){UniversalAssetFiles.list(a)}
    }
    AsyncFunction("clearAssets") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){focused()};invalidate()
      withContext(Dispatchers.IO){UniversalAssetFiles.clear(a)}
    }
  }
}
