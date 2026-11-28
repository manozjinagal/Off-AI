package com.offai.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

enum class Screen { Models, Chat, History }

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val isError: Boolean = false,
    /** A photo or PDF the user sent with this message, as text. */
    val attachment: Attachment? = null,
)

data class Transfer(val key: String, val label: String, val done: Long, val total: Long) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

class MainViewModel(app: Application) : AndroidViewModel(app), VoiceController.Listener {
    private val prefs = app.getSharedPreferences("offai", Context.MODE_PRIVATE)
    private val store = ModelStore(app)
    private val engine = ChatEngine(app)
    private val chats = ChatStore(app)
    private val voice = VoiceController(app, this)
    private val docs = DocReader(app)

    // Model work runs on one thread so loads, replies and resets never overlap.
    private val engineThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    // Chat saving runs on its own thread, in order.
    private val saveThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    var screen by mutableStateOf(Screen.Chat)
    var hfToken by mutableStateOf(prefs.getString("hf_token", "") ?: "")
        private set
    var forceCpu by mutableStateOf(prefs.getBoolean("force_cpu", false))
        private set

    var installed by mutableStateOf(store.installed().map { it.name })
        private set
    var transfer by mutableStateOf<Transfer?>(null)
        private set
    var notice by mutableStateOf<String?>(null)

    var activeModel by mutableStateOf<String?>(null)
        private set
    var backend by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    var generating by mutableStateOf(false)
        private set
    val messages = mutableStateListOf<ChatMessage>()

    // Chat history
    var chatId by mutableStateOf(newChatId())
        private set
    var chatList by mutableStateOf<List<ChatSummary>>(emptyList())
        private set

    // Voice
    var listening by mutableStateOf(false)
        private set
    var speaking by mutableStateOf(false)
        private set
    var voiceDraft by mutableStateOf("")
        private set
    var voiceNotice by mutableStateOf<String?>(null)
    var handsFree by mutableStateOf(prefs.getBoolean("hands_free", false))
        private set
    var readAloud by mutableStateOf(prefs.getBoolean("read_aloud", false))
        private set

    // Attachments (photo or PDF turned into text, waiting to be sent)
    var attachment by mutableStateOf<Attachment?>(null)
        private set
    var reading by mutableStateOf<String?>(null)
        private set
    var attachNotice by mutableStateOf<String?>(null)
    private var rawAttachment: Attachment? = null
    private var readJob: Job? = null

    private var transferJob: Job? = null
    private var genId = 0
    private var tokensUsed = 0
    private var sessionFresh = true
    private var lastTurnSpoken = false

    // Reading the reply aloud while it is being written
    private val speakBuffer = StringBuilder()
    private var inCode = false
    private var codeAnnounced = false

    init {
        refreshChatList()
        val last = prefs.getString("last_model", null)
        if (last != null && store.fileFor(last).exists()) {
            screen = Screen.Chat
            useModel(last)
        }
    }

    // ---------------------------------------------------------------- settings

    fun updateToken(value: String) {
        hfToken = value
        prefs.edit().putString("hf_token", value.trim()).apply()
    }

    fun updateForceCpu(value: Boolean) {
        forceCpu = value
        prefs.edit().putBoolean("force_cpu", value).apply()
        activeModel?.let { useModel(it) }
    }

    fun updateHandsFree(value: Boolean) {
        handsFree = value
        prefs.edit().putBoolean("hands_free", value).apply()
        if (value) voice.warmUp()
    }

    fun updateReadAloud(value: Boolean) {
        readAloud = value
        prefs.edit().putBoolean("read_aloud", value).apply()
        if (value) voice.warmUp() else if (!lastTurnSpoken) voice.stopSpeaking()
    }

    // ---------------------------------------------------------------- models

    fun partialBytes(model: CatalogModel) = store.partialBytes(model.fileName)

    fun download(model: CatalogModel) {
        if (transfer != null) return
        notice = null
        transfer = Transfer(model.fileName, model.name, store.partialBytes(model.fileName), model.sizeBytes)
        transferJob = viewModelScope.launch {
            try {
                store.download(model, hfToken) { done, total ->
                    withContext(Dispatchers.Main) { transfer = Transfer(model.fileName, model.name, done, total) }
                }
                refreshInstalled()
                notice = "${model.name} is ready. Tap Use to start chatting offline."
            } catch (e: CancellationException) {
                notice = "Download paused. Tap Resume to continue."
            } catch (e: FriendlyException) {
                notice = e.message
            } catch (e: Exception) {
                notice = "Download failed: ${e.message ?: e.javaClass.simpleName}. Check your internet and try again."
            } finally {
                transfer = null
                transferJob = null
            }
        }
    }

