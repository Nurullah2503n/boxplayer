@file:OptIn(
    androidx.media3.common.util.UnstableApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.seko.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

data class Channel(
    val name: String,
    val url: String,
    val group: String = "",
    val fav: Boolean = false
)

/** Kanalları cihazda saklar. */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("seko", Context.MODE_PRIVATE)

    fun load(c: Context): List<Channel> = try {
        val arr = JSONArray(prefs(c).getString("channels", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Channel(o.getString("name"), o.getString("url"), o.optString("group"), o.optBoolean("fav"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun save(c: Context, list: List<Channel>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("name", it.name).put("url", it.url)
                    .put("group", it.group).put("fav", it.fav)
            )
        }
        prefs(c).edit().putString("channels", arr.toString()).apply()
    }
}

/** M3U (kanal listesi) ayrıştırıcı. */
object M3u {
    private val groupRe = Regex("group-title=\"([^\"]*)\"")

    /** Tek bir HLS yayınının kendisi mi (kanal listesi değil)? */
    fun isHls(text: String) =
        text.contains("#EXT-X-STREAM-INF") || text.contains("#EXT-X-TARGETDURATION")

    fun parse(text: String): List<Channel> {
        val out = mutableListOf<Channel>()
        var name: String? = null
        var group = ""
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) {
                name = line.substringAfterLast(",", "").trim()
                group = groupRe.find(line)?.groupValues?.get(1) ?: ""
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (line.startsWith("http") || line.startsWith("rtsp")) {
                    val n = name?.takeIf { it.isNotBlank() }
                        ?: line.substringAfterLast('/').substringBefore('?')
                    out += Channel(n, line, group)
                }
                name = null
                group = ""
            }
        }
        return out
    }
}

suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15000
    c.readTimeout = 20000
    c.instanceFollowRedirects = true
    c.setRequestProperty("User-Agent", UA)
    try {
        c.inputStream.bufferedReader().use { r ->
            val buf = CharArray(8192)
            val sb = StringBuilder()
            while (sb.length < 3_000_000) {
                val n = r.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
            }
            sb.toString()
        }
    } finally {
        c.disconnect()
    }
}

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incoming = intent?.dataString
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    SekoApp(incoming) { incoming = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming = intent.dataString
    }
}

