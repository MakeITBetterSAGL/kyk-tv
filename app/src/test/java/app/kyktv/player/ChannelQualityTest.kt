package app.kyktv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelQualityTest {
    @Test
    fun groupsSkySportWithoutMergingDifferentChannels() {
        val groups = groupLiveChannels(listOf(
            Channel(1, "IT: Sky Sport Uno HD", "league"),
            Channel(2, "IT | FHD | SkySport Uno", "league"),
            Channel(3, "IT - SKY SPORT UNO 4K HEVC", "ultra"),
            Channel(4, "IT | Sky Sport 24 HD", "league"),
            Channel(5, "IT: Sky Sport 24 FHD", "league")
        ))
        assertEquals(listOf(1L, 2L, 3L), groups.getValue(1L).variants.map { it.channel.id })
        assertEquals(listOf(4L, 5L), groups.getValue(4L).variants.map { it.channel.id })
    }

    @Test
    fun groupsOnlyMatchingNamesWithDistinctRecognizedResolutions() {
        val groups = groupLiveChannels(listOf(
            Channel(1, "Notizie HD", "1"),
            Channel(2, "Notizie (Full HD)", "2"),
            Channel(3, "Notizie Sport HD", "1"),
            Channel(4, "Cinema HD", "2"),
            Channel(5, "Cinema HD", "2"),
            Channel(6, "Documentari", "1")
        ))

        assertEquals(setOf(1L), groups.keys)
        val group = groups.getValue(1L)
        assertEquals("Notizie", group.display.name)
        assertEquals(listOf(ChannelQuality.HD, ChannelQuality.FULL_HD), group.variants.map { it.quality })
    }

    @Test
    fun selectsQualityByPreferenceOrAvailableBandwidth() {
        val available = listOf(ChannelQuality.UHD, ChannelQuality.SD, ChannelQuality.HD)
        assertEquals(1, preferredVariant(available, ChannelQuality.AUTO, 1_000_000))
        assertEquals(2, preferredVariant(available, ChannelQuality.AUTO, 5_000_000))
        assertEquals(0, preferredVariant(available, ChannelQuality.AUTO, 30_000_000))
        assertEquals(2, preferredVariant(available, ChannelQuality.FULL_HD, 30_000_000))
        assertEquals(1, preferredVariant(available, ChannelQuality.SD, 30_000_000))
    }
}
