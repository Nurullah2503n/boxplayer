package com.hiremco.iptv

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val PREFS_NAME = "hiremco_iptv_prefs"
private const val KEY_LAST_M3U_URL = "last_m3u_url"
private const val KEY_XT_SERVER = "xt_server"
private const val KEY_XT_USER = "xt_user"
private const val KEY_XT_PASS = "xt_pass"

@Composable
fun PlaylistSourceScreen(
    onChannelSelected: (ChannelItem) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    var activeTab by remember { mutableIntStateOf(0) }

    var sourceName by remember { mutableStateOf("") }
    var m3uUrl by remember { mutableStateOf(prefs.getString(KEY_LAST_M3U_URL, "") ?: "") }
    var savedSources by remember { mutableStateOf(SavedSourcesStore.getAll(context)) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }

    var xtServer by remember { mutableStateOf(prefs.getString(KEY_XT_SERVER, "") ?: "") }
    var xtUser by remember { mutableStateOf(prefs.getString(KEY_XT_USER, "") ?: "") }
    var xtPass by remember { mutableStateOf(prefs.getString(KEY_XT_PASS, "") ?: "") }

    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var selectedGroup by remember { mutableStateOf("TÜMÜ") }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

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
            selectedFileName = uri.lastPathSegment ?: "M3U Dosyası"

            M3uSourceLoader.loadFromUri(context, uri)
                .onSuccess { parsed ->
                    channels = parsed
                    selectedGroup = "TÜMÜ"
                    statusMessage = "${parsed.size} kanal dosyadan yüklendi."
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Dosya okunamadı."
                }
            isLoading = false
        }
    }

    fun loadM3u(targetUrl: String, label: String? = null) {
        val trimmed = targetUrl.trim()
        prefs.edit().putString(KEY_LAST_M3U_URL, trimmed).apply()
        savedSources = SavedSourcesStore.addOrUpdate(context, label ?: sourceName, trimmed)

        scope.launch {
            isLoading = true
            statusMessage = null
            selectedFileName = null

            M3uSourceLoader.loadFromUrl(trimmed)
                .onSuccess { parsed ->
                    channels = parsed
                    selectedGroup = "TÜMÜ"
                    statusMessage = "${parsed.size} kanal yüklendi."
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Liste yüklenemedi."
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
                    channels = parsed
                    selectedGroup = "TÜMÜ"
                    statusMessage = "${parsed.size} Xtream kanalı yüklendi."
                }
                .onFailure { err ->
                    channels = emptyList()
                    statusMessage = err.message ?: "Xtream bağlantısı başarısız."
                }
            isLoading = false
        }
    }

    val categories = remember(channels) {
        listOf("TÜMÜ") + channels.map { it.group }.distinct()
    }

    val filteredChannels = remember(channels, selectedGroup) {
        if (selectedGroup == "TÜMÜ") channels
        else channels.filter { it.group.equals(selectedGroup, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Hiremco IPTV Kaynak Yöneticisi",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        TabRow(selectedTabIndex = activeTab) {
            Tab(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                text = { Text("M3U / Dosya") }
            )
            Tab(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                text = { Text("Xtream Codes") }
            )
        }

        if (activeTab == 0) {
            OutlinedTextField(
                value = sourceName,
                onValueChange = { sourceName = it },
                label = { Text("Liste Adı (İsteğe bağlı)") },
                placeholder = { Text("Örn: Ana Liste") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = m3uUrl,
                onValueChange = { m3uUrl = it },
                label = { Text("M3U / M3U8 Sunucu URL") },
                placeholder = { Text("https://ornek-sunucu.com/liste.m3u8") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { loadM3u(m3uUrl) },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Yükle ve Kaydet")
                }

                OutlinedButton(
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
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Dosya Seç")
                }
            }

            if (savedSources.isNotEmpty()) {
                Text(
                    text = "Kayıtlı M3U Listeleri",
                    style = MaterialTheme.typography.labelLarge
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(savedSources, key = { it.url }) { src ->
                        FilterChip(
                            selected = m3uUrl.equals(src.url, ignoreCase = true),
                            onClick = {
                                m3uUrl = src.url
                                sourceName = src.name
                                loadM3u(src.url, src.name)
                            },
                            label = { Text(src.name) }
                        )
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = xtServer,
                onValueChange = { xtServer = it },
                label = { Text("Sunucu URL") },
                placeholder = { Text("http://panel-adresi:port") },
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

            Button(
                onClick = { loadXtream() },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Xtream Bağlan ve Kanalları Getir")
            }
        }

        selectedFileName?.let { fileName ->
            Text(
                text = "Seçilen Dosya: $fileName",
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        statusMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (categories.size > 1) {
            ScrollableTabRow(
                selectedTabIndex = categories.indexOf(selectedGroup).coerceAtLeast(0)
            ) {
                categories.forEach { cat ->
                    Tab(
                        selected = cat == selectedGroup,
                        onClick = { selectedGroup = cat },
                        text = { Text(cat) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredChannels) { item ->
                Card(
                    onClick = { onChannelSelected(item) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(item.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = item.group,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
