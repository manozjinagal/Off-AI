package com.offai.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    val listState = rememberLazyListState()
    val lastLength = vm.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(vm.messages.size, lastLength) {
        if (vm.messages.isNotEmpty()) listState.scrollToItem(vm.messages.lastIndex)
    }

    // --- voice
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

    // --- attachments
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraTarget
        if (ok && uri != null) vm.attachPhoto(uri)
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.attachPhoto(uri)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.attachPdf(uri)
    }
    fun takePhoto() {
        try {
            val uri = vm.cameraUri()
            cameraTarget = uri
            camera.launch(uri)
        } catch (e: Exception) {
            vm.attachNotice = "Couldn't open the camera: ${e.message}"
        }
    }
    fun choosePhoto() = photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun choosePdf() = pdfPicker.launch(arrayOf("application/pdf"))

    val ready = vm.activeModel != null && !vm.loading

    Column(
        Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding().imePadding()
    ) {
        NavBar(
            left = {
                CircleIcon(Glyphs.chats, { vm.refreshChatList(); vm.screen = Screen.History }, description = "Chats")
            },
            right = {
                CircleIcon(
                    if (vm.readAloud) Glyphs.speaker else Glyphs.speakerOff,
                    { vm.updateReadAloud(!vm.readAloud) },
                    tint = if (vm.readAloud) colors.blue else colors.secondary,
                    description = "Read replies aloud",
                )
                CircleIcon(Glyphs.compose, vm::newChat, enabled = !vm.loading, description = "New chat")
            },
        ) {
            // Tap the title to change model or settings.
            Column(
                Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.screen = Screen.Models }.padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Off-AI", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val sub = when {
                        vm.activeModel == null -> "Choose a model"
                        vm.loading -> "Loading…"
                        else -> ModelCatalog.displayName(vm.activeModel!!)
                    }
                    Text(sub, fontSize = 12.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Glyphs.chevronDown, null, tint = colors.secondary, modifier = Modifier.size(14.dp))
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                vm.loading -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = colors.secondary, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Loading model…", color = colors.secondary)
                }
                vm.messages.isEmpty() -> EmptyChat(
                    hasModel = vm.activeModel != null,
                    onPickModel = { vm.screen = Screen.Models },
                    onPhoto = ::takePhoto,
                    onPdf = ::choosePdf,
                    onMic = ::onMic,
                )
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(vm.messages) { index, m ->
                        val prev = vm.messages.getOrNull(index - 1)
                        val gap = if (prev == null) 0.dp else if (prev.fromUser == m.fromUser) 4.dp else 14.dp
                        Spacer(Modifier.height(gap))
                        val isLast = index == vm.messages.lastIndex
                        val thinking = vm.generating && isLast && m.text.isEmpty()
                        val writing = vm.generating && isLast
                        MessageItem(m, thinking, writing, onOpen = { viewing = it })
                    }
                }
            }
        }

        // --- what's above the input: reading progress, attachment, notices, listening
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            vm.reading?.let { label ->
                StatusCard {
                    CircularProgressIndicator(color = colors.blue, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("Cancel", color = colors.blue, fontSize = 14.sp, modifier = Modifier.clickable { vm.cancelReading() }.padding(6.dp))
                }
            }
            vm.attachment?.let { a ->
                PendingAttachment(a, onOpen = { viewing = a }, onRemove = vm::removeAttachment)
            }
            val note = vm.attachNotice ?: vm.voiceNotice
            if (note != null && !vm.listening) {
                StatusCard {
                    Text(note, fontSize = 14.sp, color = colors.secondary, modifier = Modifier.weight(1f))
                    CircleIcon(Glyphs.close, { vm.attachNotice = null; vm.voiceNotice = null }, tint = colors.secondary, size = 28.dp, iconSize = 16.dp)
                }
            }
            AnimatedVisibility(vm.listening) {
                StatusCard {
                    PulseDot()
                    Spacer(Modifier.width(10.dp))
                    Text(
                        vm.voiceDraft.ifBlank { "Listening…" },
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                        color = if (vm.voiceDraft.isBlank()) colors.secondary else colors.label,
                    )
                    Text("Done", color = colors.blue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clickable { vm.stopListening() }.padding(6.dp))
                }
            }
            if (vm.speaking && !vm.generating) {
                Text("Speaking…  tap ■ to stop", fontSize = 12.sp, color = colors.secondary, modifier = Modifier.padding(start = 8.dp))
            }
        }

        InputBar(
            text = input,
            onText = { input = it },
            ready = ready,
            busy = vm.generating || vm.speaking,
            listening = vm.listening,
            canSend = ready && vm.reading == null && !vm.listening && (input.isNotBlank() || vm.attachment != null),
            onSend = { vm.send(input); input = "" },
            onStop = vm::stop,
            onMic = ::onMic,
            onCamera = ::takePhoto,
            onPhoto = ::choosePhoto,
            onPdf = ::choosePdf,
            attachEnabled = ready && vm.reading == null,
        )
    }

    viewing?.let { a ->
        ModalBottomSheet(onDismissRequest = { viewing = null }, containerColor = colors.card) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text(a.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    a.info + if (a.memoryPercent > 0) " · uses ~${a.memoryPercent}% of memory" else "",
                    fontSize = 13.sp, color = colors.secondary,
                )
                a.warning?.let { Text(it, fontSize = 13.sp, color = colors.orange, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(12.dp))
                Text("Text the model reads", fontSize = 13.sp, color = colors.secondary)
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(12.dp))
                        .background(colors.fill).verticalScroll(rememberScrollState()).padding(12.dp)
                ) {
                    SelectionContainer { Text(a.text, fontSize = 14.sp, lineHeight = 20.sp) }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.fill).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

