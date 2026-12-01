package com.turk.iptvplayer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PREFS_NAME = "turk_iptv_player_prefs"
private const val KEY_ACTIVE_M3U_URL = "active_m3u_url"
private const val KEY_XT_SERVER = "xt_server"
private const val KEY_XT_USER = "xt_user"
private const val KEY_XT_PASS = "xt_pass"

@Composable
fun TvFocusableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (isFocused) 3.dp else 1.dp,
            color = if (isFocused) Color(0xFFFFB300) else Color(0xFF2E3542)
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isFocused) Color(0xFF1F2A3D) else Color(0xFF151B26)
        ),
        modifier = modifier
            .onFocusChanged { state -> isFocused = state.isFocused }
            .focusable()
    ) {
        Column(content = content)
    }
}

@Composable
fun TvFocusableButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isPrimary: Boolean = true,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        border = if (isFocused) BorderStroke(3.dp, Color(0xFFFFB300)) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isPrimary) Color(0xFFD32F2F) else Color(0xFF242E40),
            contentColor = Color.White
        ),
        modifier = modifier
            .height(48.dp)
            .onFocusChanged { state -> isFocused = state.isFocused }
            .focusable()
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PlaylistSourceScreen(
    favorites: List<ChannelItem>,
    recentWatched: List<ChannelItem>,
    onToggleFavorite: (ChannelItem) -> Unit,
    onChannelSelected: (ChannelItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val initialTabFocus = remember { FocusRequester() }

    var activeSection by remember { mutableIntStateOf(0) }

    var sourceName by remember { mutableStateOf("Varsayılan Katalog") }
    var m3uUrl by remember { mutableStateOf(DEFAULT_STARTUP_M3U_URL) }
    var savedSources by remember { mutableStateOf(SavedSourcesStore.getAll(context)) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }

    var xtServer by remember { mutableStateOf(prefs.getString(KEY_XT_SERVER, "") ?: "") }
    var xtUser by remember { mutableStateOf(prefs.getString(KEY_XT_USER, "") ?: "") }
    var xtPass by remember { mutableStateOf(prefs.getString(KEY_XT_PASS, "") ?: "") }

    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun replaceCatalogWith(
        newChannels: List<ChannelItem>,
        sourceLabel: String,
        sourceUrlOrInfo: String,
        message: String
    ) {
        // Yeni liste eklendiginde onceki katalog listesi ve kayitli eski listeler tamamen temizlenir
        channels = emptyList()
        searchQuery = ""
        savedSources = SavedSourcesStore.replaceWithSingleSource(context, sourceLabel, sourceUrlOrInfo)
        prefs.edit().putString(KEY_ACTIVE_M3U_URL, sourceUrlOrInfo).apply()
        channels = newChannels
        statusMessage = message
        activeSection = 0
    }

    fun loadM3u(targetUrl: String, label: String? = null) {
        val trimmed = targetUrl.trim().ifEmpty { DEFAULT_STARTUP_M3U_URL }
        val resolvedLabel = (label ?: sourceName).trim().ifEmpty {
            if (trimmed.equals(DEFAULT_STARTUP_M3U_URL, ignoreCase = true)) {
                "Varsayılan Katalog"
            } else {
                "Yeni M3U Listesi"
            }
        }

        scope.launch {
            isLoading = true
            statusMessage = null
            selectedFileName = null

            M3uSourceLoader.loadFromUrl(trimmed)
                .onSuccess { parsed ->
                    replaceCatalogWith(
                        newChannels = parsed,
                        sourceLabel = resolvedLabel,
                        sourceUrlOrInfo = trimmed,
                        message = "Önceki liste temizlendi • ${parsed.size} yayın Katalog bölümüne yüklendi."
                    )
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Liste yüklenemedi."
                }
            isLoading = false
        }
    }

    // Uygulama ilk acildiginda varsayilan M3U listesini otomatik yukle
    LaunchedEffect(Unit) {
        loadM3u(DEFAULT_STARTUP_M3U_URL, "Varsayılan Katalog")
        delay(200)
        runCatching { initialTabFocus.requestFocus() }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult

        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        scope.launch {
            isLoading = true
            statusMessage = null
            val fileLabel = uri.lastPathSegment ?: "M3U Dosyası"
            selectedFileName = fileLabel

            M3uSourceLoader.loadFromUri(context, uri)
                .onSuccess { parsed ->
                    replaceCatalogWith(
                        newChannels = parsed,
                        sourceLabel = fileLabel,
                        sourceUrlOrInfo = uri.toString(),
                        message = "Önceki liste temizlendi • ${parsed.size} yayın dosyadan Kataloga eklendi."
                    )
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Dosya okunamadı."
                }
            isLoading = false
        }
    }

    fun loadXtream() {
        val srv = xtServer.trim()
        val usr = xtUser.trim()
        val pwd = xtPass.trim()

        prefs.edit()
            .putString(KEY_XT_SERVER, srv)
            .putString(KEY_XT_USER, usr)
            .putString(KEY_XT_PASS, pwd)
            .apply()

        scope.launch {
            isLoading = true
            statusMessage = null
            selectedFileName = null

            XtreamClient.loadLiveChannels(srv, usr, pwd)
                .onSuccess { parsed ->
                    replaceCatalogWith(
                        newChannels = parsed,
                        sourceLabel = "Xtream: $usr",
                        sourceUrlOrInfo = "$srv ($usr)",
                        message = "Önceki liste temizlendi • ${parsed.size} Xtream yayını Kataloga eklendi."
                    )
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Xtream bağlantısı başarısız."
                }
            isLoading = false
        }
    }

    val catalogGroups = remember(channels, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val base = if (q.isEmpty()) channels
        else channels.filter {
            it.title.lowercase().contains(q) || it.group.lowercase().contains(q)
        }
        base.groupBy { it.group.ifBlank { "KATALOG" } }
            .map { (cat, list) -> CatalogGroup(cat, list) }
    }

    fun isFav(item: ChannelItem): Boolean =
        favorites.any { it.url.equals(item.url, ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.turk_iptv_logo),
                    contentDescription = "TURK IPTV PLAYER",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(56.dp)
                )
                Column {
                    Text(
                        text = "TURK IPTV PLAYER",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFFFFB300)
                    )
                    Text(
                        text = "TV Box • Smart TV • Android Telefon • Kumanda Uyumlu",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFB0BEC5)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvFocusableButton(
                text = "Katalog (${channels.size})",
                onClick = { activeSection = 0 },
                isPrimary = activeSection == 0,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(initialTabFocus)
            )
            TvFocusableButton(
                text = "Son İzlenen (${recentWatched.size})",
                onClick = { activeSection = 1 },
                isPrimary = activeSection == 1,
                modifier = Modifier.weight(1f)
            )
            TvFocusableButton(
                text = "Favoriler (${favorites.size})",
                onClick = { activeSection = 2 },
                isPrimary = activeSection == 2,
                modifier = Modifier.weight(1f)
            )
            TvFocusableButton(
                text = "Kaynaklar",
                onClick = { activeSection = 3 },
                isPrimary = activeSection == 3,
                modifier = Modifier.weight(1f)
            )
        }

        if (activeSection == 0 && channels.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Katalog İçinde Ara") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        statusMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFCFD8DC)
            )
        }

        when (activeSection) {
            1 -> {
                if (recentWatched.isEmpty()) {
                    Text(
                        text = "Henüz son izlenen yayın bulunmuyor.",
                        color = Color(0xFF90A4AE)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(recentWatched, key = { it.url }) { item ->
                            TvFocusableCard(
                                onClick = { onChannelSelected(item) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Son İzlenen • ${item.group}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF90CAF9)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TvFocusableButton(
                                            text = if (isFav(item)) "★" else "☆",
                                            onClick = { onToggleFavorite(item) },
                                            isPrimary = isFav(item)
                                        )
                                        TvFocusableButton(
                                            text = "İZLE ▶",
                                            onClick = { onChannelSelected(item) },
                                            isPrimary = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                if (favorites.isEmpty()) {
                    Text(
                        text = "Favoriler bölümü boş. Katalog veya Son İzlenen listesinden favori ekleyebilirsin.",
                        color = Color(0xFF90A4AE)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(favorites, key = { it.url }) { item ->
                            TvFocusableCard(
                                onClick = { onChannelSelected(item) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Favori • ${item.group}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFFFB300)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TvFocusableButton(
                                            text = "Kaldır",
                                            onClick = { onToggleFavorite(item) },
                                            isPrimary = false
                                        )
                                        TvFocusableButton(
                                            text = "İZLE ▶",
                                            onClick = { onChannelSelected(item) },
                                            isPrimary = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                var sourceSubTab by remember { mutableIntStateOf(0) }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvFocusableButton(
                        text = "M3U / Dosya",
                        onClick = { sourceSubTab = 0 },
                        isPrimary = sourceSubTab == 0,
                        modifier = Modifier.weight(1f)
                    )
                    TvFocusableButton(
                        text = "Xtream Codes",
                        onClick = { sourceSubTab = 1 },
                        isPrimary = sourceSubTab == 1,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (sourceSubTab == 0) {
                    OutlinedTextField(
                        value = sourceName,
                        onValueChange = { sourceName = it },
                        label = { Text("Yeni Liste Adı (İsteğe bağlı)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = m3uUrl,
                        onValueChange = { m3uUrl = it },
                        label = { Text("Yeni M3U / M3U8 Sunucu URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvFocusableButton(
                            text = "Eski Listeyi Sil ve Yükle",
                            onClick = { loadM3u(m3uUrl) },
                            enabled = !isLoading,
                            isPrimary = true,
                            modifier = Modifier.weight(1f)
                        )
                        TvFocusableButton(
                            text = "Dosya Seç",
                            onClick = {
                                filePickerLauncher.launch(
                                    arrayOf(
                                        "audio/x-mpegurl",
                                        "audio/mpegurl",
                                        "application/vnd.apple.mpegurl",
                                        "application/x-mpegurl",
                                        "text/plain",
                                        "*/*"
                                    )
                                )
                            },
                            enabled = !isLoading,
                            isPrimary = false,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (savedSources.isNotEmpty()) {
                        Text(
                            text = "Aktif Katalog Kaynağı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(savedSources, key = { it.url }) { src ->
                                TvFocusableCard(
                                    onClick = {
                                        m3uUrl = src.url
                                        sourceName = src.name
                                        loadM3u(src.url, src.name)
                                    },
                                    modifier = Modifier.width(280.dp)
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = src.name,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = src.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = xtServer,
                        onValueChange = { xtServer = it },
                        label = { Text("Xtream Sunucu URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = xtUser,
                        onValueChange = { xtUser = it },
                        label = { Text("Kullanıcı Adı") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = xtPass,
                        onValueChange = { xtPass = it },
                        label = { Text("Şifre") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    TvFocusableButton(
                        text = "Eski Listeyi Sil ve Xtream Yükle",
                        onClick = { loadXtream() },
                        enabled = !isLoading,
                        isPrimary = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                selectedFileName?.let { fileName ->
                    Text(
                        text = "Seçilen Dosya: $fileName",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            else -> {
                if (catalogGroups.isEmpty()) {
                    Text(
                        text = "Katalog yükleniyor veya boş. Kaynaklar sekmesinden yeni bir liste ekleyebilirsin.",
                        color = Color(0xFF90A4AE)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(catalogGroups, key = { it.categoryName }) { group ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "KATALOG • ${group.categoryName} (${group.channels.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFB300)
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(group.channels, key = { it.url }) { item ->
                                        TvFocusableCard(
                                            onClick = { onChannelSelected(item) },
                                            modifier = Modifier
                                                .width(245.dp)
                                                .height(126.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(14.dp),
                                                verticalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = item.group,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = Color(0xFF90CAF9),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        text = if (isFav(item)) "★" else "☆",
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFFFFB300)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
