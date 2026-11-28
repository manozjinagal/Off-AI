package com.offai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            OffTheme { App() }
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

    // Chat is the "home"; other screens slide in from the side, like iOS navigation.
    AnimatedContent(
        targetState = vm.screen,
        transitionSpec = {
            val forward = targetState != Screen.Chat
            val dir = if (forward) 1 else -1
            (slideInHorizontally(tween(260)) { it * dir / 3 } + fadeIn(tween(200)))
                .togetherWith(slideOutHorizontally(tween(260)) { -it * dir / 3 } + fadeOut(tween(160)))
        },
        label = "screen",
    ) { screen ->
        when (screen) {
            Screen.Models -> SettingsScreen(vm)
            Screen.Chat -> ChatScreen(vm)
            Screen.History -> ChatsScreen(vm)
        }
    }
}

fun Long.pretty(): String = when {
    this >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", this / 1e9)
    this >= 1_000_000L -> String.format(Locale.US, "%.0f MB", this / 1e6)
    else -> String.format(Locale.US, "%.0f KB", this / 1e3)
}
