package dev.arrow.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.arrow.apk.AgentDocument
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** Worker only. Process one page at a time. The OCR callback owns the bitmap until it completes. */
internal object DocumentReader {
    private const val MAX_BYTES=10*1024*1024
    private const val EDGE=2048
    private fun recognize(image:Bitmap,hindi:Boolean):String {
        val signal=CountDownLatch(1)
        var text=""
        try {
            val engine=checkNotNull(LocalOcrFactory.create())
            check(!hindi || engine.supportsDevanagari())
            engine.recognize(image,hindi){reading->
                text=reading?.text()?.trim().orEmpty()
                image.recycle()
                signal.countDown()
            }
        }catch(e:Exception){image.recycle();throw e}
        check(signal.await(30,TimeUnit.SECONDS))
        return text
    }

    fun read(context:Context,uri:Uri,hindi:Boolean,current:()->Boolean):String {
        require(uri.scheme=="content" && !uri.authority.isNullOrBlank())
        val resolver=context.contentResolver
        val pdf=resolver.getType(uri)=="application/pdf"
        val temp=File.createTempFile("scan-",null,context.cacheDir)
        val file=try{RandomAccessFile(temp,"rw")}finally{temp.delete()}
        file.use{out->
            check(!temp.exists())
            checkNotNull(resolver.openInputStream(uri)).use{input->
                val buf=ByteArray(32768)
                var total=0
                while(current()){
                    val n=input.read(buf)
                    if(n<0)break
                    total+=n
                    require(total<=MAX_BYTES)
                    out.write(buf,0,n)
                }
                check(total>0 && current())
            }
            out.seek(0)
            if(!pdf){
                val image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(out.channel.map(FileChannel.MapMode.READ_ONLY,0,out.length()))){decoder,info,_->
                    val w=info.size.width
                    val h=info.size.height
                    require(!info.isAnimated && w.toLong()*h in 1..100_000_000L)
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    if(max(w,h)>EDGE)decoder.setTargetSize(max(1,w*EDGE/max(w,h)),max(1,h*EDGE/max(w,h)))
                }
                return recognize(image,hindi).also{require(it.isNotBlank() && it.length<=AgentDocument.LIMIT)}
            }
            ParcelFileDescriptor.dup(out.fd).use{fd->
                PdfRenderer(fd).use{doc->
                    require(doc.pageCount in 1..AgentDocument.PAGES)
                    val result=StringBuilder()
                    var readable=false
                    for(i in 0 until doc.pageCount){
                        check(current())
                        val bitmap=doc.openPage(i).use{page->
                            val scale=EDGE.toDouble()/max(page.width,page.height)
                            Bitmap.createBitmap(max(1,(page.width*scale).toInt()),max(1,(page.height*scale).toInt()),Bitmap.Config.ARGB_8888).also{
                                it.eraseColor(Color.WHITE)
                                page.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                        val text=recognize(bitmap,hindi)
                        if(text.isNotBlank())readable=true
                        result.append("Page ").append(i+1).append("\n").append(text.ifBlank{"[No readable text]"}).append("\n\n")
                        require(result.length<=AgentDocument.LIMIT)
                    }
                    check(readable)
                    return result.toString().trim()
                }
            }
        }
    }
}
