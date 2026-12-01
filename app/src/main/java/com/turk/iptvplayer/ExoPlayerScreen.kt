package com.turk.iptvplayer

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private val QUALITY_OPTIONS = listOf(
    QualityOption("Otomatik (En Yüksek)", isAuto = true),
    QualityOption("4K / 2160p HD+", width = 3840, height = 2160),
    QualityOption("Full HD 1080p", width = 1920, height = 1080),
    QualityOption("HD 720p", width = 1280, height = 720),
    QualityOption("SD 480p", width = 854, height = 480)
)

private fun isValidPlayableUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val uri = Uri.parse(trimmed)
    val scheme = uri.scheme?.lowercase().orEmpty()
    return scheme == "http" || scheme == "https" || scheme == "rtmp" || scheme == "rtsp"
}

private fun buildMediaItemCandidate(url: String, attemptMode: Int): MediaItem {
    val cleanUrl = url.trim()
    val uri = Uri.parse(cleanUrl)
    val lower = cleanUrl.lowercase()
    val builder = MediaItem.Builder().setUri(uri)

    if (attemptMode == 0) {
        when {
            lower.contains(".m3u8") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            lower.contains(".mpd") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
            lower.endsWith(".mp4") -> builder.setMimeType(MimeTypes.APPLICATION_MP4)
            lower.endsWith(".mkv") -> builder.setMimeType(MimeTypes.APPLICATION_MATROSKA)
            lower.endsWith(".webm") -> builder.setMimeType(MimeTypes.VIDEO_WEBM)
        }
    } else if (attemptMode == 1) {
        // Bazi IPTV sunucularinda uzantisiz veya yonlendirmeli canli yayinlar HLS (m3u8) olarak gelir
        builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    }

    return builder.build()
}

private fun buildRewind24hUrl(channel: ChannelItem, minutesBack: Int): String {
    val baseUrl = channel.url.trim()
    val safeMinutes = minutesBack.coerceIn(0, 1440)
    if (safeMinutes == 0) return baseUrl

    val targetEpochSec = (System.currentTimeMillis() / 1000L) - (safeMinutes * 60L)
    val durationSec = safeMinutes * 60L

    channel.catchupSource?.let { template ->
        val cleanTemplate = template.trim()
        if (cleanTemplate.isNotEmpty() && isValidPlayableUrl(cleanTemplate)) {
            return cleanTemplate
                .replace("{timestamp}", targetEpochSec.toString(), ignoreCase = true)
                .replace("\${timestamp}", targetEpochSec.toString(), ignoreCase = true)
                .replace("{start}", targetEpochSec.toString(), ignoreCase = true)
                .replace("{duration}", durationSec.toString(), ignoreCase = true)
                .replace("{offset}", durationSec.toString(), ignoreCase = true)
        }
    }

    val separator = if (baseUrl.contains("?")) "&" else "?"
    return "${baseUrl}${separator}utc=${targetEpochSec}&lutc=${targetEpochSec}"
}

