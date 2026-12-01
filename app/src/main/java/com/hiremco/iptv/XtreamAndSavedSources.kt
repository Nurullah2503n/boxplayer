package com.hiremco.iptv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class SavedM3uSource(
    val name: String,
    val url: String
)

object SavedSourcesStore {
    private const val PREFS_NAME = "hiremco_saved_sources"
    private const val KEY_M3U_LIST = "m3u_list_json"

    fun getAll(context: Context): List<SavedM3uSource> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_M3U_LIST, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val url = obj.optString("url").trim()
                    if (url.isNotEmpty()) {
                        add(SavedM3uSource(name = name.ifEmpty { "Liste ${i + 1}" }, url = url))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addOrUpdate(context: Context, name: String, url: String): List<SavedM3uSource> {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return getAll(context)
        val cleanName = name.trim().ifEmpty { cleanUrl }

        val current = getAll(context)
            .filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
            .toMutableList()
        current.add(0, SavedM3uSource(name = cleanName, url = cleanUrl))
        save(context, current)
        return current
    }

    private fun save(context: Context, list: List<SavedM3uSource>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject()
                    .put("name", item.name)
                    .put("url", item.url)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_M3U_LIST, arr.toString())
            .apply()
    }
}

object XtreamClient {
    suspend fun loadLiveChannels(
        serverUrl: String,
        username: String,
        password: String
    ): Result<List<ChannelItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = serverUrl.trim().removeSuffix("/")
            val user = username.trim()
            val pass = password.trim()

            require(
                base.startsWith("http://", ignoreCase = true) ||
                    base.startsWith("https://", ignoreCase = true)
            ) {
                "Geçerli bir Xtream sunucu adresi girin."
            }
            require(user.isNotEmpty() && pass.isNotEmpty()) {
                "Kullanıcı adı ve şifre zorunludur."
            }

            val authUrl = "$base/player_api.php?username=$user&password=$pass"
            val authJson = JSONObject(fetchText(authUrl))
            val userInfo = authJson.optJSONObject("user_info")
                ?: error("Kimlik doğrulama yanıtı okunamadı.")
            val status = userInfo.optString("status", "")
            if (status.isNotEmpty() && !status.equals("Active", ignoreCase = true)) {
                error("Hesap durumu aktif değil: $status")
            }

            val categoryMap = mutableMapOf<String, String>()
            val catsJson = fetchText("$base/player_api.php?username=$user&password=$pass&action=get_live_categories")
            runCatching {
                val catArr = JSONArray(catsJson)
                for (i in 0 until catArr.length()) {
                    val obj = catArr.optJSONObject(i) ?: continue
                    val id = obj.optString("category_id").trim()
                    val title = obj.optString("category_name").trim()
                    if (id.isNotEmpty() && title.isNotEmpty()) {
                        categoryMap[id] = title
                    }
                }
            }

            val streamsJson = fetchText("$base/player_api.php?username=$user&password=$pass&action=get_live_streams")
            val streamArr = JSONArray(streamsJson)
            val result = mutableListOf<ChannelItem>()

            for (i in 0 until streamArr.length()) {
                val obj = streamArr.optJSONObject(i) ?: continue
                val streamId = obj.opt("stream_id")?.toString()?.trim().orEmpty()
                if (streamId.isEmpty()) continue

                val name = obj.optString("name").trim().ifEmpty { "Kanal $streamId" }
                val logo = obj.optString("stream_icon").trim()
                val catId = obj.opt("category_id")?.toString()?.trim().orEmpty()
                val group = categoryMap[catId] ?: "CANLI TV"
                val streamUrl = "$base/live/$user/$pass/$streamId.m3u8"

                result.add(
                    ChannelItem(
                        title = name,
                        url = streamUrl,
                        group = group,
                        logo = logo
                    )
                )
            }

            require(result.isNotEmpty()) { "Xtream hesabında canlı kanal bulunamadı." }
            result
        }
    }

    private fun fetchText(targetUrl: String): String {
        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
        }
        try {
            val code = conn.responseCode
            require(code in 200..299) { "Sunucu hatası: HTTP $code" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
