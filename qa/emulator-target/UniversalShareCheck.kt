package dev.arrow.apk.drawing

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

/** x86 test APK only; call the product's real writer/provider. No share sheet
 * recipient, network, shared-storage permission, or public filesystem access. */
object UniversalShareCheck {
    @JvmStatic fun run(c: Context) {
        check(c.packageName == "com.arrowcompanion.apk")
        val raw = UniversalRenderProbeScene.scene("#FF2118")
        val png = ByteArrayOutputStream().use { output ->
            val image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            try { image.eraseColor(android.graphics.Color.GREEN); check(image.compress(Bitmap.CompressFormat.PNG, 100, output)) }
            finally { image.recycle() }
            output.toByteArray()
        }
        val glb = UniversalGlb.encodeForExport(raw, 1)
        check(UniversalAssetGuard.inspect(glb).triangles > 0)
        val scope = c.packageName + ".universal-scene-share"
        for ((format, mime, bytes) in listOf(Triple("json","application/json",raw.toByteArray(Charsets.UTF_8)),
                Triple("glb","model/gltf-binary",glb), Triple("png","image/png",png))) {
            val intent = UniversalShare.prepare(c, format, bytes)
            @Suppress("DEPRECATION")
            val uri: Uri = checkNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM))
            check(intent.action == Intent.ACTION_SEND && intent.type == mime && intent.component == null)
            check(intent.flags == Intent.FLAG_GRANT_READ_URI_PERMISSION && intent.clipData?.itemCount == 1)
            check(intent.clipData?.getItemAt(0)?.uri == uri && uri.scheme == "content" && uri.authority == scope)
            val name = checkNotNull(uri.lastPathSegment)
            check(uri.pathSegments == listOf("exports",name) && UniversalShare.validName(name))
            val file = File(UniversalShare.directory(c),name)
            try {
                fun read() = checkNotNull(c.contentResolver.openInputStream(uri)).use { it.readBytes() }
                check(read().contentEquals(bytes))
                // Even another component in the same UID cannot use this read-only
                // endpoint to mutate the payload or delete it behind the user's back.
                for(mode in listOf("w","wa","rw","rwt"))check(runCatching {
                    checkNotNull(c.contentResolver.openFileDescriptor(uri,mode)).use { }
                }.isFailure)
                check(runCatching { c.contentResolver.delete(uri,null,null) }.isFailure)
                check(read().contentEquals(bytes))
                check(file.setLastModified(System.currentTimeMillis()-86_400_001L))
                check(runCatching { read() }.isFailure)
            } finally { check(!file.exists() || file.delete()) }
        }
    }
}