@OptIn(UnstableApi::class)
@Composable
fun ExoPlayerScreen(
    channel: ChannelItem,
    isFavorite: Boolean,
    onToggleFavorite: (ChannelItem) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var errorText by remember(channel.url) { mutableStateOf<String?>(null) }
    var statusBanner by remember(channel.url) { mutableStateOf<String?>(null) }
    var retryToken by remember(channel.url) { mutableIntStateOf(0) }
    var mimeFallbackMode by remember(channel.url) { mutableIntStateOf(0) }
    var selectedQuality by remember(channel.url) { mutableStateOf(QUALITY_OPTIONS.first()) }
    var rewindMinutes by remember(channel.url) { mutableIntStateOf(0) }
    var isBuffering by remember(channel.url) { mutableStateOf(false) }
    val backButtonFocus = remember { FocusRequester() }

    val hasWakeLockPermission = remember(context) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WAKE_LOCK
        ) == PackageManager.PERMISSION_GRANTED
    }

    BackHandler {
        onBack()
    }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { backButtonFocus.requestFocus() }
    }

    LaunchedEffect(channel.url) {
        mimeFallbackMode = 0
    }

    val effectiveUrl = remember(channel.url, channel.catchupSource, rewindMinutes) {
        buildRewind24hUrl(channel, rewindMinutes)
    }

    val trackSelector = remember(channel.url) {
        DefaultTrackSelector(context).apply {
            parameters = parameters.buildUpon()
                .setForceHighestSupportedBitrate(true)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .build()
        }
    }

    LaunchedEffect(selectedQuality, trackSelector) {
        val paramsBuilder = trackSelector.parameters.buildUpon()
        if (selectedQuality.isAuto) {
            paramsBuilder
                .clearVideoSizeConstraints()
                .setForceHighestSupportedBitrate(true)
            statusBanner = "Kalite: Otomatik (En Yüksek Kalite)"
        } else {
            paramsBuilder
                .setForceHighestSupportedBitrate(false)
                .setMaxVideoSize(selectedQuality.width, selectedQuality.height)
            statusBanner = "Kalite Manuel Seçildi: ${selectedQuality.label}"
        }
        trackSelector.parameters = paramsBuilder.build()
    }

    var activePlayer by remember(channel.url) { mutableStateOf<ExoPlayer?>(null) }

    DisposableEffect(effectiveUrl, retryToken, mimeFallbackMode, channel.url, hasWakeLockPermission) {
        if (!isValidPlayableUrl(effectiveUrl)) {
            errorText = "Geçersiz veya bozuk yayın bağlantısı."
            activePlayer = null
            return@DisposableEffect onDispose {}
        }

        errorText = null
        val headers = buildMap<String, String> {
            channel.referer?.trim()?.takeIf { it.isNotEmpty() }?.let { put("Referer", it) }
        }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(channel.userAgent?.trim()?.takeIf { it.isNotEmpty() } ?: "VLC/3.0.20 LibVLC/3.0.20")
            .setDefaultRequestProperties(headers)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
            .setAllowCrossProtocolRedirects(true)

        // Bozuk/eksik PAT/PMT baslikli MPEG-TS akislarinda tarama penceresini genisleterek
        // PARSING_CONTAINER_UNSUPPORTED hatalarini azaltir.
        val extractorsFactory = DefaultExtractorsFactory()
            .setTsExtractorFlags(TsExtractor.FLAG_ALLOW_NON_IDR_KEYFRAMES)
            .setTsExtractorTimestampSearchBytes(1_500_000)

        val mediaSourceFactory = DefaultMediaSourceFactory(context, extractorsFactory)
            .setDataSourceFactory(httpDataSourceFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 2_500, 5_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)

        val wakeModeToUse = if (hasWakeLockPermission) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE

        fun attachPlayerListeners(targetPlayer: ExoPlayer) {
            targetPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_ENDED && rewindMinutes == 0) {
                        retryToken += 1
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val isContainerError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                        error.errorCodeName.contains("CONTAINER", ignoreCase = true)

                    if (isContainerError && mimeFallbackMode < 2) {
                        val nextMode = mimeFallbackMode + 1
                        statusBanner = if (nextMode == 1) {
                            "Kapsayıcı uyarlanıyor: HLS (m3u8) olarak deneniyor..."
                        } else {
                            "Kapsayıcı uyarlanıyor: Otomatik format algılama deneniyor..."
                        }
                        mimeFallbackMode = nextMode
                        return
                    }

                    val detail = error.message?.take(120).orEmpty()
                    errorText = if (detail.isNotBlank()) {
                        "Yayın açılamadı (${error.errorCodeName}): $detail"
                    } else {
                        "Yayın açılamadı: ${error.errorCodeName}"
                    }
                }
            })
        }

        val player = runCatching {
            ExoPlayer.Builder(context)
                .setRenderersFactory(renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setWakeMode(wakeModeToUse)
                .build()
                .apply {
                    setMediaItem(buildMediaItemCandidate(effectiveUrl, mimeFallbackMode))
                    playWhenReady = true
                    prepare()
                    attachPlayerListeners(this)
                }
        }.recoverCatching {
            ExoPlayer.Builder(context)
                .setRenderersFactory(renderersFactory)
                .setMediaSourceFactory(mediaSourceFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setWakeMode(C.WAKE_MODE_NONE)
                .build()
                .apply {
                    setMediaItem(buildMediaItemCandidate(effectiveUrl, mimeFallbackMode))
                    playWhenReady = true
                    prepare()
                    attachPlayerListeners(this)
                }
        }.getOrElse { ex ->
            errorText = "Oynatıcı başlatılamadı: ${ex.message ?: "Bilinmeyen hata"}"
            null
        }

        activePlayer = player

        onDispose {
            activePlayer = null
            player?.let { p ->
                runCatching {
                    p.stop()
                    p.release()
                }
            }
        }
    }

    LaunchedEffect(activePlayer) {
        val currentPlayer = activePlayer ?: return@LaunchedEffect
        var stallTicks = 0
        while (true) {
            delay(3_000L)
            val state = runCatching { currentPlayer.playbackState }.getOrDefault(Player.STATE_IDLE)
            if (state == Player.STATE_BUFFERING) {
                stallTicks += 1
                if (stallTicks >= 4) {
                    statusBanner = "Donma önleme: Akış tazeleniyor..."
                    runCatching {
                        currentPlayer.prepare()
                        currentPlayer.play()
                    }
                    stallTicks = 0
                }
            } else {
                stallTicks = 0
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (activePlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = { playerView ->
                    playerView.player = activePlayer
                },
                onRelease = { playerView ->
                    playerView.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        Image(
            painter = painterResource(id = R.drawable.turk_iptv_logo),
            contentDescription = "TURK IPTV PLAYER Logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp)
                .size(64.dp)
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(14.dp)
                .padding(end = 76.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                TvFocusableButton(
                    text = "◀ Katalog",
                    onClick = onBack,
                    isPrimary = false,
                    modifier = Modifier.focusRequester(backButtonFocus)
                )
                TvFocusableButton(
                    text = if (isFavorite) "★ Favoride" else "☆ Favori Ekle",
                    onClick = { onToggleFavorite(channel) },
                    isPrimary = isFavorite
                )
                TvFocusableButton(
                    text = "-15 dk",
                    onClick = {
                        rewindMinutes = (rewindMinutes + 15).coerceAtMost(1440)
                        statusBanner = "Geri Sarma: ${rewindMinutes / 60}s ${rewindMinutes % 60}dk"
                    },
                    isPrimary = false
                )
                TvFocusableButton(
                    text = "-1 Saat",
                    onClick = {
                        rewindMinutes = (rewindMinutes + 60).coerceAtMost(1440)
                        statusBanner = "Geri Sarma: ${rewindMinutes / 60}s ${rewindMinutes % 60}dk"
                    },
                    isPrimary = false
                )
                TvFocusableButton(
                    text = "-24 Saat",
                    onClick = {
                        rewindMinutes = 1440
                        statusBanner = "24 Saat Geri Sarıldı"
                    },
                    isPrimary = rewindMinutes >= 1440
                )
                if (rewindMinutes > 0) {
                    TvFocusableButton(
                        text = "Canlıya Dön",
                        onClick = {
                            rewindMinutes = 0
                            statusBanner = "Canlı Yayına Dönüldü"
                        },
                        isPrimary = true
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                QUALITY_OPTIONS.forEach { option ->
                    val active = selectedQuality.label == option.label
                    TvFocusableButton(
                        text = option.label,
                        onClick = { selectedQuality = option },
                        isPrimary = active
                    )
                }
            }

            if (isBuffering || statusBanner != null) {
                val infoText = buildString {
                    if (isBuffering) append("Yayın tamponlanıyor (Donma Önleme Aktif)")
                    statusBanner?.let {
                        if (isNotEmpty()) append(" • ")
                        append(it)
                    }
                }
                Text(
                    text = infoText,
                    color = Color(0xFFFFE082),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .background(Color(0xB30F172A))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        errorText?.let { msg ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xE62B0B0B))
                    .padding(20.dp)
            ) {
                Text(
                    text = msg,
                    color = Color.White
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFocusableButton(
                        text = "Tekrar Dene",
                        onClick = {
                            mimeFallbackMode = 0
                            retryToken += 1
                        },
                        isPrimary = true
                    )
                    TvFocusableButton(
                        text = "Kataloga Dön",
                        onClick = onBack,
                        isPrimary = false
                    )
                }
            }
        }
    }
}
