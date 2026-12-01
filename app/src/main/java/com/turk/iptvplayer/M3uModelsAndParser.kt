package com.turk.iptvplayer

const val DEFAULT_STARTUP_M3U_URL = "https://tv-list.serlanhocamtekno2023.workers.dev/"

data class ChannelItem(
    val title: String,
    val url: String,
    val group: String = "KATALOG",
    val logo: String = "",
    val userAgent: String? = null,
    val referer: String? = null,
    val isCatalogItem: Boolean = true,
    val catchupDays: Int = 1,
    val catchupSource: String? = null
)

data class CatalogGroup(
    val categoryName: String,
    val channels: List<ChannelItem>
)

data class QualityOption(
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val isAuto: Boolean = false
)

object M3uParser {
    fun parse(content: String): List<ChannelItem> {
        val result = mutableListOf<ChannelItem>()
        val lines = content.lines()

        var globalUserAgent: String? = null
        var globalReferer: String? = null
        var pendingExtinf: String? = null

        val groupRegex = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val logoRegex = Regex("tvg-logo=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val nameRegex = Regex("tvg-name=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val uaRegex = Regex("http-user-agent=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val refRegex = Regex("http-referrer=\"([^\"]*)\"|referer=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val catchupSourceRegex = Regex("catchup-source=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
        val catchupDaysRegex = Regex("catchup-days=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXT-X-USER-AGENT:", ignoreCase = true) -> {
                    globalUserAgent = line.substringAfter(":").trim().ifEmpty { null }
                }
                line.startsWith("#EXT-X-REFERER:", ignoreCase = true) -> {
                    globalReferer = line.substringAfter(":").trim().ifEmpty { null }
                }
                line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
                    globalUserAgent = line.substringAfter("=").trim().ifEmpty { globalUserAgent }
                }
                line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) -> {
                    globalReferer = line.substringAfter("=").trim().ifEmpty { globalReferer }
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingExtinf = line
                }
                !line.startsWith("#") && pendingExtinf != null -> {
                    val cleanUrl = line.substringBefore("|").trim()
                    if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
                        !cleanUrl.startsWith("https://", ignoreCase = true) &&
                        !cleanUrl.startsWith("rtmp://", ignoreCase = true) &&
                        !cleanUrl.startsWith("rtsp://", ignoreCase = true)
                    ) {
                        pendingExtinf = null
                        continue
                    }

                    val inlineUa = line.substringAfter("|", "")
                        .split("&")
                        .firstOrNull { it.startsWith("user-agent=", ignoreCase = true) }
                        ?.substringAfter("=", "")
                        ?.trim()
                        ?.ifEmpty { null }

                    val inlineRef = line.substringAfter("|", "")
                        .split("&")
                        .firstOrNull {
                            it.startsWith("referer=", ignoreCase = true) ||
                                it.startsWith("referrer=", ignoreCase = true)
                        }
                        ?.substringAfter("=", "")
                        ?.trim()
                        ?.ifEmpty { null }

                    val extinfUa = uaRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim()?.ifEmpty { null }
                    val refMatch = refRegex.find(pendingExtinf)
                    val extinfRef = (refMatch?.groupValues?.get(1)?.ifBlank { null }
                        ?: refMatch?.groupValues?.get(2)?.ifBlank { null })?.trim()

                    val group = groupRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim()
                        ?.ifEmpty { "KATALOG" } ?: "KATALOG"

                    val logo = logoRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim() ?: ""
                    val catchupSource = catchupSourceRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim()?.ifEmpty { null }
                    val parsedDays = catchupDaysRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim()?.toIntOrNull() ?: 1
                    val catchupDays = parsedDays.coerceAtLeast(1)

                    val titleFromComma = pendingExtinf.substringAfterLast(",", "").trim()
                    val titleFromTvg = nameRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim() ?: ""

                    val title = when {
                        titleFromComma.isNotEmpty() -> titleFromComma.removeSurrounding("\"")
                        titleFromTvg.isNotEmpty() -> titleFromTvg
                        else -> "Kanal"
                    }

                    result.add(
                        ChannelItem(
                            title = title,
                            url = cleanUrl,
                            group = group,
                            logo = logo,
                            userAgent = inlineUa ?: extinfUa ?: globalUserAgent,
                            referer = inlineRef ?: extinfRef ?: globalReferer,
                            isCatalogItem = true,
                            catchupDays = catchupDays,
                            catchupSource = catchupSource
                        )
                    )
                    pendingExtinf = null
                }
            }
        }
        return result
    }
}
