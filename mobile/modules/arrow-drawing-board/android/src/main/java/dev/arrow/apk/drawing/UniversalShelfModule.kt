package dev.arrow.apk.drawing

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import expo.modules.kotlin.activityresult.AppContextActivityResultContract
import expo.modules.kotlin.activityresult.AppContextActivityResultLauncher
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import org.json.JSONObject

/** Independent no-backup scene shelf. Never store credentials, screenshot data, or audio. */
class UniversalShelfModule : Module() {
  private lateinit var picker: AppContextActivityResultLauncher<String, Uri?>
  private companion object { val lock=Any() }
  private val pickerBusy=java.util.concurrent.atomic.AtomicBoolean(false)
  private fun foreground(requireWindowFocus:Boolean=true): Activity {
    val a=checkNotNull(appContext.currentActivity)
    check((!requireWindowFocus||a.hasWindowFocus()) && !a.isFinishing && !a.isDestroyed &&
      a.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false)
    return a
  }
  private fun file(a: Activity)=AtomicFile(File(a.noBackupFilesDir,"arrow-universal-scenes-v1.json"))
  private fun readBounded(input: InputStream, max: Int): String {
    val output=java.io.ByteArrayOutputStream()
    val buffer=ByteArray(8192)
    while(true) {
      val count=input.read(buffer)
      if(count<0) break
      require(output.size()+count<=max)
      output.write(buffer,0,count)
    }
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output.toByteArray())).toString()
  }
  private fun imported(a: Activity, uri: Uri): String {
    require(uri.scheme=="content" && uri.query==null && uri.fragment==null && DocumentsContract.isDocumentUri(a,uri))
    val expected=when(uri.authority){
      "com.android.externalstorage.documents" -> "com.android.externalstorage"
      "com.android.providers.downloads.documents" -> "com.android.providers.downloads"
      else -> throw IllegalArgumentException("Choose a local file in Android Files or Downloads.")
    }
    @Suppress("DEPRECATION")
    val provider=a.packageManager.resolveContentProvider(uri.authority!!,0)
    require(provider?.packageName==expected && (provider.applicationInfo.flags and
      (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)
    return checkNotNull(a.contentResolver.openInputStream(uri)).use { readBounded(it,524288) }
  }
  override fun definition()=ModuleDefinition {
    Name("ArrowUniversalShelf")
    RegisterActivityContracts { picker=registerForActivityResult(UniversalSceneDocumentContract()) }
    AsyncFunction("load") Coroutine { ->
      // Reading our own no-backup file is safe during initial window attachment/IME transitions.
      // User-initiated saves and picker launches below still require focus.
      val a=withContext(Dispatchers.Main.immediate){foreground(false)}
      withContext(Dispatchers.IO){
        synchronized(lock){
          val f=file(a)
          if(!f.baseFile.exists() && !File(f.baseFile.path+".bak").exists()) null
          else {
            // Android restores interrupted legacy AtomicFile writes before our checked writer takes over.
            f.openRead().use { }; SceneShelfFile.read(f.baseFile)
          }
        }
      }
    }
    AsyncFunction("loadRecovery") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){foreground(false)}
      withContext(Dispatchers.IO){synchronized(lock){SceneShelfFile.read(SceneShelfFile.recovery(file(a).baseFile))}}
    }
    AsyncFunction("save") Coroutine { json: String ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      withContext(Dispatchers.IO){
        val bytes=json.toByteArray(Charsets.UTF_8)
        val body=JSONObject(json)
        require(bytes.size in 2..SceneShelfFile.MAX_BYTES && body.optInt("version") in 2..3 && body.getJSONArray("projects").length()<=12 && body.has("draft"))
        synchronized(lock){
          val f=file(a);if(File(f.baseFile.path+".bak").exists()) f.openRead().close()
          SceneShelfFile.save(f.baseFile,bytes)
        }
      }
    }
    AsyncFunction("importScene") Coroutine { ->
      val a=withContext(Dispatchers.Main.immediate){foreground()}
      check(pickerBusy.compareAndSet(false,true))
      try {
      val uri=withContext(Dispatchers.Main.immediate){picker.launch("json")}
      if(uri==null) null
      else withContext(Dispatchers.IO) {
        check(appContext.currentActivity===a && !a.isFinishing && !a.isDestroyed)
        imported(a,uri)
      }
      } finally {pickerBusy.set(false)}
    }
  }
}

internal class UniversalSceneDocumentContract: AppContextActivityResultContract<String,Uri?> {
  override fun createIntent(context: Context,input: String): Intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    putExtra(Intent.EXTRA_LOCAL_ONLY,true)
    type="application/json"
  }
  override fun parseResult(input:String,resultCode:Int,intent:Intent?):Uri?=
    if(resultCode==Activity.RESULT_OK && intent?.clipData==null) intent?.data else null
}