// ---------------------------------------------------------------- empty state

@Composable
private fun EmptyChat(hasModel: Boolean, onPickModel: () -> Unit, onPhoto: () -> Unit, onPdf: () -> Unit, onMic: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(76.dp).clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF4F8DFF), Color(0xFF8E5CFF)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyphs.lock, null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            if (hasModel) "How can I help?" else "Welcome to Off-AI",
            fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (hasModel) "Private and offline. Nothing you type, say or share ever leaves your phone."
            else "Download a model once, then chat with no internet. Everything stays on your phone.",
            color = colors.secondary, textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(26.dp))
        if (!hasModel) {
            Pill("CHOOSE A MODEL", onPickModel, filled = true)
        } else {
            Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.fill)) {
                Suggestion(Glyphs.camera, colors.blue, "Read text from a photo", "Signs, notes, bills — Hindi too", onPhoto)
                Divider(56.dp)
                Suggestion(Glyphs.doc, Color(0xFFFF6B3D), "Ask about a PDF", "Summaries, answers, key points", onPdf)
                Divider(56.dp)
                Suggestion(Glyphs.mic, colors.green, "Talk instead of typing", "Works in airplane mode", onMic)
            }
        }
    }
}

@Composable
private fun Suggestion(icon: ImageVector, tint: Color, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, tint)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 13.sp, color = colors.secondary)
        }
        Icon(Glyphs.chevronRight, null, tint = colors.tertiary, modifier = Modifier.size(20.dp))
    }
}

// ---------------------------------------------------------------- messages

@Composable
private fun MessageItem(m: ChatMessage, thinking: Boolean, writing: Boolean, onOpen: (Attachment) -> Unit) {
    when {
        m.fromUser -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            m.attachment?.let { a ->
                AttachmentCard(a, onClick = { onOpen(a) }, modifier = Modifier.widthIn(max = 290.dp))
                Spacer(Modifier.height(4.dp))
            }
            Box(
                Modifier.widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                    .background(colors.blue)
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                SelectionContainer { Text(m.text, color = Color.White) }
            }
        }
        thinking -> Row(Modifier.fillMaxWidth()) { TypingDots() }
        m.isError -> Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(colors.red.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(m.text, color = colors.red, fontSize = 15.sp)
        }
        else -> Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            // Replies read like a page, not a bubble: easier for long answers and code.
            SelectionContainer { MarkdownText(m.text, colors.label) }
            if (!writing && m.text.isNotBlank()) {
                val clipboard = LocalClipboardManager.current
                var copied by remember { mutableStateOf(false) }
                Row(
                    Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp))
                        .clickable { clipboard.setText(AnnotatedString(m.text)); copied = true }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (copied) Glyphs.check else Glyphs.copy, "Copy", tint = colors.secondary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (copied) "Copied" else "Copy", fontSize = 12.sp, color = colors.secondary)
                }
            }
        }
    }
}