@Composable
fun SekoApp(incoming: String?, onConsumed: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val channels = remember { mutableStateListOf<Channel>().also { it.addAll(Store.load(ctx)) } }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    fun persist() = Store.save(ctx, channels.toList())
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    LaunchedEffect(incoming) {
        incoming?.let {
            val n = it.substringAfterLast('/').substringBefore('?').ifBlank { "Bağlantı" }
            playing = Channel(n, it)
            onConsumed()
        }
    }

    fun submit(name: String, rawUrl: String) {
        val u = rawUrl.trim()
        if (!(u.startsWith("http://") || u.startsWith("https://") || u.startsWith("rtsp://"))) {
            toast("Geçerli bir http(s):// bağlantısı girin")
            return
        }
        scope.launch {
            busy = true
            val defaultName = u.substringAfterLast('/').substringBefore('?').ifBlank { u }
            val existing = channels.map { it.url }.toHashSet()
            val toAdd = withContext(Dispatchers.Default) {
                var found: List<Channel>? = null
                val directMedia = Regex("\\.(ts|mp4|mkv|mpd|mp3|aac)(\\?.*)?$", RegexOption.IGNORE_CASE)
                    .containsMatchIn(u)
                if (u.startsWith("http") && !directMedia) {
                    try {
                        val text = fetchText(u)
                        if (text.contains("#EXTINF") && !M3u.isHls(text)) {
                            val l = M3u.parse(text)
                            if (l.isNotEmpty()) found = l
                        }
                    } catch (_: Exception) {
                    }
                }
                val all = found ?: listOf(Channel(name.trim().ifBlank { defaultName }, u))
                all.distinctBy { it.url }.filter { it.url !in existing }
            }
            if (toAdd.isNotEmpty()) {
                channels.addAll(toAdd)
                val snapshot = channels.toList()
                withContext(Dispatchers.IO) { Store.save(ctx, snapshot) }
            }
            toast(if (toAdd.isNotEmpty()) "${toAdd.size} kanal eklendi" else "Zaten ekli")
            busy = false
            showAdd = false
        }
    }

    val current = playing
    if (current != null) {
        PlayerScreen(current) { playing = null }
        return
    }

    val visible by remember {
        androidx.compose.runtime.derivedStateOf {
            channels
                .filter { query.isBlank() || it.name.contains(query, true) || it.group.contains(query, true) }
                .sortedByDescending { it.fav }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Seko Player") },
                actions = {
                    if (channels.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text("Temizle") }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showAdd = true }) { Text("+ M3U8 Ekle") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (channels.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "Henüz kanal yok.\n\"+ M3U8 Ekle\" ile bir yayın adresi ya da kanal listesi (.m3u / .m3u8) ekleyin.",
                        color = Color.Gray
                    )
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Kanal ara") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visible, key = { it.url }) { ch ->
                        Row(
                            Modifier.fillMaxWidth().clickable { playing = ch }
                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (ch.group.isNotBlank()) ch.group else ch.url,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = Color.Gray, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(onClick = {
                                val i = channels.indexOfFirst { it.url == ch.url }
                                if (i >= 0) {
                                    channels[i] = ch.copy(fav = !ch.fav)
                                    persist()
                                }
                            }) { Text(if (ch.fav) "★" else "☆") }
                            TextButton(onClick = {
                                channels.removeAll { it.url == ch.url }
                                persist()
                            }) { Text("✕") }
                        }
                    }
                    item { Spacer(Modifier.height(88.dp)) }
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) showAdd = false },
            title = { Text("Yayın / liste ekle") },
            text = {
                Column {
                    OutlinedTextField(
                        value = url, onValueChange = { url = it },
                        label = { Text("M3U8 / M3U / yayın bağlantısı") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Ad (isteğe bağlı)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Kanal listesi (çok kanallı .m3u) girerseniz içindeki tüm kanallar eklenir.",
                        style = MaterialTheme.typography.bodySmall, color = Color.Gray
                    )
                }
            },
            confirmButton = {
                if (busy) CircularProgressIndicator(Modifier.padding(8.dp))
                else TextButton(onClick = { submit(name, url) }) { Text("Ekle") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showAdd = false }) { Text("Vazgeç") }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Tüm kanallar silinsin mi?") },
            confirmButton = {
                TextButton(onClick = {
                    channels.clear(); persist(); confirmClear = false
                }) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Vazgeç") } }
        )
    }
}

@Composable
fun PlayerScreen(channel: Channel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    var error by remember { mutableStateOf<String?>(null) }
    var overlay by remember { mutableStateOf(true) }

    val exo = remember(channel.url) {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
            .build().apply {
                setMediaItem(MediaItem.fromUri(channel.url))
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(exo) {
        var retried = false
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                if (!retried) {
                    // Uzantısı olmayan adresler için HLS olarak yeniden dene
                    retried = true
                    exo.setMediaItem(
                        MediaItem.Builder().setUri(channel.url)
                            .setMimeType(MimeTypes.APPLICATION_M3U8).build()
                    )
                    exo.prepare()
                    exo.playWhenReady = true
                } else {
                    error = "Yayın açılamadı (${e.errorCodeName})"
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) error = null
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    DisposableEffect(Unit) {
        val w = activity?.window
        val c = w?.let { WindowCompat.getInsetsController(it, it.decorView) }
        c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            c?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler { onBack() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                PlayerView(c).apply {
                    player = exo
                    useController = true
                    keepScreenOn = true
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { v -> overlay = v == View.VISIBLE }
                    )
                }
            }
        )
        if (overlay) {
            Row(
                Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("←  ${channel.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                TextButton(onClick = {
                    val land = ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    activity?.requestedOrientation =
                        if (land) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }) { Text("⟳") }
            }
        }
        error?.let {
            Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
        }
    }
}
