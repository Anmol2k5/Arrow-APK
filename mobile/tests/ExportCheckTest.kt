package dev.arrow.apk.drawing

fun main() {
  val data = ByteArray(16385) { (it % 251).toByte() }
  ExportCheck.verify(data, data.inputStream())
  for (bad in listOf(ByteArray(0), data.copyOf(16384), data.copyOf(16386),
      data.clone().apply { this[8192] = 42 })) {
    check(runCatching { ExportCheck.verify(data, bad.inputStream()) }.isFailure)
  }
  println("Export readback: matching, truncated, changed and trailing bytes checked.")
}
