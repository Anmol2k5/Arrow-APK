package dev.arrow.apk

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import expo.modules.kotlin.Promise
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.util.Locale

/** User-triggered Android speech. It never uses the default network recognizer or calls an API. */
class LocalAssistantVoice : Module() {
  private val main = Handler(Looper.getMainLooper())
  private var active: VoiceWork? = null

  private class VoiceWork(val promise: Promise, val activity: Activity) {
    var recognizer: SpeechRecognizer? = null
    var synthesizer: TextToSpeech? = null
    var timeout: Runnable? = null
  }

  override fun definition() = ModuleDefinition {
    Name("ArrowLocalAssistantVoice")

    AsyncFunction("dictate") { locale: String, promise: Promise ->
      startDictation(locale, promise)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("speak") { text: String, locale: String, promise: Promise ->
      startSpeaking(text, locale, promise)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("stop") {
      cancelActive()
    }.runOnQueue(Queues.MAIN)

    OnActivityEntersBackground { onMain(::cancelActive) }
    OnActivityDestroys { onMain(::cancelActive) }
    OnDestroy { onMain(::cancelActive) }
  }

  private fun onMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
  }

  private fun initialCheck(tag: String, promise: Promise): Activity? {
    if (tag != "hi-IN" && tag != "en-IN") {
      promise.reject("VOICE_LOCALE", "Choose Hindi (India) or English (India).", null)
      return null
    }
    val activity = appContext.currentActivity
    if (Build.VERSION.SDK_INT < 33 || activity == null || !inForeground(activity)) {
      promise.reject("VOICE_UNAVAILABLE", "Local voice needs Android 13 or newer with Arrow in front.", null)
      return null
    }
    return activity
  }

  private fun inForeground(activity: Activity): Boolean =
    appContext.currentActivity === activity && !activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()

  private fun begin(promise: Promise, activity: Activity, timeoutMs: Long): VoiceWork {
    cancelActive()
    return VoiceWork(promise, activity).also { work ->
      active = work
      work.timeout = Runnable {
        fail(work, "VOICE_TIMEOUT", "Local voice timed out. You can try again or use text.")
      }.also { main.postDelayed(it, timeoutMs) }
    }
  }

  private fun cleanup(work: VoiceWork): Boolean {
    if (active !== work) return false
    active = null
    work.timeout?.let(main::removeCallbacks)
    work.timeout = null
    work.recognizer?.let {
      runCatching { it.cancel() }
      runCatching { it.destroy() }
    }
    work.recognizer = null
    work.synthesizer?.let {
      runCatching { it.stop() }
      runCatching { it.shutdown() }
    }
    work.synthesizer = null
    return true
  }

  private fun fail(work: VoiceWork, code: String, message: String) {
    if (cleanup(work)) work.promise.reject(code, message, null)
  }

  private fun succeed(work: VoiceWork, value: Any) {
    if (active !== work) return
    if (!inForeground(work.activity)) {
      fail(work, "VOICE_CANCELED", "Local voice stopped when Arrow left the foreground.")
      return
    }
    if (cleanup(work)) work.promise.resolve(value)
  }

  private fun cancelActive() {
    active?.let { fail(it, "VOICE_CANCELED", "Local voice stopped.") }
  }

  private fun startDictation(tag: String, promise: Promise) {
    val activity = initialCheck(tag, promise) ?: return
    if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      promise.reject("VOICE_MIC_PERMISSION", "Allow microphone access for dictation, or type your message.", null)
      return
    }
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
      promise.reject("VOICE_NO_ENGINE", "This phone does not offer on-device dictation. Type your message instead.", null)
      return
    }
    val work = begin(promise, activity, 22_000L)
    val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    try {
      val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity.applicationContext)
      work.recognizer = recognizer
      recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(error: Int) {
          when (error) {
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
              fail(work, "VOICE_NO_LANGUAGE", "The selected offline dictation language is not installed. Type your message instead.")
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
              fail(work, "VOICE_NO_MATCH", "No clear speech was heard. Try again or type.")
            else -> fail(work, "VOICE_UNAVAILABLE", "On-device dictation could not complete. No online fallback was used.")
          }
        }
        override fun onResults(results: Bundle?) {
          val transcript = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim()?.take(500).orEmpty().let { limited ->
              if (limited.lastOrNull()?.isHighSurrogate() == true) limited.dropLast(1) else limited
            }
          if (transcript.isEmpty()) fail(work, "VOICE_NO_MATCH", "No clear speech was heard. Try again or type.")
          else succeed(work, transcript)
        }
      })
      recognizer.checkRecognitionSupport(request, activity.mainExecutor, object : RecognitionSupportCallback {
        override fun onSupportResult(recognitionSupport: RecognitionSupport) {
          if (active !== work) return
          if (!inForeground(activity)) {
            fail(work, "VOICE_CANCELED", "Local voice stopped when Arrow left the foreground.")
            return
          }
          val installed = recognitionSupport.installedOnDeviceLanguages.any {
            Locale.forLanguageTag(it.replace('_', '-')).toLanguageTag().equals(tag, ignoreCase = true)
          }
          if (!installed) {
            fail(work, "VOICE_NO_LANGUAGE", "Install the selected offline dictation language in Android, or type your message.")
            return
          }
          try {
            recognizer.startListening(request)
          } catch (_: RuntimeException) {
            fail(work, "VOICE_UNAVAILABLE", "On-device dictation could not start. No online fallback was used.")
          }
        }
        override fun onError(error: Int) {
          fail(work, "VOICE_UNAVAILABLE", "This phone could not verify offline dictation support. Type your message instead.")
        }
      })
    } catch (_: RuntimeException) {
      fail(work, "VOICE_UNAVAILABLE", "On-device dictation could not start. No online fallback was used.")
    }
  }

  private fun startSpeaking(rawText: String, tag: String, promise: Promise) {
    val activity = initialCheck(tag, promise) ?: return
    val text = rawText.trim()
    if (text.isEmpty() || text.length > 1500) {
      promise.reject("VOICE_TEXT", "Choose a reply of up to 1,500 characters to read aloud.", null)
      return
    }
    val work = begin(promise, activity, 90_000L)
    try {
      work.synthesizer = TextToSpeech(activity.applicationContext) { status ->
        // Always post so the engine handle has been assigned, even on synchronous failure.
        main.post {
          if (active !== work) return@post
          val engine = work.synthesizer
          if (!inForeground(activity) || engine == null || status != TextToSpeech.SUCCESS) {
            fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud is unavailable on this phone.")
            return@post
          }
          try {
            val voice = engine.voices.orEmpty()
              .filter {
                !it.isNetworkConnectionRequired &&
                  it.locale.toLanguageTag().equals(tag, ignoreCase = true) &&
                  TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
              }
              .maxByOrNull { it.quality }
            if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS
              || engine.voice?.name != voice.name || engine.voice?.isNetworkConnectionRequired != false) {
              fail(work, "VOICE_NO_LANGUAGE", "Install the selected offline text-to-speech voice in Android, or read the reply.")
              return@post
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
              override fun onStart(utteranceId: String?) {}
              override fun onDone(utteranceId: String?) { onMain { succeed(work, true) } }
              @Deprecated("Required by Android")
              override fun onError(utteranceId: String?) {
                onMain { fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not complete.") }
              }
              override fun onStop(utteranceId: String?, interrupted: Boolean) {
                onMain { fail(work, "VOICE_CANCELED", "Local voice stopped.") }
              }
            })
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "arrow-local-read") != TextToSpeech.SUCCESS) {
              fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not start.")
            }
          } catch (_: RuntimeException) {
            fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not start.")
          }
        }
      }
    } catch (_: RuntimeException) {
      fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not start.")
    }
  }
}
