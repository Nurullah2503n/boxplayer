package com.shtv.player.model

enum class MainSection(
    val title: String,
    val subtitle: String
) {
    LIVE_TV("CANLI TV", "Ulusal ve tematik canlı kanallar"),
    SPORTS("SPOR", "Canlı maç ve spor yayınları"),
    MOVIES("FİLMLER", "Sinema ve film arşivi"),
    SERIES("DİZİLER", "Diziler ve bölümler"),
    RADIO("RADYO", "Canlı radyo istasyonları"),
    FAVORITES("FAVORİLER", "Kaydedilen kanallar"),
    HISTORY("SON İZLENENLER", "Son açılan yayınlar")
}

data class MediaItem(
    val id: String,
    val number: Int,
    val title: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String = "Genel",
    val section: MainSection = MainSection.LIVE_TV,
    val userAgent: String? = null,
    val referrer: String? = null
)

enum class AspectMode(val label: String) {
    FIT("Sığdır"),
    FILL("Doldur"),
    ZOOM("Yakınlaştır")
}
