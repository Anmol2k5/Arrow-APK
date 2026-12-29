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
import android.view.ViewTreeObserver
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
    var ready = false
    var focusFence: VoiceFocusFence? = null
    var focusObserver: ViewTreeObserver? = null
    var focusListener: ViewTreeObserver.OnWindowFocusChangeListener? = null
    var ending = false
    var lastPreviewAt = 0L
    var lastLevelAt = 0L
    var recognizer: SpeechRecognizer? = null
    var synthesizer: TextToSpeech? = null
    var timeout: Runnable? = null
    var island: ArrowIslandSessions.Lease? = null
    var audioClaim = false
    var sceneTurn = false
    var privateNote = false
    var phoneGoal = false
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

    // Only the foreground goal composer holding this random owner can import approved text.
    // Its public speech remains a draft: no app selection, provider request or action is implied.
    AsyncFunction("openRealtimeGoal") {
      val a=appContext.currentActivity ?: error("Open Arrow first.")
      check(Build.VERSION.SDK_INT>=33 && inForeground(a) && active==null) { "Stop other voice input first." }
      val id=java.util.UUID.randomUUID().toString().replace("-","")
      ReviewedVoiceGoal.LOCAL.open(id,ArrowIslandSessions.stopEpoch(),android.os.SystemClock.elapsedRealtime())
      try { a.startActivity(Intent(a,RealtimeVoiceActivity::class.java).putExtra("draftOwner",id)) }
      catch(e:RuntimeException){ReviewedVoiceGoal.LOCAL.drop(id);throw e}
      main.postDelayed({ReviewedVoiceGoal.LOCAL.drop(id)},ReviewedVoiceGoal.OWNER_MS)
      id
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("takeRealtimeGoal") { id:String ->
      val a=appContext.currentActivity
      if(a==null || !inForeground(a)) null
      else ReviewedVoiceGoal.LOCAL.take(id,ArrowIslandSessions.stopEpoch(),android.os.SystemClock.elapsedRealtime())
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("discardRealtimeGoal") { id:String -> ReviewedVoiceGoal.LOCAL.drop(id) }.runOnQueue(Queues.MAIN)

    AsyncFunction("dictate") { locale: String, id: Int, promise: Promise ->
      startDictation(locale, id, promise)
    }.runOnQueue(Queues.MAIN)

    // Reuses the bounded device-only lane, never a global/network speech recognizer.
    AsyncFunction("dictatePhoneGoal") { id: Int, promise: Promise ->
      val a=appContext.currentActivity
      if(a==null||id !in 2_000_000_001..2_010_000_000||active!=null||!noteWakeIdle()){
        promise.reject("VOICE_BUSY","Finish other voice input first.",null)
      }else{
        val prefs=BuddyPreferences(a)
        val language=if(prefs.language().startsWith("hi")) "hi-IN" else "en-IN"
        startDictation(language,id,promise,silenceMs=1600,privateNote=true,phoneGoal=true)
      }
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

    // A private organizer note never takes the mic from another Arrow surface,
    // starts a network recognizer, or publishes partial note text on the event bus.
    AsyncFunction("dictateOrganizerNote") { locale: String, id: Int, promise: Promise ->
      if (id !in 2_110_000_001..2_111_000_000 || active != null || !noteWakeIdle()) {
        promise.reject("VOICE_BUSY", "Stop other Arrow voice sessions first.", null)
      } else startDictation(locale, id, promise, silenceMs = 1600, privateNote = true)
    }.runOnQueue(Queues.MAIN)
    AsyncFunction("stopOrganizerNote") { id: Int ->
      val work = active
      if (work != null && work.privateNote && work.id == id) cancelActive()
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

  private fun begin(promise: Promise, activity: Activity, id: Int, timeoutMs: Long): VoiceWork? {
    cancelActive()
    val work = VoiceWork(promise, activity, id)
    active = work
    try {
      // Do not let a temporary dialog/shade blur be forgotten merely because
      // focus has returned by the time Android delivers a recognition result.
      val observer = activity.window.decorView.viewTreeObserver
      check(observer.isAlive && inForeground(activity))
      val fence = VoiceFocusFence { fail(work, "VOICE_CANCELED", "Local voice stopped when Arrow lost focus.") }
      val listener = ViewTreeObserver.OnWindowFocusChangeListener { focused -> fence.changed(focused) }
      work.focusFence = fence
      work.focusObserver = observer
      work.focusListener = listener
      observer.addOnWindowFocusChangeListener(listener)
      check(inForeground(activity))
      work.timeout = Runnable {
        fail(work, "VOICE_TIMEOUT", "Local voice timed out. You can try again or use text.")
      }.also { main.postDelayed(it, timeoutMs) }
      return work
    } catch (_: RuntimeException) {
      fail(work, "VOICE_CANCELED", "Open Arrow again to use local voice.")
      return null
    }
  }

  private fun cleanup(work: VoiceWork): Boolean {
    if (active !== work) return false
    active = null
    work.timeout?.let(main::removeCallbacks)
    work.timeout = null
    work.focusFence?.close()
    work.focusFence = null
    val observer = work.focusObserver
    val listener = work.focusListener
    work.focusObserver = null
    work.focusListener = null
    if (observer != null && observer.isAlive && listener != null) {
      runCatching { observer.removeOnWindowFocusChangeListener(listener) }
    }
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
    sendEvent("onVoiceProgress", bundleOfProgress(work.id, phase, if (work.privateNote) null else preview, level))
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

  // A stopped wake service may retain its paused/error diagnostic until the next
  // explicit start; these terminal labels are not microphone ownership.
  private fun noteWakeIdle(): Boolean =
    WakeService.state() in setOf("off", "paused", "error") && !WakeService.buddyActive()

  private fun noteAudioAvailable(activity: Activity): Boolean = runCatching {
    noteWakeIdle() && !WakeService.muted(activity) &&
      activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
      activity.getSystemService(android.media.AudioManager::class.java)?.mode == android.media.AudioManager.MODE_NORMAL
  }.getOrDefault(false)

  private fun startDictation(tag: String, id: Int, promise: Promise, silenceMs: Int? = null, sceneTurn: Boolean = false, privateNote: Boolean = false, phoneGoal: Boolean = false) {
    val activity = initialCheck(tag, promise) ?: return
    if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      promise.reject("VOICE_MIC_PERMISSION", "Allow microphone access for dictation, or type your message.", null)
      return
    }
    if (privateNote && !noteAudioAvailable(activity)) {
      promise.reject("VOICE_BUSY", "Microphone unavailable. Type the note or try again after your call.", null)
      return
    }
    if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
      promise.reject("VOICE_NO_ENGINE", "This phone does not offer on-device dictation. Type your message instead.", null)
      return
    }
    val work = begin(promise, activity, id, 22_000L) ?: return
    work.sceneTurn = sceneTurn
    work.privateNote = privateNote
    work.phoneGoal = phoneGoal
    if (!claimAudio(work, ArrowIslandSessions.Phase.LISTENING)) return
    val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
      if(phoneGoal)BuddyPreferences(activity).configure(this,true)
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !privateNote)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
      silenceMs?.let { putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, it.toLong()) }
    }
    try {
      val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity.applicationContext)
      work.recognizer = recognizer
      recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
          if (active !== work || !inForeground(activity) || !work.listening || work.ending) return
          work.ready = true
          emitProgress(work, "listening")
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
          if (work.privateNote || work.ending) return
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
          if (active !== work) return
          if (work.privateNote && (!work.listening || !work.ready || !noteAudioAvailable(activity))) {
            fail(work, "VOICE_UNAVAILABLE", if(work.phoneGoal) "Microphone did not become ready. No goal added." else "Microphone did not become ready. No note added.")
            return
          }
          val transcript = transcript(results)
          if(work.phoneGoal && !ReviewedVoiceGoal.safe(transcript)){
            fail(work,"VOICE_UNSAFE","Use a short non-private goal, or type instead.");return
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
          if (work.privateNote && !noteAudioAvailable(activity)) {
            fail(work, "VOICE_BUSY", if(work.phoneGoal) "Microphone unavailable. No goal added." else "Microphone unavailable. No note added.")
            return
          }
          val requestedTag=request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE) ?: tag
          val installed = recognitionSupport.installedOnDeviceLanguages.any {
            Locale.forLanguageTag(it.replace('_', '-')).toLanguageTag().equals(requestedTag, ignoreCase = true)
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
    val work = begin(promise, activity, id, 8_000L) ?: return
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
    val work = begin(promise, activity, id, 90_000L) ?: return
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
