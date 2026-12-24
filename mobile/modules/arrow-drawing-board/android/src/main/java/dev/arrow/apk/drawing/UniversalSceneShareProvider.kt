package dev.arrow.apk.drawing

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Each explicit share grants read access to one verified, app-produced file, never the shelf. */
class UniversalSceneShareProvider: FileProvider() {
  override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
    require(mode=="r" && uri.pathSegments.size==2 && uri.pathSegments[0]=="exports")
    val name=checkNotNull(uri.lastPathSegment)
    require(UniversalShare.validName(name))
    val f=File(UniversalShare.directory(checkNotNull(context)), name)
    require(f.isFile && UniversalShare.live(f,System.currentTimeMillis()))
    return checkNotNull(super.openFile(uri,mode))
  }
  override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int =
    throw UnsupportedOperationException("Read-only export.")
}
internal object UniversalShare {
  private val types=mapOf("json" to "application/json","glb" to "model/gltf-binary","png" to "image/png")
  private val pattern=Regex("[a-f0-9-]{36}\\.(json|glb|png)")
  fun directory(c:Context)=File(c.cacheDir,"universal-scene-share")
  fun validName(name:String)=pattern.matches(name)
  fun live(f:File,now:Long)=now-f.lastModified() in 0L..86_400_000L
  @Synchronized fun prepare(c:Context,format:String,bytes:ByteArray):Intent{
    val mime=checkNotNull(types[format]);require(bytes.size in 1..5_000_000)
    val dir=directory(c);check(dir.isDirectory||dir.mkdirs())
    val now=System.currentTimeMillis()
    val files=checkNotNull(dir.listFiles()).filter{it.isFile}
    files.filter{!validName(it.name)||!live(it,now)}.forEach{check(it.delete())}
    files.filter{it.exists()}.sortedByDescending{it.lastModified()}.drop(7).forEach{check(it.delete())}
    val out=File(dir,UUID.randomUUID().toString()+"."+format)
    try {
      out.outputStream().use{it.write(bytes);it.fd.sync()}
      out.inputStream().use{ExportCheck.verify(bytes,it)}
      val uri=FileProvider.getUriForFile(c,c.packageName+".universal-scene-share",out,"Arrow-scene."+format)
      return Intent(Intent.ACTION_SEND).apply{
        type=mime;putExtra(Intent.EXTRA_STREAM,uri);clipData=ClipData.newRawUri("Arrow scene",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    }catch(e:Exception){out.delete();throw e}
  }
}
