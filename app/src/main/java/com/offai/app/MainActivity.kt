package com.offai.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) darkColorScheme(primary = Color(0xFF7FD1AE))
                else lightColorScheme(primary = Color(0xFF1F3A5F))
            ) {
                App()
            }
        }
    }
}

@Composable
fun App(vm: MainViewModel = viewModel()) {
    // Keep the screen awake while a big file is downloading so it isn't interrupted.
    val view = LocalView.current
    val busy = vm.transfer != null
    DisposableEffect(busy) {
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false }
    }

    when (vm.screen) {
        Screen.Models -> ModelsScreen(vm)
        Screen.Chat -> ChatScreen(vm)
        Screen.History -> HistoryScreen(vm)
    }
}

// ---------------------------------------------------------------- Models screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }
    BackHandler(enabled = vm.activeModel != null) { vm.screen = Screen.Chat }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Off-AI · Models") },
                actions = {
                    if (vm.activeModel != null) TextButton(onClick = { vm.screen = Screen.Chat }) { Text("Chat") }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Download a model once, then chat with it with no internet. " +
                        "Everything stays on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            vm.notice?.let { msg ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(msg, Modifier.weight(1f))
                            TextButton(onClick = { vm.notice = null }) { Text("OK") }
                        }
                    }
                }
            }

            vm.transfer?.let { t ->
                item {
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Text("${t.label}…", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            if (t.total > 0) LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (t.total > 0) "${t.done.pretty()} of ${t.total.pretty()} · keep the app open"
                                else "${t.done.pretty()} · keep the app open",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = vm::cancelTransfer) { Text(if (t.key == "import") "Cancel" else "Pause") }
                        }
                    }
                }
            }

            if (vm.installed.isNotEmpty()) {
                item { SectionTitle("On this phone") }
                items(vm.installed, key = { "inst-$it" }) { name ->
                    InstalledRow(
                        name = ModelCatalog.displayName(name),
                        active = name == vm.activeModel,
                        onUse = { if (name == vm.activeModel) vm.screen = Screen.Chat else vm.useModel(name) },
                        onDelete = { vm.delete(name) },
                    )
                }
            }

            item { SectionTitle("Download") }
            items(ModelCatalog.models, key = { it.id }) { m ->
                val isInstalled = m.fileName in vm.installed
                val partial = remember(vm.transfer, vm.installed) { vm.partialBytes(m) }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(m.sizeBytes.pretty(), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(m.description, style = MaterialTheme.typography.bodyMedium)
                        if (m.gated) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Needs a free Hugging Face token, and you must accept the licence on the model page first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                isInstalled -> Button(onClick = {
                                    if (m.fileName == vm.activeModel) vm.screen = Screen.Chat else vm.useModel(m.fileName)
                                }) { Text("Use") }
                                else -> Button(
                                    onClick = { vm.download(m) },
                                    enabled = vm.transfer == null,
                                ) { Text(if (partial > 0) "Resume (${partial.pretty()})" else "Download") }
                            }
                            if (m.gated) OutlinedButton(onClick = { open(m.pageUrl) }) { Text("Accept licence") }
                        }
                    }
                }
            }

            item { SectionTitle("Hugging Face token") }
            item { TokenCard(vm.hfToken, vm::updateToken) { open("https://huggingface.co/settings/tokens") } }

            item { SectionTitle("Other") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Already have a .task model file on your phone?", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { picker.launch(arrayOf("*/*")) },
                            enabled = vm.transfer == null,
                        ) { Text("Import model file") }
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Use CPU only", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Turn on if a model crashes or gives garbled answers. Slower, but safest.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = vm.forceCpu, onCheckedChange = vm::updateForceCpu)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun InstalledRow(name: String, active: Boolean, onUse: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, fontWeight = FontWeight.SemiBold)
                if (active) Text("In use", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (confirm) {
                TextButton(onClick = { confirm = false; onDelete() }) { Text("Really delete?") }
                TextButton(onClick = { confirm = false }) { Text("No") }
            } else {
                TextButton(onClick = { confirm = true }) { Text("Delete") }
                Button(onClick = onUse) { Text(if (active) "Open" else "Use") }
            }
        }
    }
}

@Composable
private fun TokenCard(token: String, onChange: (String) -> Unit, onOpenTokens: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(token) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(
                "Only needed for Gemma models. Create a free \"Read\" token on Hugging Face and paste it here. " +
                    "It's stored only on this phone.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; onChange(it) },
                label = { Text("hf_…") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onOpenTokens) { Text("Get a token") }
        }
    }
}

// ---------------------------------------------------------------- Chat screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: MainViewModel) {
    val context = LocalContext.current
    BackHandler { vm.screen = Screen.Models }
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val lastLength = vm.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(vm.messages.size, lastLength) {
        if (vm.messages.isNotEmpty()) listState.scrollToItem(vm.messages.lastIndex)
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startListening() else vm.voiceNotice = "Microphone permission is needed for voice."
    }
    fun onMic() {
        when {
            vm.listening -> vm.stopListening()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> vm.startListening()
            else -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Off-AI")
                        Text(
                            when {
                                vm.activeModel == null -> "No model loaded"
                                vm.loading -> "Loading ${ModelCatalog.displayName(vm.activeModel!!)}…"
                                else -> "${ModelCatalog.displayName(vm.activeModel!!)} · offline · ${vm.backend}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = vm::newChat, enabled = !vm.loading) { Text("New") }
                    TextButton(onClick = { vm.refreshChatList(); vm.screen = Screen.History }) { Text("Chats") }
                    TextButton(onClick = { vm.screen = Screen.Models }) { Text("Models") }
                },
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner).imePadding()
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    vm.loading -> Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Loading model into memory…")
                    }
                    vm.messages.isEmpty() -> Text(
                        if (vm.activeModel == null) "Pick a model on the Models screen to start."
                        else "Type, or tap 🎤 and talk. It all works in airplane mode.",
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(vm.messages) { index, m ->
                            val thinking = vm.generating && index == vm.messages.lastIndex && m.text.isEmpty()
                            Bubble(m, thinking)
                        }
                    }
                }
            }

            VoiceBar(vm)

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { onMic() },
                    enabled = vm.activeModel != null && !vm.loading && !vm.generating,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(52.dp),
                ) { Text(if (vm.listening) "■" else "🎤", fontSize = 20.sp) }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = if (vm.listening) vm.voiceDraft else input,
                    onValueChange = { if (!vm.listening) input = it },
                    placeholder = { Text(if (vm.listening) "Listening…" else "Message") },
                    modifier = Modifier.weight(1f),
                    maxLines = 5,
                    readOnly = vm.listening,
                )
                Spacer(Modifier.width(8.dp))
                if (vm.generating || vm.speaking) {
                    Button(
                        onClick = vm::stop,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text("Stop") }
                } else {
                    Button(
                        onClick = { vm.send(input); input = "" },
                        enabled = input.isNotBlank() && !vm.loading && vm.activeModel != null && !vm.listening,
                    ) { Text("Send") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceBar(vm: MainViewModel) {
    val status = when {
        vm.listening -> "Listening… tap ■ when you're done"
        vm.speaking -> "Speaking…"
        else -> vm.voiceNotice
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (status != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (vm.listening || vm.speaking) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (!vm.listening && !vm.speaking) {
                    TextButton(onClick = { vm.voiceNotice = null }) { Text("OK", fontSize = 12.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = vm.readAloud,
                onClick = { vm.updateReadAloud(!vm.readAloud) },
                label = { Text("Read replies aloud") },
            )
            FilterChip(
                selected = vm.handsFree,
                onClick = { vm.updateHandsFree(!vm.handsFree) },
                label = { Text("Hands-free") },
            )
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, thinking: Boolean) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        m.isError -> colors.errorContainer
        m.fromUser -> colors.primary
        else -> colors.surfaceVariant
    }
    val fg = when {
        m.isError -> colors.onErrorContainer
        m.fromUser -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start,
    ) {
        Box(
            Modifier
                .widthIn(max = if (m.fromUser) 300.dp else 360.dp)
                .background(bg, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            SelectionContainer {
                when {
                    thinking -> Text("Thinking…", color = fg)
                    m.fromUser || m.isError -> Text(m.text, color = fg)
                    else -> MarkdownText(m.text, fg)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Chat history screen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: MainViewModel) {
    BackHandler { vm.screen = Screen.Chat }
    val dateFormat = remember { SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chats") },
                actions = {
                    TextButton(onClick = vm::newChat) { Text("New chat") }
                    TextButton(onClick = { vm.screen = Screen.Chat }) { Text("Back") }
                },
            )
        },
    ) { inner ->
        if (vm.chatList.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                Text("No saved chats yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(inner),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(vm.chatList, key = { it.id }) { c ->
                    var confirm by remember { mutableStateOf(false) }
                    Card(
                        onClick = { vm.openChat(c.id) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (c.id == vm.chatId) CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        ) else CardDefaults.cardColors(),
                    ) {
                        Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(c.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                Text(
                                    listOfNotNull(
                                        c.model?.let { ModelCatalog.displayName(it) },
                                        dateFormat.format(Date(c.updated)),
                                        "${c.count} messages",
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (confirm) {
                                TextButton(onClick = { confirm = false; vm.deleteChat(c.id) }) { Text("Delete?") }
                                TextButton(onClick = { confirm = false }) { Text("No") }
                            } else {
                                TextButton(onClick = { confirm = true }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Long.pretty(): String = when {
    this >= 1_000_000_000L -> String.format("%.2f GB", this / 1e9)
    this >= 1_000_000L -> String.format("%.0f MB", this / 1e6)
    else -> String.format("%.0f KB", this / 1e3)
}
