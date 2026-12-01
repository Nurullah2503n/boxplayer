package com.turk.iptvplayer

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object M3uSourceLoader {
    suspend fun loadFromUrl(urlString: String): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = urlString.trim()
            require(
                cleanUrl.startsWith("http://", ignoreCase = true) ||
                    cleanUrl.startsWith("https://", ignoreCase = true)
            ) {
                "Geçerli bir http/https M3U sunucu adresi girin."
            }

            val connection = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
            }

            try {
                val code = connection.responseCode
                require(code in 200..299) { "Sunucu yanıtı geçersiz: HTTP $code" }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val channels = M3uParser.parse(body)
                require(channels.isNotEmpty()) { "Listede oynatılabilir yayın bulunamadı." }
                channels
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun loadFromUri(context: Context, uri: Uri): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: error("Seçilen dosya açılamadı.")

            val body = BufferedReader(InputStreamReader(inputStream)).use { it.readText() }
            val channels = M3uParser.parse(body)
            require(channels.isNotEmpty()) { "Dosya içinde yayın kaydı bulunamadı." }
            channels
        }
    }
}
