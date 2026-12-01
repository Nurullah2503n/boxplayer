package com.hiremco.iptv

data class ChannelItem(
    val title: String,
    val url: String,
    val group: String = "GENEL",
    val logo: String = "",
    val userAgent: String? = null,
    val referer: String? = null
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
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingExtinf = line
                }
                !line.startsWith("#") && pendingExtinf != null -> {
                    val group = groupRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim()
                        ?.ifEmpty { "GENEL" } ?: "GENEL"

                    val logo = logoRegex.find(pendingExtinf)?.groupValues?.get(1)?.trim() ?: ""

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
                            url = line,
                            group = group,
                            logo = logo,
                            userAgent = globalUserAgent,
                            referer = globalReferer
                        )
                    )
                    pendingExtinf = null
                }
            }
        }
        return result
    }
}