@Composable
private fun AttachmentCard(a: Attachment, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(colors.fill).clickable(onClick = onClick)
            .padding(start = 8.dp, end = if (trailing != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(if (a.kind == "photo") Glyphs.photo else Glyphs.doc, if (a.kind == "photo") colors.blue else Color(0xFFFF6B3D), 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(a.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(a.info, fontSize = 12.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Spacer(Modifier.width(4.dp))
            trailing()
        }
    }
}

@Composable
private fun PendingAttachment(a: Attachment, onOpen: () -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        AttachmentCard(a, onOpen, Modifier.fillMaxWidth()) {
            CircleIcon(Glyphs.close, onRemove, background = colors.tertiary.copy(alpha = 0.5f), tint = colors.label, size = 26.dp, iconSize = 15.dp)
        }
        val warn = a.warning
        Text(
            warn ?: "Uses about ${a.memoryPercent}% of the model's memory. Tap to see the text.",
            fontSize = 12.sp, lineHeight = 16.sp,
            color = if (warn != null) colors.orange else colors.secondary,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp, end = 6.dp),
        )
    }
}

// ---------------------------------------------------------------- input bar

@Composable
private fun InputBar(
    text: String,
    onText: (String) -> Unit,
    ready: Boolean,
    busy: Boolean,
    listening: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onPhoto: () -> Unit,
    onPdf: () -> Unit,
    attachEnabled: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box {
            CircleIcon(
                Glyphs.plus, { menu = true }, background = colors.fill, tint = colors.secondary,
                size = 38.dp, iconSize = 24.dp, enabled = attachEnabled, description = "Add photo or PDF",
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuRow("Take photo", Glyphs.camera) { menu = false; onCamera() }
                MenuRow("Choose photo", Glyphs.photo) { menu = false; onPhoto() }
                MenuRow("PDF document", Glyphs.doc) { menu = false; onPdf() }
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).heightIn(min = 38.dp)
                .border(1.dp, colors.separator, RoundedCornerShape(19.dp))
                .padding(start = 14.dp, end = 3.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    enabled = ready && !listening,
                    textStyle = TextStyle(fontSize = 16.5.sp, lineHeight = 21.sp, color = colors.label),
                    cursorBrush = SolidColor(colors.blue),
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (text.isEmpty()) {
                    Text(
                        if (listening) "Listening…" else if (ready) "Message" else "Choose a model first",
                        color = colors.secondary, fontSize = 16.5.sp, lineHeight = 21.sp,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            when {
                busy -> CircleIcon(Glyphs.stop, onStop, background = colors.label, tint = colors.bg, size = 32.dp, iconSize = 16.dp, description = "Stop")
                listening -> CircleIcon(Glyphs.stop, onMic, background = colors.red, tint = Color.White, size = 32.dp, iconSize = 16.dp, description = "Done")
                canSend -> CircleIcon(Glyphs.arrowUp, onSend, background = colors.blue, tint = Color.White, size = 32.dp, iconSize = 20.dp, description = "Send")
                else -> CircleIcon(Glyphs.mic, onMic, tint = colors.secondary, size = 32.dp, iconSize = 22.dp, enabled = ready, description = "Talk")
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 16.sp) },
        trailingIcon = { Icon(icon, null, tint = colors.label, modifier = Modifier.size(20.dp)) },
        onClick = onClick,
        modifier = Modifier.widthIn(min = 200.dp),
    )
}
