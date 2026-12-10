package app.kyktv.player

import java.util.Locale

internal enum class ChannelQuality(val label: String, val minimumBitsPerSecond: Long) {
    AUTO("Automatica", 0), SD("SD", 0), HD("HD", 3_000_000), FULL_HD("Full HD", 6_000_000),
    UHD("4K", 18_000_000)
}

internal data class ChannelVariant(val channel: Channel, val quality: ChannelQuality)
internal data class ChannelGroup(val display: Channel, val variants: List<ChannelVariant>)

private const val QUALITY = "FULL[ -]*HD|UHD|4K|2160P?|FHD|1080[PI]?|HD|720P?|SD|576[PI]?|480[PI]?"
private val qualitySuffix = Regex("(?i) (?:($QUALITY))(?: (?:HEVC|H265|H264|HDR|50FPS|60FPS|X265))*$")
private val leadingQuality = Regex("(?i)^($QUALITY) ")
private val separatedQuality = Regex(
    "(?i)(?:[|:_(\\[/-]\\s*|\\s+)($QUALITY)(?=\\s*[:|_)/\\]-])"
)
private fun normalizedName(name: String) =
    name.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

internal fun groupLiveChannels(channels: List<Channel>): Map<Long, ChannelGroup> {
    val candidates = channels.mapNotNull { channel ->
        val name = channel.name.orEmpty().trim()
        val normalized = normalizedName(name)
        val suffix = qualitySuffix.find(normalized)
        val leading = leadingQuality.find(normalized)
        val separated = separatedQuality.find(name)
        val match = suffix ?: leading ?: separated
        val base = when {
            suffix != null -> normalized.substring(0, suffix.range.first).trim()
            leading != null -> normalized.substring(leading.range.last + 1).trim()
            separated != null -> normalizedName(name.removeRange(separated.groups[1]!!.range))
            else -> normalized
        }.replace(Regex("(?i)\\bSKYSPORT\\b"), "Sky Sport")
        if (base.isBlank()) return@mapNotNull null
        val quality = when (match?.groupValues?.get(1)?.uppercase(Locale.ROOT)?.replace(Regex("[\\s-]+"), "")) {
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
            first.second.copy(name = first.first, logo = entries.firstNotNullOfOrNull { it.second.logo?.takeIf(String::isNotBlank) }),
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
