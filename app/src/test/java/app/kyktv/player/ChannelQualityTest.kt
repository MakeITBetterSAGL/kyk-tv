package app.kyktv.player

import org.junit.Assert.assertEquals
import org.junit.Test
import com.google.gson.JsonPrimitive

class ChannelQualityTest {
    @Test
    fun readsResolutionMetadataAndRegionPrefixedNames() {
        val groups = groupLiveChannels(listOf(
            Channel(1, "IT FHD Sky Sport Uno", "mixed"),
            Channel(2, "Sky Sport Uno", "mixed", resolution = JsonPrimitive("3840x2160"))
        ))
        assertEquals(listOf(ChannelQuality.FULL_HD, ChannelQuality.UHD), groups.getValue(1L).variants.map { it.quality })
    }

    @Test
    fun readsQualityFromCategoryAndUsesSharedEpgForAliases() {
        val groups = groupLiveChannels(
            listOf(
                Channel(1, "IT: Sky Sport Uno", "hd", epgChannelId = "SkySportUno.it"),
                Channel(2, "Sky Sport One [H.265]", "fhd", epgChannelId = "SKYSPORTUNO.IT"),
                Channel(3, "Sky Sport 24", "fhd", epgChannelId = "SkySportUno.it")
            ),
            listOf(Category("hd", "Sport HD"), Category("fhd", "Sport FHD"))
        )
        assertEquals(listOf(1L, 2L), groups.getValue(1L).variants.map { it.channel.id })
        assertEquals(listOf(ChannelQuality.HD, ChannelQuality.FULL_HD), groups.getValue(1L).variants.map { it.quality })
    }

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
