package com.hiremco.iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var activeChannel by remember { mutableStateOf<ChannelItem?>(null) }

                    val current = activeChannel
                    if (current != null) {
                        ExoPlayerScreen(
                            channel = current,
                            onBack = { activeChannel = null }
                        )
                    } else {
                        PlaylistSourceScreen(
                            onChannelSelected = { selected ->
                                activeChannel = selected
                            }
                        )
                    }
                }
            }
        }
    }
}
