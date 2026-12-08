package app.kyktv.player

import java.util.Locale

internal enum class ChannelQuality(val label: String, val minimumBitsPerSecond: Long) {
    AUTO("Automatica", 0), SD("SD", 0), HD("HD", 3_000_000), FULL_HD("Full HD", 6_000_000),
    UHD("4K", 18_000_000)
}

internal data class ChannelVariant(val channel: Channel, val quality: ChannelQuality)
internal data class ChannelGroup(val display: Channel, val variants: List<ChannelVariant>)

private val qualitySuffix = Regex(
    """(?i)(?:[\s|_:/-]+|\s*[\[(]\s*)(FULL[\s-]*HD|UHD|4K|2160P?|FHD|1080[PI]?|HD|720P?|SD|576[PI]?|480[PI]?)\s*[\])]?$"""
)

internal fun groupLiveChannels(channels: List<Channel>): Map<Long, ChannelGroup> {
    val candidates = channels.mapNotNull { channel ->
        val name = channel.name.orEmpty().trim()
        val match = qualitySuffix.find(name) ?: return@mapNotNull null
        val base = name.substring(0, match.range.first).trim()
        if (base.isBlank()) return@mapNotNull null
        val quality = when (match.groupValues[1].uppercase(Locale.ROOT).replace(Regex("[\\s-]+"), "")) {
            "UHD", "4K", "2160", "2160P" -> ChannelQuality.UHD
            "FULLHD", "FHD", "1080", "1080P", "1080I" -> ChannelQuality.FULL_HD
            "HD", "720", "720P" -> ChannelQuality.HD
            else -> ChannelQuality.SD
        }
        Triple(base, channel, quality)
    }
    return candidates.groupBy { it.first.lowercase(Locale.ROOT) }
        .values.filter { entries -> entries.map { it.third }.distinct().size > 1 }
        .associate { entries ->
            val first = entries.first()
            requireNotNull(first.second.id) to ChannelGroup(
                first.second.copy(name = first.first),
                entries.map { ChannelVariant(it.second, it.third) }
            )
        }
}

internal fun preferredVariant(
    qualities: List<ChannelQuality>, preference: ChannelQuality, estimate: Long
): Int {
    require(qualities.isNotEmpty())
    val limit = if (preference == ChannelQuality.AUTO) {
        ChannelQuality.entries.last { it.minimumBitsPerSecond <= estimate.coerceAtLeast(0L) }
    } else preference
    return qualities.indices.filter { qualities[it] <= limit }.maxByOrNull { qualities[it] }
        ?: qualities.indices.minBy { qualities[it] }
}
