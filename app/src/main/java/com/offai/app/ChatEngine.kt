package com.offai.app

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.util.concurrent.Executor

/**
 * Runs a model fully on the phone with Google's MediaPipe LLM engine.
 * No network is used here: everything happens on-device.
 */
class ChatEngine(private val context: Context) {
    private var llm: LlmInference? = null
    private var session: LlmInferenceSession? = null

    var loadedFile: String? = null
        private set
    var backend: String = ""
        private set
    var maxTokens: Int = 1024
        private set

    /** True from the moment a reply starts until the engine has fully finished it. */
    val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Loads a model. Slow (a few seconds), so call it off the main thread. */
    fun load(file: File, maxTokens: Int, forceCpu: Boolean) {
        close()
        val backends =
            if (forceCpu) listOf(LlmInference.Backend.CPU)
            else listOf(LlmInference.Backend.GPU, LlmInference.Backend.CPU)
        var lastError: Throwable? = null
        for (b in backends) {
            try {
                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(file.absolutePath)
                    .setMaxTokens(maxTokens)
                    .setPreferredBackend(b)
                    .build()
                llm = LlmInference.createFromOptions(context, options)
                backend = b.name
                break
            } catch (t: Throwable) {
                lastError = t
            }
        }
        if (llm == null) {
            throw FriendlyException("Couldn't load this model: ${lastError?.message ?: "unknown error"}")
        }
        loadedFile = file.name
        this.maxTokens = maxTokens
        newSession()
    }

    /** Starts a fresh conversation (the model forgets earlier messages). */
    fun newSession() {
        session?.close()
        session = null
        val engine = llm ?: return
        val options = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTopK(40)
            .setTopP(0.95f)
            .setTemperature(0.8f)
            .build()
        session = LlmInferenceSession.createFromOptions(engine, options)
    }

    /**
     * Sends a message. [onPartial] receives each new piece of the reply as it is written,
     * [onDone] is called once at the end (with an error if something went wrong).
     * Callbacks arrive on a background thread.
     */
    fun generate(prompt: String, onPartial: (String) -> Unit, onDone: (Throwable?) -> Unit) {
        val s = session ?: return onDone(FriendlyException("No model loaded."))
        // Wait (briefly) if a stopped reply is still winding down inside the engine.
        var waited = 0
        while (busy.get() && waited < 5000) {
            Thread.sleep(50)
            waited += 50
        }
        try {
            busy.set(true)
            s.addQueryChunk(prompt)
            val future = s.generateResponseAsync { partial, done ->
                if (partial.isNotEmpty()) onPartial(partial)
                if (done) {
                    busy.set(false)
                    onDone(null)
                }
            }
            future.addListener(Runnable {
                try {
                    future.get()
                } catch (t: Throwable) {
                    busy.set(false)
                    onDone(t.cause ?: t)
                }
            }, Executor { it.run() })
        } catch (t: Throwable) {
            busy.set(false)
            onDone(t)
        }
    }

    /** Asks the engine to stop the reply it is writing. */
    fun cancel() {
        try { session?.cancelGenerateResponseAsync() } catch (_: Throwable) {}
    }

    fun close() {
        try { session?.close() } catch (_: Throwable) {}
        try { llm?.close() } catch (_: Throwable) {}
        session = null
        llm = null
        loadedFile = null
        backend = ""
    }
}
