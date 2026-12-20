package dev.arrow.localmodel

internal object LocalNano {
  suspend fun status(): String = "not_bundled"
  @Suppress("UNUSED_PARAMETER")
  suspend fun stream(prompt: String, emit: suspend (String) -> Unit): Unit =
    throw IllegalStateException("This build does not include the on-device model adapter.")
}
