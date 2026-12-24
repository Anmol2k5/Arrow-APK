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
import android.speech.tts.Voice
import expo.modules.kotlin.Promise
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.util.Locale

/** User-triggered Android speech. It never uses the default network recognizer or calls an API. */
class LocalAssistantVoice : Module() {
  private val main = Handler(Looper.getMainLooper())
  private var active: VoiceWork? = null

  private class VoiceWork(val promise: Promise, val activity: Activity, val id: Int) {
    var listening = false
    var ending = false
    var lastPreviewAt = 0L
    var lastLevelAt = 0L
    var recognizer: SpeechRecognizer? = null
    var synthesizer: TextToSpeech? = null
    var timeout: Runnable? = null
    var island: ArrowIslandSessions.Lease? = null
    var audioClaim = false
    var sceneTurn = false
  }

  override fun definition() = ModuleDefinition {
    Name("ArrowLocalAssistantVoice")
    Events("onVoiceProgress")

    AsyncFunction("openRealtimeVoice") {
      val activity = appContext.currentActivity ?: throw IllegalStateException("Open Arrow first.")
      check(Build.VERSION.SDK_INT >= 33 && inForeground(activity)) { "Open Arrow on Android 13 or later." }
      cancelActive()
      activity.startActivity(Intent(activity, RealtimeVoiceActivity::class.java))
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("dictate") { locale: String, id: Int, promise: Promise ->
      startDictation(locale, id, promise)
    }.runOnQueue(Queues.MAIN)

    // Scene follow-ups never preempt a chat, lesson or another scene's active request.
    AsyncFunction("dictateScene") { locale: String, id: Int, promise: Promise ->
      if (active != null) promise.reject("VOICE_BUSY", "Another Arrow voice operation is active.", null)
      else startDictation(locale, id, promise, silenceMs = 1600, sceneTurn = true)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopSceneRequest") { id: Int ->
      val work = active
      if (work != null && work.sceneTurn && work.id == id) cancelActive()
    }.runOnQueue(Queues.MAIN)

    // Recognizer services may ignore silence hints; voice UIs must still offer Stop.
    AsyncFunction("dictateWithSilence") { locale: String, id: Int, silenceMs: Int, promise: Promise ->
      if (silenceMs !in setOf(900, 1600, 2600)) {
        promise.reject("VOICE_OPTIONS", "Unsupported silence interval.", null)
      } else startDictation(locale, id, promise, silenceMs)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("speak") { text: String, locale: String, rate: Double, voiceName: String?, id: Int, promise: Promise ->
      startSpeaking(text, locale, rate, voiceName, id, promise)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("listVoices") { locale: String, id: Int, promise: Promise ->
      listVoices(locale, id, promise)
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("finishDictation") { id: Int ->
      val work = active
      if (work != null && work.id == id && work.listening && !work.ending && inForeground(work.activity)) {
        work.ending = true
        emitProgress(work, "processing")
        try {
          work.recognizer?.stopListening()
        } catch (_: RuntimeException) {
          fail(work, "VOICE_UNAVAILABLE", "On-device dictation could not finish.")
        }
      }
    }.runOnQueue(Queues.MAIN)

    // JS views can unmount in a different order than a new view starts.
    // A stop from Chat or Phone Commands only owns its own native operation.
    AsyncFunction("stopRequest") { id: Int ->
      val work = active
      if (work != null && work.id == id) cancelActive()
    }.runOnQueue(Queues.MAIN)

    // A late whiteboard cleanup must never cancel another voice feature.
    AsyncFunction("stopLessonSpeech") { id: Int ->
      val work = active
      if (id < 0 && work != null && work.id == id) cancelActive()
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

  private fun begin(promise: Promise, activity: Activity, id: Int, timeoutMs: Long): VoiceWork {
    cancelActive()
    return VoiceWork(promise, activity, id).also { work ->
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
    work.island?.close()
    work.island = null
    if (work.audioClaim) WakeService.releaseForegroundMic(work)
    work.audioClaim = false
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

  private fun emitProgress(work: VoiceWork, phase: String, preview: String? = null, level: Double? = null) {
    if (active !== work || !inForeground(work.activity)) return
    sendEvent("onVoiceProgress", bundleOfProgress(work.id, phase, preview, level))
  }

  private fun bundleOfProgress(id: Int, phase: String, preview: String?, level: Double?) = Bundle().apply {
    putInt("id", id)
    putString("phase", phase)
    if (preview != null) putString("preview", preview)
    if (level != null) putDouble("level", level)
  }

  private fun transcript(results: Bundle?): String =
    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
      ?.firstOrNull()?.trim()?.take(500).orEmpty().let { limited ->
        if (limited.lastOrNull()?.isHighSurrogate() == true) limited.dropLast(1) else limited
      }

  private fun claimAudio(work: VoiceWork, phase: ArrowIslandSessions.Phase): Boolean {
    if (!WakeService.prepareForegroundMic(work.activity, work)) {
      fail(work, "VOICE_BUSY", "Another Arrow audio session is active.")
      return false
    }
    work.audioClaim = true
    return try {
      work.island = ArrowIslandSessions.register(ArrowIslandSessions.Source.VOICE, phase,
        { onMain { if (active === work) cancelActive() } }, false)
      true
    } catch (_: IllegalStateException) {
      fail(work, "VOICE_BUSY", "Another Arrow voice operation is active.")
      false
    }
  }

  private fun startDictation(tag: String, id: Int, promise: Promise, silenceMs: Int? = null, sceneTurn: Boolean = false) {
    val activity = initialCheck(tag, promise) ?: return
    if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      promise.reject("VOICE_MIC_PERMISSION", "Allow microphone access for dictation, or type your message.", null)
      return
    }
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
      promise.reject("VOICE_NO_ENGINE", "This phone does not offer on-device dictation. Type your message instead.", null)
      return
    }
    val work = begin(promise, activity, id, 22_000L)
    work.sceneTurn = sceneTurn
    if (!claimAudio(work, ArrowIslandSessions.Phase.LISTENING)) return
    val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
      silenceMs?.let { putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, it.toLong()) }
    }
    try {
      val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity.applicationContext)
      work.recognizer = recognizer
      recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
          if (!work.ending) emitProgress(work, "listening")
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
          if (work.ending || !rmsdB.isFinite()) return
          val now = android.os.SystemClock.elapsedRealtime()
          if (now - work.lastLevelAt < 100) return
          work.lastLevelAt = now
          emitProgress(work, "listening", level = ((rmsdB.toDouble() + 2.0) / 12.0).coerceIn(0.0, 1.0))
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
          work.ending = true
          emitProgress(work, "processing")
        }
        override fun onPartialResults(partialResults: Bundle?) {
          if (work.ending) return
          val now = android.os.SystemClock.elapsedRealtime()
          if (now - work.lastPreviewAt < 140) return
          work.lastPreviewAt = now
          val preview = transcript(partialResults)
          if (preview.isNotEmpty()) emitProgress(work, "listening", preview)
        }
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
          val transcript = transcript(results)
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
            work.listening = true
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

  private fun offlineVoices(engine: TextToSpeech, tag: String): List<Voice> =
    engine.voices.orEmpty().filter { voice ->
      !voice.isNetworkConnectionRequired && voice.locale.toLanguageTag().equals(tag, ignoreCase = true) &&
        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty() &&
        voice.name.length in 1..160 && voice.name.none { it.isISOControl() }
    }.sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name }).distinctBy { it.name }.take(12)

  private fun listVoices(tag: String, id: Int, promise: Promise) {
    val activity = initialCheck(tag, promise) ?: return
    val work = begin(promise, activity, id, 8_000L)
    withEngine(work) { engine -> succeed(work, offlineVoices(engine, tag).map { it.name }) }
  }

  private fun withEngine(work: VoiceWork, block: (TextToSpeech) -> Unit) {
    try {
      work.synthesizer = TextToSpeech(work.activity.applicationContext) { status ->
        // Always post so the engine handle has been assigned, even on synchronous failure.
        main.post {
          if (active !== work) return@post
          val engine = work.synthesizer
          if (!inForeground(work.activity) || engine == null || status != TextToSpeech.SUCCESS) {
            fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud is unavailable on this phone.")
            return@post
          }
          try {
            block(engine)
          } catch (_: RuntimeException) {
            fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not start.")
          }
        }
      }
    } catch (_: RuntimeException) {
      fail(work, "VOICE_UNAVAILABLE", "Offline read-aloud could not start.")
    }
  }

  private fun startSpeaking(rawText: String, tag: String, rate: Double, voiceName: String?, id: Int, promise: Promise) {
    val activity = initialCheck(tag, promise) ?: return
    val text = rawText.trim()
    if (text.isEmpty() || text.length > 1500 || rate !in listOf(0.85, 1.0, 1.2) || (voiceName?.length ?: 0) > 160) {
      promise.reject("VOICE_TEXT", "Choose valid text and a supported offline speech rate.", null)
      return
    }
    val work = begin(promise, activity, id, 90_000L)
    if (!claimAudio(work, ArrowIslandSessions.Phase.SPEAKING)) return
    withEngine(work) { engine ->
      val voices = offlineVoices(engine, tag)
      val voice = if (voiceName == null) voices.firstOrNull() else voices.firstOrNull { it.name == voiceName }
      if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS
        || engine.voice?.name != voice.name || engine.voice?.isNetworkConnectionRequired != false ||
        engine.setSpeechRate(rate.toFloat()) != TextToSpeech.SUCCESS) {
        fail(work, "VOICE_NO_LANGUAGE", "Install the selected offline text-to-speech voice in Android, or read the reply.")
        return@withEngine
      }
      engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) { onMain { emitProgress(work, "speaking") } }
        // Some installed offline voices provide word timing; other engines supply
        // only onStart/onDone. Only whiteboard requests use negative IDs.
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
          if (work.id >= 0 || start < 0 || end <= start || end > text.length) return
          onMain {
            if (active === work && inForeground(work.activity)) {
              sendEvent("onVoiceProgress", bundleOfProgress(work.id, "speaking", null, null).apply {
                putInt("wordStart", start); putInt("wordEnd", end)
              })
            }
          }
        }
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
    }
  }
}
