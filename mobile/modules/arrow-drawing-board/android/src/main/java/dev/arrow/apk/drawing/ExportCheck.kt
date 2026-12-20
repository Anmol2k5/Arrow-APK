package dev.arrow.apk.drawing

import java.io.InputStream

internal object ExportCheck {
  fun verify(expected:ByteArray,input:InputStream) {
    require(expected.isNotEmpty())
    val block=ByteArray(8192)
    var offset=0
    while(offset<expected.size) {
      val count=input.read(block,0,minOf(block.size,expected.size-offset))
      check(count>0)
      for(i in 0 until count) check(block[i]==expected[offset+i])
      offset+=count
    }
    check(input.read()==-1)
  }
}
