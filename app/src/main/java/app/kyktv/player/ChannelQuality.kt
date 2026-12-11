package app.kyktv.player

import java.util.Locale

internal enum class ChannelQuality(val label: String, val minimumBitsPerSecond: Long) {
    AUTO("Automatica", 0), SD("SD", 0), HD("HD", 3_000_000), FULL_HD("Full HD", 6_000_000),
    UHD("4K", 18_000_000)
}

internal data class ChannelVariant(val channel: Channel, val quality: ChannelQuality)
internal data class ChannelGroup(val display: Channel, val variants: List<ChannelVariant>)

private const val QUALITY = "ULTRA[ -]*HD|FULL[ -]*HD|UHD|4K|2160P?|FHD|1080[PI]?|HD|720P?|SD|576[PI]?|480[PI]?"
private val qualitySuffix = Regex("(?i) ($QUALITY)(?: (?:HEVC|H ?26[45]|X ?26[45]|HDR10?|(?:25|30|50|60) ?FPS|10 ?BIT|DOLBY VISION))*$")
private val leadingQuality = Regex("(?i)^($QUALITY) ")
private val regionalQuality = Regex("(?i)^(?:IT|ITA|ITALIA|EN|UK|US|DE|FR|CH|ZA|ES|PT) ($QUALITY) ")
private val technicalTag = Regex("(?i)\\b(?:HEVC|H ?26[45]|X ?26[45]|HDR10?|(?:25|30|50|60) ?FPS|10 ?BIT|DOLBY VISION)\\b")
private val categoryQuality = Regex("(?i)\\b($QUALITY)\\b")
private val separatedQuality = Regex(
    "(?i)(?:[|:_(\\[/-]\\s*|\\s+)($QUALITY)(?=\\s*[:|_)/\\]-])"
)
private fun normalizedName(name: String) =
    name.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
private val numberedChannels = mapOf(
    "uno" to "1", "one" to "1", "due" to "2", "two" to "2", "tre" to "3", "three" to "3"
)
private fun canonicalName(name: String): String {
    val normalized = name.lowercase(Locale.ROOT).replace(Regex("^(?:it|ita|italia) "), "")
    val last = normalized.substringAfterLast(' ')
    return numberedChannels[last]?.let { normalized.dropLast(last.length) + it } ?: normalized
}

private data class Candidate(
    val name: String, val channel: Channel, val quality: ChannelQuality?, val epg: String?
)

internal fun groupLiveChannels(channels: List<Channel>, categories: List<Category> = emptyList()): Map<Long, ChannelGroup> {
    val categoryResolutions = categories.associate { it.id to qualityOf(categoryQuality.find(it.name.orEmpty())?.groupValues?.get(1)) }
    val candidates = channels.mapNotNull { channel ->
        val name = channel.name.orEmpty().trim()
        val normalized = normalizedName(name)
        val suffix = qualitySuffix.find(normalized)
        val leading = leadingQuality.find(normalized) ?: regionalQuality.find(normalized)
        val separated = separatedQuality.find(name)
        val match = suffix ?: leading ?: separated
        val base = when {
            suffix != null -> normalized.substring(0, suffix.range.first).trim()
            leading != null -> normalized.removeRange(requireNotNull(leading.groups[1]).range).trim()
            separated != null -> normalizedName(name.removeRange(separated.groups[1]!!.range))
            else -> normalized
        }.replace(technicalTag, " ").replace(Regex("(?i)\\bSKYSPORT\\b"), "Sky Sport")
            .replace(Regex(" +"), " ").trim()
        if (base.isBlank()) return@mapNotNull null
        val providedResolution = channel.resolution?.takeIf { it.isJsonPrimitive }?.asString
            ?.split('x', 'X', '×')?.lastOrNull()?.trim()
        val quality = qualityOf(providedResolution) ?: qualityOf(match?.groupValues?.get(1))
            ?: categoryResolutions[channel.categoryId]
        val epg = channel.epgChannelId?.trim()?.lowercase(Locale.ROOT)?.takeIf {
            it.any { character -> character.isLetter() || character in '1'..'9' } &&
                it !in setOf("null", "none", "n/a", "unknown", "undefined")
        }
        Candidate(base, channel, quality, epg)
    }
    val identifiers = candidates.groupBy { canonicalName(it.name) }.mapValues { (_, entries) ->
        entries.mapNotNull { it.epg }.distinct().singleOrNull()
    }
    return candidates.groupBy { item ->
        val name = canonicalName(item.name)
        val epg = identifiers[name]
        if (epg == null) "name:$name" else {
            // An EPG identifier can be shared, so keep numbered and regional feeds separate.
            val numbers = Regex("\\b\\d+\\b").findAll(name).joinToString(",") { it.value }
            val region = Regex("^(it|en|uk|us|de|fr|ch|za|es|pt) ").find(name)?.groupValues?.get(1).orEmpty()
            val skyFeed = Regex("\\bsky sport (.+)").find(name)?.groupValues?.get(1).orEmpty()
            "epg:$epg/$numbers/$region/$skyFeed"
        }
    }.values.mapNotNull { entries ->
        val variants = entries.map { ChannelVariant(it.channel, it.quality ?: ChannelQuality.SD) }
        if (variants.map { it.quality }.distinct().size <= 1) return@mapNotNull null
        val first = entries.first()
        requireNotNull(first.channel.id) to ChannelGroup(
            first.channel.copy(name = first.name, logo = entries.firstNotNullOfOrNull { it.channel.logo?.takeIf(String::isNotBlank) }),
            variants
        )
    }.toMap()
}

private fun qualityOf(value: String?): ChannelQuality? = when (
    value?.uppercase(Locale.ROOT)?.replace(Regex("[\\s-]+"), "")
) {
    "ULTRAHD", "UHD", "4K", "2160", "2160P" -> ChannelQuality.UHD
    "FULLHD", "FHD", "1080", "1080P", "1080I" -> ChannelQuality.FULL_HD
    "HD", "720", "720P" -> ChannelQuality.HD
    "SD", "576", "576P", "576I", "480", "480P", "480I" -> ChannelQuality.SD
    else -> null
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
