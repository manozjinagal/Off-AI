package com.offai.app

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ChatsScreen(vm: MainViewModel) {
    BackHandler { vm.screen = Screen.Chat }
    Column(Modifier.fillMaxSize().background(colors.grouped).statusBarsPadding()) {
        NavBar(
            left = { BackButton("Chat") { vm.screen = Screen.Chat } },
            right = { CircleIcon(Glyphs.compose, vm::newChat, description = "New chat") },
        )
        if (vm.chatList.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                LargeTitle("Chats")
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No chats yet", color = colors.secondary, fontSize = 17.sp)
                }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { LargeTitle("Chats") }
            item { Spacer(Modifier.height(6.dp)) }
            val list = vm.chatList
            itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                val top = if (i == 0) 12.dp else 0.dp
                val bottom = if (i == list.lastIndex) 12.dp else 0.dp
                val shape: Shape = if (list.size == 1 || i == 0 || i == list.lastIndex)
                    RoundedCornerShape(top, top, bottom, bottom) else RectangleShape
                Box(Modifier.padding(horizontal = 16.dp).clip(shape)) {
                    ChatRow(c, current = c.id == vm.chatId, showDivider = i > 0, onOpen = { vm.openChat(c.id) }, onDelete = { vm.deleteChat(c.id) })
                }
            }
            item {
                Text(
                    "Swipe left on a chat to delete it. Chats are saved only on this phone.",
                    fontSize = 13.sp, color = colors.secondary,
                    modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 32.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatRow(c: ChatSummary, current: Boolean, showDivider: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) { onDelete(); true } else false
        },
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(colors.red).padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) {
                Text("Delete", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().background(colors.card)) {
            if (showDivider) Divider()
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (current) Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(50)).background(colors.blue))
                        Text(c.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        listOfNotNull(c.model?.let { ModelCatalog.displayName(it) }, "${c.count} messages").joinToString(" · "),
                        fontSize = 13.sp, color = colors.secondary, maxLines = 1,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(friendlyDate(c.updated), fontSize = 13.sp, color = colors.secondary)
            }
        }
    }
}

@Composable
private fun friendlyDate(time: Long): String {
    val fmtTime = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val fmtDay = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val fmtDate = remember { SimpleDateFormat("d MMM", Locale.getDefault()) }
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = time }
    val days = ((startOfDay(now) - startOfDay(then)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> fmtTime.format(Date(time))
        days == 1 -> "Yesterday"
        days < 7 -> fmtDay.format(Date(time))
        else -> fmtDate.format(Date(time))
    }
}

private fun startOfDay(c: Calendar): Long = (c.clone() as Calendar).apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