    fun importFile(uri: Uri) {
        if (transfer != null) return
        notice = null
        transfer = Transfer("import", "Importing file", 0, -1)
        transferJob = viewModelScope.launch {
            try {
                val file = store.import(uri) { done, total ->
                    withContext(Dispatchers.Main) { transfer = Transfer("import", "Importing file", done, total) }
                }
                refreshInstalled()
                notice = "Imported ${file.name}. Tap Use to start chatting."
            } catch (e: CancellationException) {
                notice = "Import cancelled."
            } catch (e: FriendlyException) {
                notice = e.message
            } catch (e: Exception) {
                notice = "Import failed: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                transfer = null
                transferJob = null
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    fun delete(fileName: String) {
        if (fileName == activeModel) {
            stop()
            activeModel = null
            prefs.edit().remove("last_model").apply()
            viewModelScope.launch(engineThread) { engine.close() }
        }
        store.delete(fileName)
        refreshInstalled()
    }

    fun useModel(fileName: String) {
        if (generating) return
        val file = store.fileFor(fileName)
        if (!file.exists()) {
            notice = "That model file is missing. Download it again."
            return
        }
        loading = true
        activeModel = fileName
        screen = Screen.Chat
        resetContext()
        val maxTokens = ModelCatalog.byFile(fileName)?.maxTokens ?: 1024
        viewModelScope.launch {
            try {
                withContext(engineThread) { engine.load(file, maxTokens, forceCpu) }
                backend = engine.backend
                prefs.edit().putString("last_model", fileName).apply()
                rawAttachment?.let { attachment = fitted(it) }
            } catch (e: Exception) {
                activeModel = null
                messages.add(ChatMessage(false, e.message ?: "Couldn't load the model.", isError = true))
            } finally {
                loading = false
            }
        }
    }

    // ---------------------------------------------------------------- chats

    fun newChat() {
        if (loading) return
        stop()
        messages.clear()
        chatId = newChatId()
        resetContext()
        viewModelScope.launch(engineThread) { engine.newSession() }
        screen = Screen.Chat
    }

    fun openChat(id: String) {
        if (loading) return
        stop()
        val saved = chats.load(id) ?: run {
            refreshChatList()
            return
        }
        removeAttachment()
        messages.clear()
        messages.addAll(saved.messages)
        chatId = saved.id
        resetContext()
        viewModelScope.launch(engineThread) { engine.newSession() }
        screen = Screen.Chat
    }

    fun deleteChat(id: String) {
        chats.delete(id)
        if (id == chatId) {
            stop()
            messages.clear()
            chatId = newChatId()
            resetContext()
            viewModelScope.launch(engineThread) { engine.newSession() }
        }
        refreshChatList()
    }

    fun refreshChatList() {
        viewModelScope.launch {
            chatList = withContext(saveThread) { chats.list() }
        }
    }

    private fun saveChat() {
        val id = chatId
        val model = activeModel
        val snapshot = messages.toList()
        viewModelScope.launch(saveThread) { chats.save(id, model, snapshot) }
    }

    private fun resetContext() {
        tokensUsed = 0
        sessionFresh = true
    }

    // ---------------------------------------------------------------- sending

    fun send(text: String, spoken: Boolean = false) {
        val raw = rawAttachment
        val userText = text.trim().ifEmpty {
            when (raw?.kind) {
                "photo" -> "What does this say? Give me a short summary."
                "pdf" -> "Summarise this document in a few points."
                else -> ""
            }
        }
        if (userText.isEmpty() || generating || loading || activeModel == null || reading != null) return
        val att = raw?.let { fitted(it) }
        rawAttachment = null
        attachment = null
        attachNotice = null

        val history = messages.filter { !it.isError && it.text.isNotBlank() }
        messages.add(ChatMessage(true, userText, attachment = att))
        messages.add(ChatMessage(false, ""))
        val replyIndex = messages.lastIndex
        generating = true
        lastTurnSpoken = spoken
        val speakIt = spoken || readAloud
        voice.beginReply()
        speakBuffer.clear()
        inCode = false
        codeAnnounced = false

        // Small models have a short memory. When it's nearly full, start a fresh session
        // and give it a short recap of the recent conversation instead.
        val maxTokens = engine.maxTokens
        val core = (att?.let { attachmentPrompt(it) } ?: "") + userText
        val needReset = !sessionFresh && tokensUsed + estimateTokens(core) + 600 > maxTokens
        val replay = needReset || (sessionFresh && history.isNotEmpty())
        val prompt = if (replay) buildRecap(history, maxTokens, withNewFile = att != null) + core else core
        if (replay) tokensUsed = 0
        tokensUsed += estimateTokens(prompt)
        sessionFresh = false
        saveChat()

        val gen = ++genId
        viewModelScope.launch(engineThread) {
            if (needReset) engine.newSession()
            engine.generate(
                prompt,
                onPartial = { piece ->
                    viewModelScope.launch(Dispatchers.Main) {
                        if (gen != genId || !generating || replyIndex >= messages.size) return@launch
                        val m = messages[replyIndex]
                        messages[replyIndex] = m.copy(text = m.text + piece)
                        if (speakIt) feedSpeech(piece, final = false)
                    }
                },
                onDone = { error ->
                    viewModelScope.launch(Dispatchers.Main) {
                        finishReply(gen, replyIndex, error, speakIt)
                    }
                },
            )
        }
    }

    private fun finishReply(gen: Int, replyIndex: Int, error: Throwable?, speakIt: Boolean) {
        if (gen != genId || !generating) return
        generating = false
        if (replyIndex >= messages.size) return
        if (error != null) {
            val msg = error.message.orEmpty()
            val friendly =
                if (msg.contains("token", ignoreCase = true) || msg.contains("context", ignoreCase = true))
                    "That was too long for the model's memory. Try a shorter message — earlier messages will be summarised."
                else "Something went wrong: ${msg.ifBlank { error.javaClass.simpleName }}"
            messages[replyIndex] = ChatMessage(false, friendly, isError = true)
            resetContext()
            voice.stopSpeaking()
            viewModelScope.launch(engineThread) { engine.newSession() }
        } else {
            val reply = messages[replyIndex].text
            if (reply.isBlank()) messages[replyIndex] = ChatMessage(false, "(no reply)", isError = true)
            tokensUsed += estimateTokens(reply)
            if (speakIt) {
                feedSpeech("", final = true)
                voice.endOfReply()
            }
        }
        saveChat()
        refreshChatList()
    }

    /** Stops whatever is happening: the reply being written and/or the voice. */
    fun stop() {
        if (listening) voice.cancelListening()
        voice.stopSpeaking()
        lastTurnSpoken = false
        if (!generating) return
        genId++ // ignore anything else from the stopped reply
        generating = false
        engine.cancel()
        val idx = messages.lastIndex
        if (idx >= 0 && !messages[idx].fromUser) {
            val m = messages[idx]
            messages[idx] = if (m.text.isBlank()) ChatMessage(false, "(stopped)", isError = true)
            else m.copy(text = m.text + " …")
            tokensUsed += estimateTokens(m.text)
        }
        saveChat()
        refreshChatList()
    }

    private fun estimateTokens(text: String) = DocReader.estimateTokens(text)

    private fun attachmentPrompt(a: Attachment): String {
        val what = if (a.kind == "photo") "a photo. This is the text read from it" else "a PDF document. This is its text"
        val cut = if (a.warning != null) " (only the first part, it was too long)" else ""
        return "I'm sharing $what$cut, from \"${a.name}\":\n\"\"\"\n${a.text}\n\"\"\"\n\n"
    }

    /**
     * A short recap for a fresh session. If a file was shared earlier (and no new one is
     * coming), its text is included again so follow-up questions still work.
     */
    private fun buildRecap(history: List<ChatMessage>, maxTokens: Int, withNewFile: Boolean): String {
        val oldFile = if (withNewFile) null else history.lastOrNull { it.attachment != null }?.attachment
        val fileText = oldFile?.let { DocReader.fit(it, maxTokens * 30 / 100, maxTokens, "").text }
        val share = when {
            withNewFile -> 0.15
            fileText != null -> 0.12
            else -> 0.4
        }
        val budget = (maxTokens * 3 * share).toInt()
        val parts = ArrayDeque<String>()
        var used = 0
        for (m in history.asReversed()) {
            val file = m.attachment?.let { "[shared \"${it.name}\"] " } ?: ""
            val line = (if (m.fromUser) "User: " else "Assistant: ") + file + m.text.take(1200)
            if (used + line.length > budget) break
            parts.addFirst(line)
            used += line.length
        }
        if (parts.isEmpty() && fileText == null) return ""
        val sb = StringBuilder()
        if (oldFile != null && fileText != null) {
            sb.append("Earlier I shared \"${oldFile.name}\". Its text:\n\"\"\"\n").append(fileText).append("\n\"\"\"\n\n")
        }
        if (parts.isNotEmpty()) sb.append("Here is our conversation so far, for context:\n").append(parts.joinToString("\n")).append("\n\n")
        sb.append("Continue the conversation. My new message is:\n")
        return sb.toString()
    }

    // ---------------------------------------------------------------- attachments

    private fun docTokenBudget() = engine.maxTokens * 55 / 100

    private fun fitted(a: Attachment) = DocReader.fit(
        a, docTokenBudget(), engine.maxTokens, activeModel?.let { ModelCatalog.displayName(it) } ?: "the model",
    )

    /** A place for the camera app to save a photo. */
    fun cameraUri(): Uri {
        val app = getApplication<Application>()
        val dir = File(app.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        dir.listFiles()?.forEach { it.delete() } // old photos, already read
        return FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    fun attachPhoto(uri: Uri) = read("Reading text in photo…") { docs.readPhoto(uri) }

    fun attachPdf(uri: Uri) = read("Opening PDF…") {
        docs.readPdf(uri, docTokenBudget()) { page, count ->
            viewModelScope.launch(Dispatchers.Main) { if (reading != null) reading = "Reading page $page of $count…" }
        }
    }

    private fun read(label: String, work: () -> Attachment) {
        if (reading != null) return
        attachNotice = null
        reading = label
        readJob = viewModelScope.launch {
            try {
                val a = withContext(Dispatchers.IO) { work() }
                rawAttachment = a
                attachment = fitted(a)
            } catch (e: CancellationException) {
                // cancelled by the user
            } catch (e: FriendlyException) {
                attachNotice = e.message
            } catch (e: Throwable) {
                attachNotice = "Couldn't read that: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                reading = null
                readJob = null
            }
        }
    }

    fun cancelReading() {
        readJob?.cancel()
        reading = null
    }

    fun removeAttachment() {
        rawAttachment = null
        attachment = null
        attachNotice = null
    }

    // ---------------------------------------------------------------- voice

    fun startListening() {
        if (generating || loading || activeModel == null) return
        voiceNotice = null
        voiceDraft = ""
        voice.startListening()
    }

    fun stopListening() = voice.stopListening()

    private fun feedSpeech(piece: String, final: Boolean) {
        speakBuffer.append(piece)
        while (true) {
            val nl = speakBuffer.indexOf("\n")
            if (nl < 0) break
            val line = speakBuffer.substring(0, nl)
            speakBuffer.delete(0, nl + 1)
            speakLine(line)
        }
        if (!inCode && !speakBuffer.trimStart().startsWith("`")) {
            val cut = lastSentenceEnd(speakBuffer)
            if (cut > 0) {
                voice.speak(cleanForSpeech(speakBuffer.substring(0, cut)))
                speakBuffer.delete(0, cut)
            }
        }
        if (final && speakBuffer.isNotEmpty()) {
            speakLine(speakBuffer.toString())
            speakBuffer.clear()
        }
    }

    private fun speakLine(line: String) {
        if (line.trim().startsWith("```")) {
            inCode = !inCode
            if (inCode && !codeAnnounced) {
                codeAnnounced = true
                voice.speak("I've put the code on screen.")
            }
            return
        }
        if (inCode) return
        voice.speak(cleanForSpeech(line))
    }

    private fun lastSentenceEnd(s: CharSequence): Int {
        var cut = -1
        for (i in 0 until s.length - 1) {
            if ((s[i] == '.' || s[i] == '!' || s[i] == '?') && s[i + 1] == ' ') cut = i + 1
        }
        return cut
    }

    override fun onListeningChanged(listening: Boolean) {
        this.listening = listening
        if (!listening && voiceDraft.isNotBlank() && !generating) {
            // keep the draft visible until the final result arrives
        }
    }

    override fun onPartialSpeech(text: String) {
        voiceDraft = text
    }

    override fun onFinalSpeech(text: String) {
        voiceDraft = ""
        if (text.isBlank()) {
            voiceNotice = "Didn't catch that. Tap the mic and try again."
            return
        }
        send(text, spoken = true)
    }

    override fun onVoiceError(message: String) {
        voiceDraft = ""
        voiceNotice = message
    }

    override fun onSpeakingChanged(speaking: Boolean) {
        this.speaking = speaking
    }

    override fun onAllSpeechDone() {
        // Hands-free: after reading the answer, listen for the next question.
        if (handsFree && lastTurnSpoken && !generating && !loading) startListening()
    }

    // ---------------------------------------------------------------- misc

    private fun refreshInstalled() {
        installed = store.installed().map { it.name }
    }

    private fun newChatId() = System.currentTimeMillis().toString()

    override fun onCleared() {
        voice.release()
        docs.close()
        engine.close()
        engineThread.close()
        saveThread.close()
    }
}
