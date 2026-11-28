package com.offai.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    fun open(url: String) = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {}
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }
    BackHandler { vm.screen = Screen.Chat }

    Column(Modifier.fillMaxSize().background(colors.grouped).statusBarsPadding()) {
        NavBar(left = { BackButton("Chat") { vm.screen = Screen.Chat } }) {
            Text("Settings", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            vm.notice?.let { msg ->
                item {
                    Section {
                        Cell(msg, trailing = { Text("OK", color = colors.blue, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { vm.notice = null }.padding(4.dp)) })
                    }
                }
            }

            vm.transfer?.let { t ->
                item {
                    Section(header = if (t.key == "import") "Importing" else "Downloading") {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.label, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Text(
                                    if (t.total > 0) "${(t.fraction * 100).toInt()}%" else t.done.pretty(),
                                    color = colors.secondary, fontSize = 14.sp,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            val track = colors.fill
                            if (t.total > 0) LinearProgressIndicator(
                                progress = { t.fraction }, color = colors.blue, trackColor = track,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                drawStopIndicator = {}, gapSize = 0.dp,
                            ) else LinearProgressIndicator(
                                color = colors.blue, trackColor = track,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                gapSize = 0.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (t.total > 0) "${t.done.pretty()} of ${t.total.pretty()} · keep the app open"
                                    else "Keep the app open",
                                    fontSize = 13.sp, color = colors.secondary, modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (t.key == "import") "Cancel" else "Pause",
                                    color = colors.blue, fontSize = 15.sp,
                                    modifier = Modifier.clickable { vm.cancelTransfer() }.padding(4.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (vm.installed.isNotEmpty()) {
                item {
                    Section(header = "On this phone", footer = "Tap a model to use it. It runs on the phone's ${if (vm.forceCpu) "CPU" else "GPU when it can"}.") {
                        vm.installed.forEachIndexed { i, name ->
                            if (i > 0) Divider()
                            InstalledCell(
                                name = ModelCatalog.displayName(name),
                                active = name == vm.activeModel,
                                status = when {
                                    name != vm.activeModel -> null
                                    vm.loading -> "Loading…"
                                    else -> "In use · ${vm.backend}"
                                },
                                onUse = { if (name == vm.activeModel) vm.screen = Screen.Chat else vm.useModel(name) },
                                onDelete = { vm.delete(name) },
                            )
                        }
                    }
                }
            }

            item {
                Section(header = "Get models", footer = "Downloaded once, then everything works offline.") {
                    ModelCatalog.models.forEachIndexed { i, m ->
                        if (i > 0) Divider()
                        val isInstalled = m.fileName in vm.installed
                        val partial = remember(vm.transfer, vm.installed) { vm.partialBytes(m) }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.name, fontWeight = FontWeight.SemiBold, fontSize = 16.5.sp)
                                    Text(
                                        m.sizeBytes.pretty() + if (m.gated) " · needs Hugging Face token" else " · no sign-in",
                                        fontSize = 13.sp, color = colors.secondary,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                when {
                                    isInstalled -> Pill("OPEN", {
                                        if (m.fileName == vm.activeModel) vm.screen = Screen.Chat else vm.useModel(m.fileName)
                                    })
                                    vm.transfer?.key == m.fileName -> Pill("…", {}, enabled = false)
                                    partial > 0 -> Pill("RESUME", { vm.download(m) }, enabled = vm.transfer == null)
                                    else -> Pill("GET", { vm.download(m) }, enabled = vm.transfer == null)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(m.description, fontSize = 14.sp, lineHeight = 19.sp, color = colors.label.copy(alpha = 0.8f))
                            if (m.gated && !isInstalled) {
                                Text(
                                    "Accept licence on Hugging Face",
                                    color = colors.blue, fontSize = 14.sp,
                                    modifier = Modifier.padding(top = 6.dp).clickable { open(m.pageUrl) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Section(header = "Voice", footer = "Hands-free listens again after each spoken answer. For a more natural voice, set the phone's text-to-speech engine to Google Speech Services.") {
                    SwitchCell("Read replies aloud", checked = vm.readAloud, onChange = vm::updateReadAloud)
                    Divider()
                    SwitchCell("Hands-free", checked = vm.handsFree, onChange = vm::updateHandsFree)
                }
            }

            item {
                Section(header = "Hugging Face token", footer = "Only needed for Gemma models. Create a free \"Read\" token. It's stored only on this phone.") {
                    TokenCell(vm.hfToken, vm::updateToken)
                    Divider()
                    Cell("Get a token", titleColor = colors.blue, onClick = { open("https://huggingface.co/settings/tokens") })
                }
            }

            item {
                Section(header = "Advanced", footer = "Turn on CPU only if a model crashes or gives garbled answers. Slower, but safest.") {
                    SwitchCell("Use CPU only", checked = vm.forceCpu, onChange = vm::updateForceCpu)
                    Divider()
                    Cell(
                        "Import a .task model file",
                        titleColor = if (vm.transfer == null) colors.blue else colors.secondary,
                        onClick = { if (vm.transfer == null) picker.launch(arrayOf("*/*")) },
                    )
                }
            }

            item {
                val version = remember {
                    try { context.packageManager.getPackageInfo(context.packageName, 0).versionName } catch (_: Exception) { null }
                }
                Text(
                    "Off-AI ${version ?: ""}\nPrivate. Offline. Nothing leaves your phone.",
                    fontSize = 12.sp, lineHeight = 17.sp, color = colors.secondary, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 32.dp),
                )
            }
        }
    }
}

@Composable
private fun InstalledCell(name: String, active: Boolean, status: String?, onUse: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Cell(
        title = name,
        subtitle = status,
        onClick = onUse,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (confirm) {
                    Text("Cancel", color = colors.blue, fontSize = 15.sp, modifier = Modifier.clickable { confirm = false }.padding(4.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(colors.red).clickable { confirm = false; onDelete() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) { Text("Delete", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                } else {
                    if (active) Icon(Glyphs.check, "In use", tint = colors.blue, modifier = Modifier.size(22.dp))
                    CircleIcon(Glyphs.trash, { confirm = true }, tint = colors.secondary, size = 32.dp, iconSize = 19.dp, description = "Delete")
                }
            }
        },
    )
}

@Composable
private fun TokenCell(token: String, onChange: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(token) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)) {
        BasicTextField(
            value = text,
            onValueChange = { text = it; onChange(it) },
            singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp, color = colors.label),
            cursorBrush = SolidColor(colors.blue),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.isEmpty()) Text("hf_…", color = colors.secondary, fontSize = 16.sp)
    }
}
