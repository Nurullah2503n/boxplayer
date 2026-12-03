package com.shtv.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shtv.player.ui.HomeScreen
import com.shtv.player.ui.PlayerScreen
import com.shtv.player.ui.TvViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val darkColors = darkColorScheme(
                primary = Color(0xFFD32F2F),
                secondary = Color(0xFFFFD54F),
                background = Color(0xFF0B0E14),
                surface = Color(0xFF141B29)
            )

            MaterialTheme(colorScheme = darkColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val vm: TvViewModel = viewModel()
                    val playing = vm.currentPlayingItem

                    if (playing != null) {
                        PlayerScreen(
                            item = playing,
                            channelList = vm.currentPlayableList(),
                            onSelectChannel = { vm.playItem(it) },
                            onNextChannel = { vm.playNextChannel() },
                            onPreviousChannel = { vm.playPreviousChannel() },
                            onSelectByNumber = { vm.playByNumber(it) },
                            onClose = { vm.closePlayer() }
                        )
                    } else {
                        HomeScreen(viewModel = vm)
                    }
                }
            }
        }
    }
}
