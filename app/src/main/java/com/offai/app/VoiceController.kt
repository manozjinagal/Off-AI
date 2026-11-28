package com.offai.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Voice in and out using the phone's own on-device engines:
 * Android speech recognition (offline when available) and Android text-to-speech.
 * All methods must be called on the main thread; listener callbacks arrive on the main thread.
 */
class VoiceController(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onListeningChanged(listening: Boolean)
        fun onPartialSpeech(text: String)
        fun onFinalSpeech(text: String)
        fun onVoiceError(message: String)
        fun onSpeakingChanged(speaking: Boolean)
        /** Everything queued for the current reply has been spoken. */
        fun onAllSpeechDone()
    }

    private val main = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- listening

    private var recognizer: SpeechRecognizer? = null
    private var usingOnDevice = false
    private var preferStandard = false
    private var lastIntent: Intent? = null

    fun startListening() {
        stopSpeaking()
        val r = recognizer ?: createRecognizer()
        if (r == null) {
            listener.onVoiceError("Speech recognition isn't available on this phone.")
            return
        }
        recognizer = r
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        }
        lastIntent = intent
        try {
            r.startListening(intent)
            listener.onListeningChanged(true)
        } catch (t: Throwable) {
            listener.onListeningChanged(false)
            listener.onVoiceError("Couldn't start the microphone: ${t.message}")
        }
    }

    /** Stop recording; whatever was heard so far is still turned into text. */
    fun stopListening() {
        recognizer?.stopListening()
    }

    fun cancelListening() {
        recognizer?.cancel()
        listener.onListeningChanged(false)
    }

    private fun createRecognizer(): SpeechRecognizer? {
        val r = when {
            !preferStandard && Build.VERSION.SDK_INT >= 31 &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> {
                usingOnDevice = true
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            }
            SpeechRecognizer.isRecognitionAvailable(context) -> {
                usingOnDevice = false
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            else -> return null
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) listener.onPartialSpeech(text)
            }

            override fun onResults(results: Bundle?) {
                listener.onListeningChanged(false)
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                listener.onFinalSpeech(text)
            }

            override fun onError(error: Int) {
                listener.onListeningChanged(false)
                handleError(error)
            }
        })
        return r
    }

    private fun handleError(error: Int) {
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                listener.onVoiceError("Didn't catch that. Tap the mic and try again.")
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                listener.onVoiceError("Microphone permission is needed for voice.")
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                listener.onVoiceError("The speech engine is busy. Try again in a moment.")
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                val intent = lastIntent
                if (usingOnDevice && Build.VERSION.SDK_INT >= 33 && intent != null) {
                    try { recognizer?.triggerModelDownload(intent) } catch (_: Throwable) {}
                }
                switchToStandardRecognizer()
                listener.onVoiceError(
                    "The offline speech pack for your language isn't on the phone yet. " +
                        "It's being downloaded; tap the mic again in a minute."
                )
            }
            else -> {
                if (usingOnDevice) switchToStandardRecognizer()
                listener.onVoiceError("Voice input stopped (error $error). Tap the mic to try again.")
            }
        }
    }

    private fun switchToStandardRecognizer() {
        preferStandard = true
        recognizer?.destroy()
        recognizer = null
    }

    // ---------------------------------------------------------------- speaking

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val waiting = mutableListOf<String>()
    private var outstanding = 0
    private var replyEnded = false
    private var epoch = 0
    private var counter = 0

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) = finished(utteranceId)
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = finished(utteranceId)
        override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId)
    }

    private fun finished(id: String?) {
        main.post {
            if (id == null || !id.startsWith("e$epoch-")) return@post
            if (outstanding > 0) outstanding--
            if (outstanding == 0) {
                listener.onSpeakingChanged(false)
                if (replyEnded) {
                    replyEnded = false
                    listener.onAllSpeechDone()
                }
            }
        }
    }

    /** Start the speech engine early so the first reply doesn't wait for it. */
    fun warmUp() = ensureTts()

    private fun ensureTts() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            main.post {
                ttsReady = status == TextToSpeech.SUCCESS
                val engine = tts
                if (ttsReady && engine != null) {
                    val result = engine.setLanguage(Locale.getDefault())
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.setLanguage(Locale.US)
                    }
                    engine.setOnUtteranceProgressListener(progress)
                    val queued = waiting.toList()
                    waiting.clear()
                    queued.forEach { enqueue(it) }
                    if (queued.isEmpty() && replyEnded) {
                        replyEnded = false
                        listener.onAllSpeechDone()
                    }
                } else {
                    waiting.clear()
                    listener.onVoiceError("Text-to-speech isn't available on this phone.")
                }
            }
        }
    }

    /** Starts a new reply: anything still being spoken is stopped. */
    fun beginReply() {
        stopSpeaking()
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        ensureTts()
        if (!ttsReady) waiting.add(text) else enqueue(text)
    }

    private fun enqueue(text: String) {
        outstanding++
        listener.onSpeakingChanged(true)
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "e$epoch-${counter++}")
    }

    /** No more text is coming for this reply. */
    fun endOfReply() {
        replyEnded = true
        if (outstanding == 0 && waiting.isEmpty() && ttsReady) {
            replyEnded = false
            listener.onSpeakingChanged(false)
            listener.onAllSpeechDone()
        }
    }

    fun stopSpeaking() {
        epoch++
        waiting.clear()
        outstanding = 0
        replyEnded = false
        tts?.stop()
        listener.onSpeakingChanged(false)
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
        tts?.shutdown()
        tts = null
    }
}
