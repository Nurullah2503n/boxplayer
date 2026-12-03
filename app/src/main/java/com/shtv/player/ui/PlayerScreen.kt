package com.shtv.player.ui

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.shtv.player.model.AspectMode
import com.shtv.player.model.MediaItem
import com.shtv.player.player.M3uStreamEngine
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    item: MediaItem,
    channelList: List<MediaItem>,
    onSelectChannel: (MediaItem) -> Unit,
    onNextChannel: () -> Unit,
    onPreviousChannel: () -> Unit,
    onSelectByNumber: (Int) -> Boolean,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var showOverlay by remember { mutableStateOf(true) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }
    var isBuffering by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }
    var digitBuffer by remember { mutableStateOf("") }
    var retryTrigger by remember { mutableIntStateOf(0) }

    val focusRequester = remember { FocusRequester() }

    val exoPlayer = remember(item.id, item.userAgent, item.referrer) {
        M3uStreamEngine.createExoPlayer(
            context = context,
            customUserAgent = item.userAgent,
            customReferrer = item.referrer
        )
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    LaunchedEffect(item.id) {
        retryTrigger = 0
    }

    LaunchedEffect(item.streamUrl, retryTrigger, exoPlayer) {
        isBuffering = true
        errorDetail = null
        val modeText = when (retryTrigger % 3) {
            1 -> "HLS/M3U8"
            2 -> "MPEG-TS"
            else -> "Otomatik"
        }
        statusMessage = if (retryTrigger == 0) {
            "Yayın hazırlanıyor..."
        } else {
            "Yeniden deneniyor ($modeText - #$retryTrigger)..."
        }

        val resolvedUrl = M3uStreamEngine.resolvePlayableUrl(
            rawUrl = item.streamUrl,
            customUserAgent = item.userAgent,
            customReferrer = item.referrer
        )
        val media3Item = M3uStreamEngine.buildMediaItem(resolvedUrl, retryTrigger)

        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.setMediaItem(media3Item)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        isBuffering = true
                        statusMessage = "Yayın önbelleğe alınıyor..."
                    }
                    Player.STATE_READY -> {
                        isBuffering = false
                        statusMessage = null
                        errorDetail = null
                    }
                    Player.STATE_ENDED -> {
                        isBuffering = false
                    }
                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorDetail = "${error.errorCodeName} (${error.errorCode}): ${error.message ?: "Akış açılamadı"}"
                statusMessage = "Farklı mod ile yeniden deneniyor..."
                retryTrigger++
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    LaunchedEffect(retryTrigger) {
        if (retryTrigger > 0) {
            delay(2000)
        }
    }

    LaunchedEffect(showOverlay, item.id) {
        if (showOverlay && !showChannelDrawer) {
            delay(4500)
            showOverlay = false
        }
    }

    LaunchedEffect(digitBuffer) {
        if (digitBuffer.isNotEmpty()) {
            delay(2000)
            val number = digitBuffer.toIntOrNull()
            digitBuffer = ""
            if (number != null) {
                onSelectByNumber(number)
            }
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    BackHandler {
        when {
            showChannelDrawer -> showChannelDrawer = false
            showOverlay -> showOverlay = false
            else -> onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (val keyCode = event.nativeKeyEvent.keyCode) {
                        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                            val digit = (keyCode - KeyEvent.KEYCODE_0).toString()
                            if (digitBuffer.length < 4) digitBuffer += digit
                            true
                        }
                        KeyEvent.KEYCODE_CHANNEL_UP,
                        KeyEvent.KEYCODE_PAGE_UP,
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            onNextChannel()
                            showOverlay = true
                            true
                        }
                        KeyEvent.KEYCODE_CHANNEL_DOWN,
                        KeyEvent.KEYCODE_PAGE_DOWN,
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            onPreviousChannel()
                            showOverlay = true
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (!showChannelDrawer) {
                                onPreviousChannel()
                                showOverlay = true
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!showChannelDrawer) {
                                onNextChannel()
                                showOverlay = true
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_MENU -> {
                            if (!showChannelDrawer) {
                                showChannelDrawer = true
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER -> {
                            if (!showChannelDrawer) {
                                showOverlay = !showOverlay
                                true
                            } else false
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                            showOverlay = true
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .clickable {
                if (showChannelDrawer) {
                    showChannelDrawer = false
                } else {
                    showOverlay = !showOverlay
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = when (aspectMode) {
                    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering || errorDetail != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE00B0E14))
                    .border(1.dp, Color(0xFF2B364B), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isBuffering) {
                    CircularProgressIndicator(color = Color(0xFFFFD54F), modifier = Modifier.size(32.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                }
                Text(
                    text = statusMessage ?: "Yayın yükleniyor...",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (errorDetail != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorDetail!!,
                        color = Color(0xFFFF8A80),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFD32F2F))
                                .clickable { retryTrigger++ }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Yeniden Dene", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF243147))
                                .clickable {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(item.streamUrl), "video/*")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Dış Oynatıcı", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        if (digitBuffer.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE6D32F2F))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = digitBuffer,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (showOverlay && !showChannelDrawer) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC0B0E14))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = Color.White)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "#${item.number}  ${item.title}",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${item.section.title} • ${item.group}",
                                color = Color(0xFFFFD54F),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    Text(
                        text = "SH TV PLAYER",
                        color = Color(0xFFD32F2F),
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC0B0E14))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerActionButton(
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = Color.White) },
                        label = "Kanallar",
                        onClick = { showChannelDrawer = true }
                    )
                    PlayerActionButton(
                        icon = { Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = Color.White) },
                        label = "Önceki",
                        onClick = onPreviousChannel
                    )
                    PlayerActionButton(
                        icon = {
                            Icon(
                                if (exoPlayer.playWhenReady) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFFFFD54F)
                            )
                        },
                        label = if (exoPlayer.playWhenReady) "Duraklat" else "Oynat",
                        onClick = { exoPlayer.playWhenReady = !exoPlayer.playWhenReady }
                    )
                    PlayerActionButton(
                        icon = { Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White) },
                        label = "Sonraki",
                        onClick = onNextChannel
                    )
                    PlayerActionButton(
                        icon = { Icon(Icons.Default.AspectRatio, contentDescription = null, tint = Color.White) },
                        label = aspectMode.label,
                        onClick = {
                            aspectMode = when (aspectMode) {
                                AspectMode.FIT -> AspectMode.FILL
                                AspectMode.FILL -> AspectMode.ZOOM
                                AspectMode.ZOOM -> AspectMode.FIT
                            }
                        }
                    )
                }
            }
        }

        if (showChannelDrawer) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(320.dp)
                    .background(Color(0xF00E131D))
                    .padding(14.dp)
            ) {
                Text(
                    text = "Kanal Listesi (${channelList.size})",
                    color = Color(0xFFFFD54F),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(channelList, key = { it.id }) { ch ->
                        val active = ch.id == item.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) Color(0xFFD32F2F) else Color(0xFF172030))
                                .border(
                                    width = if (active) 1.5.dp else 0.dp,
                                    color = if (active) Color(0xFFFFD54F) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onSelectChannel(ch)
                                    showChannelDrawer = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "#${ch.number}",
                                color = if (active) Color.White else Color(0xFFFFD54F),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(44.dp)
                            )
                            Text(
                                text = ch.title,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerActionButton(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon()
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
