package dev.arrow.localmodel

import android.os.Build
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.flow.collect

/** Uses the official ML Kit Prompt API only for a model already available through AICore. */
internal object LocalNano {
  suspend fun status(): String {
    if (Build.VERSION.SDK_INT < 26) return "unavailable"
    val model = Generation.getClient()
    try {
      return when (model.checkStatus()) {
        FeatureStatus.AVAILABLE -> "available"
        FeatureStatus.DOWNLOADABLE -> "downloadable"
        FeatureStatus.DOWNLOADING -> "downloading"
        else -> "unavailable"
      }
    } finally {
      model.close()
    }
  }

  suspend fun stream(prompt: String, emit: suspend (String) -> Unit) {
    check(Build.VERSION.SDK_INT >= 26)
    val model = Generation.getClient()
    try {
      check(model.checkStatus() == FeatureStatus.AVAILABLE)
      model.generateContentStream(prompt).collect { frame ->
        val delta = frame.candidates.firstOrNull()?.text
        if (!delta.isNullOrEmpty()) emit(delta)
      }
    } finally {
      model.close()
    }
  }
}
