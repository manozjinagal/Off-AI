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
import java.util.concurrent.Executors

enum class Screen { Models, Chat }

data class ChatMessage(val fromUser: Boolean, val text: String, val isError: Boolean = false)

data class Transfer(val key: String, val label: String, val done: Long, val total: Long) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("offai", Context.MODE_PRIVATE)
    private val store = ModelStore(app)
    private val engine = ChatEngine(app)

    // All model loading and closing happens on one thread so they never overlap.
    private val engineThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    var screen by mutableStateOf(Screen.Models)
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

    private var transferJob: Job? = null

    init {
        val last = prefs.getString("last_model", null)
        if (last != null && store.fileFor(last).exists()) {
            screen = Screen.Chat
            useModel(last)
        }
    }

    fun updateToken(value: String) {
        hfToken = value
        prefs.edit().putString("hf_token", value.trim()).apply()
    }

    fun updateForceCpu(value: Boolean) {
        forceCpu = value
        prefs.edit().putBoolean("force_cpu", value).apply()
        activeModel?.let { useModel(it) }
    }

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
                notice = "Download paused. Tap Download to resume."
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
            activeModel = null
            messages.clear()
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
        messages.clear()
        screen = Screen.Chat
        val maxTokens = ModelCatalog.byFile(fileName)?.maxTokens ?: 1024
        viewModelScope.launch {
            try {
                withContext(engineThread) { engine.load(file, maxTokens, forceCpu) }
                backend = engine.backend
                prefs.edit().putString("last_model", fileName).apply()
            } catch (e: Exception) {
                activeModel = null
                messages.add(ChatMessage(false, e.message ?: "Couldn't load the model.", isError = true))
            } finally {
                loading = false
            }
        }
    }

    fun newChat() {
        if (generating || loading) return
        messages.clear()
        viewModelScope.launch(engineThread) { engine.newSession() }
    }

    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || generating || loading || activeModel == null) return
        messages.add(ChatMessage(true, prompt))
        messages.add(ChatMessage(false, ""))
        val replyIndex = messages.lastIndex
        generating = true
        var finished = false

        viewModelScope.launch(engineThread) {
            engine.generate(
                prompt,
                onPartial = { piece ->
                    viewModelScope.launch(Dispatchers.Main) {
                        if (replyIndex < messages.size) {
                            val m = messages[replyIndex]
                            messages[replyIndex] = m.copy(text = m.text + piece)
                        }
                    }
                },
                onDone = { error ->
                    viewModelScope.launch(Dispatchers.Main) {
                        if (finished) return@launch
                        finished = true
                        generating = false
                        if (error != null) {
                            val msg = error.message.orEmpty()
                            val friendly =
                                if (msg.contains("token", ignoreCase = true) || msg.contains("context", ignoreCase = true))
                                    "This chat got too long for the model's memory. Starting a new chat."
                                else "Something went wrong: ${msg.ifBlank { error.javaClass.simpleName }}. Starting a new chat."
                            if (replyIndex < messages.size) {
                                messages[replyIndex] = ChatMessage(false, friendly, isError = true)
                            }
                            launch(engineThread) { engine.newSession() }
                        } else if (replyIndex < messages.size && messages[replyIndex].text.isBlank()) {
                            messages[replyIndex] = ChatMessage(false, "(no reply)", isError = true)
                        }
                    }
                },
            )
        }
    }

    private fun refreshInstalled() {
        installed = store.installed().map { it.name }
    }

    override fun onCleared() {
        engine.close()
        engineThread.close()
    }
}
