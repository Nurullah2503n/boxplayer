package com.turk.iptvplayer

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = LocalContext.current
                    var favorites by remember {
                        mutableStateOf(ChannelLibraryStore.getFavorites(context))
                    }
                    var recentWatched by remember {
                        mutableStateOf(ChannelLibraryStore.getRecent(context))
                    }
                    var activeChannel by remember { mutableStateOf<ChannelItem?>(null) }

                    val toggleFavorite: (ChannelItem) -> Unit = { target ->
                        favorites = ChannelLibraryStore.toggleFavorite(context, target)
                    }

                    val selectChannel: (ChannelItem) -> Unit = { selected ->
                        recentWatched = ChannelLibraryStore.recordLastWatched(context, selected)
                        activeChannel = selected
                    }

                    val current = activeChannel
                    if (current != null) {
                        ExoPlayerScreen(
                            channel = current,
                            isFavorite = favorites.any { it.url.equals(current.url, ignoreCase = true) },
                            onToggleFavorite = toggleFavorite,
                            onBack = { activeChannel = null }
                        )
                    } else {
                        PlaylistSourceScreen(
                            favorites = favorites,
                            recentWatched = recentWatched,
                            onToggleFavorite = toggleFavorite,
                            onChannelSelected = selectChannel
                        )
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> super.onKeyDown(keyCode, event)
            else -> super.onKeyDown(keyCode, event)
        }
    }
}
