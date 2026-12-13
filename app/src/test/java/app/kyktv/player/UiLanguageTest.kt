package app.kyktv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLanguageTest {
    @Test
    fun languageMenuListsEveryLanguageOnceWithEnglishFirst() {
        assertEquals(UiLanguage.EN, UiLanguage.displayOrder.first())
        assertEquals(UiLanguage.entries.toSet(), UiLanguage.displayOrder.toSet())
        assertEquals(UiLanguage.entries.size, UiLanguage.displayOrder.size)
    }

    @Test
    fun additionalLanguagesHaveNavigationLabelsAndAnEnglishFallback() {
        assertTrue(localizedLabels.values.all { it.size == 11 })
        assertEquals("Configuración", translate("Impostazioni", UiLanguage.ES))
        assertEquals("Inställningar", translate("Impostazioni", UiLanguage.SV))
        assertEquals("Watch trailer", translate("Guarda trailer", UiLanguage.ZH))
    }
}
