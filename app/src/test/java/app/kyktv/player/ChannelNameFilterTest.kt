package app.kyktv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelNameFilterTest {
    @Test
    fun matchesPlainTextAndMixedWildcardsWithoutCaseSensitivity() {
        assertTrue(ChannelNameFilter(" FHD ").matches("Sky Sport fhd HEVC"))
        assertTrue(ChannelNameFilter("%*FHD%*").matches("Sky Sport fhd HEVC"))
        assertFalse(ChannelNameFilter("%*FHD%*").matches("Sky Sport HD"))
        assertTrue(ChannelNameFilter("%Sky[_]%").matches("IT | Sky[_] FHD"))
        assertFalse(ChannelNameFilter("").matches("Canale"))
    }

    @Test
    fun honorsAnchorsAndDoesNotAllowSegmentsToOverlap() {
        assertTrue(ChannelNameFilter("Sky%HD").matches("SKY Sport FHD"))
        assertFalse(ChannelNameFilter("Sky%HD").matches("IT Sky Sport HD"))
        assertFalse(ChannelNameFilter("Sky%HD").matches("Sky Sport HD Extra"))
        assertFalse(ChannelNameFilter("AB%BC").matches("ABC"))
        assertTrue(ChannelNameFilter("AB%BC").matches("ABBC"))
    }
}
