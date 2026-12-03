package com.shtv.player.data

import com.shtv.player.model.MainSection
import com.shtv.player.model.MediaItem

object M3uParser {

    private val logoRegex = Regex("""tvg-logo="([^"]*)"""")
    private val groupRegex = Regex("""group-title="([^"]*)"""")
    private val uaRegex = Regex("""http-user-agent="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val refRegex = Regex("""http-referrer="([^"]*)"""", RegexOption.IGNORE_CASE)

    fun parse(content: String): List<MediaItem> {
        val lines = content.lines()
        val result = mutableListOf<MediaItem>()

        var currentTitle = ""
        var currentLogo: String? = null
        var currentGroup = "Genel"
        var currentUa: String? = null
        var currentRef: String? = null
        var index = 1

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                currentLogo = logoRegex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                currentGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Genel"
                currentUa = uaRegex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                currentRef = refRegex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                currentTitle = line.substringAfterLast(",").trim().ifEmpty { "Kanal $index" }
            } else if (line.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
                val opt = line.removePrefix("#EXTVLCOPT:").trim()
                if (opt.startsWith("http-user-agent=", ignoreCase = true)) {
                    currentUa = opt.substringAfter("=").trim().takeIf { it.isNotBlank() }
                } else if (opt.startsWith("http-referrer=", ignoreCase = true)) {
                    currentRef = opt.substringAfter("=").trim().takeIf { it.isNotBlank() }
                }
            } else if (!line.startsWith("#")) {
                val section = detectMainSection(currentGroup, currentTitle, line)
                result.add(
                    MediaItem(
                        id = "${index}_${currentTitle.hashCode()}_${line.hashCode()}",
                        number = index,
                        title = currentTitle.ifEmpty { "Yayın $index" },
                        streamUrl = line,
                        logoUrl = currentLogo,
                        group = currentGroup,
                        section = section,
                        userAgent = currentUa,
                        referrer = currentRef
                    )
                )
                index++
                currentTitle = ""
                currentLogo = null
                currentGroup = "Genel"
                currentUa = null
                currentRef = null
            }
        }
        return result
    }

    private fun detectMainSection(group: String, title: String, url: String): MainSection {
        val text = "$group $title $url".lowercase()
        return when {
            listOf("radyo", "radio", " fm", "fm ").any { it in text } -> MainSection.RADIO
            listOf("spor", "sport", "bein", "s sport", "tivibu spor", "trt spor", "a spor", "maç", "futbol", "exxen spor", "nba", "ufc").any { it in text } -> MainSection.SPORTS
            listOf("film", "movie", "sinema", "cinema", "vod", "yeşilçam").any { it in text } -> MainSection.MOVIES
            listOf("dizi", "series", "sezon", "bölüm", "episode").any { it in text } -> MainSection.SERIES
            else -> MainSection.LIVE_TV
        }
    }
}
