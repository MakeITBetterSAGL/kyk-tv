package app.kyktv.player

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.security.MessageDigest

internal enum class AppTheme(val label: String) {
    DARK("Scuro"), DIM("Intermedio"), LIGHT("Chiaro"), SYSTEM("Sistema")
}

internal enum class ThemeColor(val label: String, val darkAccent: Long, val lightAccent: Long) {
    BLUE("Blu", 0xFFAEC6F2, 0xFF3F5E91), GREEN("Verde", 0xFFA7C7BD, 0xFF356457),
    YELLOW("Giallo", 0xFFF2D792, 0xFF6C561D), PINK("Rosa soft", 0xFFE9BCCD, 0xFF854B62),
    INDIGO("Indaco", 0xFFBDC4FA, 0xFF494F95), VIOLET("Viola", 0xFFD6BAF2, 0xFF684582),
    LAVENDER("Lavanda", 0xFFDCCBF1, 0xFF6B547F), TEAL("Petrolio", 0xFF9FD4DB, 0xFF286270),
    TURQUOISE("Turchese", 0xFF83DED4, 0xFF17685F), MINT("Menta", 0xFFB1DEBE, 0xFF376747),
    OLIVE("Oliva", 0xFFCDD49A, 0xFF515D29), AMBER("Ambra", 0xFFF1CB90, 0xFF78501C),
    CORAL("Corallo", 0xFFF4B4AA, 0xFF8A4439), COPPER("Rame", 0xFFDFB19B, 0xFF804C36)
}

internal enum class InterfaceSize(val label: String, val scale: Float) {
    SMALL("Piccolo", .85f), COMPACT("Compatto", .93f), NORMAL("Normale", 1f), LARGE("Grande", 1.12f)
}

internal enum class InterfaceFont(val label: String, val family: String?) {
    SYSTEM("Predefinito", null), CONDENSED("Condensato", "sans-serif-condensed"),
    MEDIUM("Medio", "sans-serif-medium"), LIGHT("Leggero", "sans-serif-light"),
    BOLD("Nero", "sans-serif-black"), SERIF("Con grazie", "serif"),
    MONO("Monospaziato", "monospace"), SERIF_MONO("Monospaziato con grazie", "serif-monospace"),
    SMALL_CAPS("Maiuscoletto", "sans-serif-smallcaps"), CASUAL("Informale", "casual")
}

internal enum class CategoryLayout(val label: String) {
    TOP("Orizzontali sopra"), RIGHT("Verticali a destra"), LEFT("Verticali a sinistra"), ACCORDION("Fisarmonica")
}

internal enum class RefreshInterval(val label: String, val intervalHours: Long) {
    MANUAL("Solo manuale", 0), ONE_HOUR("Ogni ora", 1), SIX_HOURS("Ogni 6 ore", 6),
    TWELVE_HOURS("Ogni 12 ore", 12), DAILY("Ogni 24 ore", 24)
}

internal enum class LiveBufferProfile(val label: String, val startMs: Int, val rebufferMs: Int) {
    FAST("Avvio rapido", 750, 1_500),
    BALANCED("Bilanciato", 0, 0),
    STABLE("Più stabile", 4_000, 7_000)
}

internal class AppearancePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val currentTheme = mutableStateOf(
        AppTheme.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: AppTheme.DARK
    )
    private val currentColor = mutableStateOf(
        ThemeColor.entries.firstOrNull { it.name == preferences.getString("color", null) } ?: ThemeColor.GREEN
    )
    private val currentSize = mutableStateOf(
        InterfaceSize.entries.firstOrNull { it.name == preferences.getString("size", null) } ?: InterfaceSize.NORMAL
    )
    private val currentTextSize = mutableStateOf(
        InterfaceSize.entries.firstOrNull { it.name == preferences.getString("text_size", null) } ?: currentSize.value
    )
    private val currentLanguage = mutableStateOf(
        UiLanguage.entries.firstOrNull { it.tag == preferences.getString("language", null) } ?: UiLanguage.IT
    )
    private val currentFont = mutableStateOf(
        InterfaceFont.entries.firstOrNull { it.name == preferences.getString("font", null) } ?: InterfaceFont.SYSTEM
    )

    var launchOnBoot by mutableStateOf(preferences.getBoolean("launch_on_boot", false))
        private set

    fun setBootLaunch(enabled: Boolean) {
        preferences.edit().putBoolean("launch_on_boot", enabled).apply()
        launchOnBoot = enabled
    }

    var font: InterfaceFont
        get() = currentFont.value
        set(value) {
            currentFont.value = value
            preferences.edit().putString("font", value.name).apply()
        }

    var language: UiLanguage
        get() = currentLanguage.value
        set(value) {
            currentLanguage.value = value
            preferences.edit().putString("language", value.tag).apply()
        }

    var theme: AppTheme
        get() = currentTheme.value
        set(value) {
            currentTheme.value = value
            preferences.edit().putString("theme", value.name).apply()
        }

    var color: ThemeColor
        get() = currentColor.value
        set(value) {
            currentColor.value = value
            preferences.edit().putString("color", value.name).apply()
        }

    var size: InterfaceSize
        get() = currentSize.value
        set(value) {
            currentSize.value = value
            preferences.edit().putString("size", value.name).putString("text_size", textSize.name).apply()
        }

    var textSize: InterfaceSize
        get() = currentTextSize.value
        set(value) {
            currentTextSize.value = value
            preferences.edit().putString("text_size", value.name).apply()
        }
}

internal class LibraryPreferences(context: Context, account: Account) {
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    val accountKey = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(
            "${account.server}\n${account.username}".toByteArray(Charsets.UTF_8)
        ),
        Base64.URL_SAFE or Base64.NO_WRAP
    )

    fun registerLiveCategories(ids: Set<String>): Set<String> {
        val hidden = hidden(CatalogSection.LIVE)
        if (ids.isEmpty()) return hidden

        val knownKey = "$accountKey/known_live_categories"
        val known = preferences.getStringSet(knownKey, null)
        if (known != null && known.containsAll(ids)) return hidden

        val updated = if (known == null) hidden else hidden + (ids - known)
        preferences.edit()
            .putStringSet(knownKey, known.orEmpty() + ids)
            .putStringSet("$accountKey/${CatalogSection.LIVE.name}", updated)
            .apply()
        return updated
    }

    fun hidden(section: CatalogSection): Set<String> =
        preferences.getStringSet("$accountKey/${section.name}", emptySet()).orEmpty().toSet()

    fun setHidden(section: CatalogSection, ids: Set<String>) {
        preferences.edit().putStringSet("$accountKey/${section.name}", ids).apply()
    }

    fun enabled(section: CatalogSection): Boolean =
        section == CatalogSection.LIVE || preferences.getBoolean("$accountKey/${section.name}/enabled", true)

    fun setEnabled(section: CatalogSection, enabled: Boolean) {
        preferences.edit().putBoolean("$accountKey/${section.name}/enabled", enabled).apply()
    }

    var liveCategoryOrder: List<String>
        get() = preferences.getString("$accountKey/live_category_order", null)?.let { value ->
            runCatching {
                val ids = org.json.JSONArray(value)
                List(ids.length()) { ids.getString(it) }
            }.getOrDefault(emptyList())
        }.orEmpty()
        set(value) {
            preferences.edit().putString("$accountKey/live_category_order", org.json.JSONArray(value).toString()).apply()
        }

    var liveBufferProfile: LiveBufferProfile
        get() = LiveBufferProfile.entries.firstOrNull {
            it.name == preferences.getString("$accountKey/live_buffer_profile", null)
        } ?: LiveBufferProfile.BALANCED
        set(value) { preferences.edit().putString("$accountKey/live_buffer_profile", value.name).apply() }

    var showSubtitles: Boolean
        get() = preferences.getBoolean("$accountKey/subtitles", true)
        set(value) { preferences.edit().putBoolean("$accountKey/subtitles", value).apply() }

    var showChannelNumbers: Boolean
        get() = preferences.getBoolean("$accountKey/channel_numbers", false)
        set(value) { preferences.edit().putBoolean("$accountKey/channel_numbers", value).apply() }

    var showChannelLogos: Boolean
        get() = preferences.getBoolean("$accountKey/channel_logos", true)
        set(value) { preferences.edit().putBoolean("$accountKey/channel_logos", value).apply() }

    var thinButtons: Boolean
        get() = preferences.getBoolean("$accountKey/thin_buttons", false)
        set(value) { preferences.edit().putBoolean("$accountKey/thin_buttons", value).apply() }

    fun columns(section: CatalogSection): Int = preferences.getInt("$accountKey/columns/${section.name}", 3).coerceIn(1, 6)

    fun setColumns(section: CatalogSection, count: Int) {
        preferences.edit().putInt("$accountKey/columns/${section.name}", count.coerceIn(1, 6)).apply()
    }

    var disabledChannelFilters: Set<String>
        get() = preferences.getStringSet("$accountKey/disabled_channel_filters", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet("$accountKey/disabled_channel_filters", value).apply() }

    fun exportChannelFilters() = org.json.JSONObject()
        .put("hide", org.json.JSONArray(channelFilters.sorted()))
        .put("disabled", org.json.JSONArray(disabledChannelFilters.sorted()))
        .put("strip", org.json.JSONArray(channelTextFilters.sorted()))

    fun importChannelFilters(payload: org.json.JSONObject) {
        fun rules(key: String): Set<String> {
            val values = payload.getJSONArray(key)
            return (0 until values.length()).map { index ->
                val value = values.get(index)
                require(value is String && value.isNotBlank() && value.length <= 120)
                value
            }.toSet()
        }
        val hidden = rules("hide")
        val stripped = rules("strip")
        val disabled = if (payload.has("disabled")) rules("disabled").intersect(hidden) else emptySet()
        preferences.edit().putStringSet("$accountKey/channel_filters", hidden)
            .putStringSet("$accountKey/channel_text_filters", stripped)
            .putStringSet("$accountKey/disabled_channel_filters", disabled).apply()
    }

    var channelTextFilters: Set<String>
        get() = preferences.getStringSet("$accountKey/channel_text_filters", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet("$accountKey/channel_text_filters", value).apply() }

    fun saveChannelFilterRules(rules: Set<String>, disabled: Set<String>) {
        preferences.edit().putStringSet("$accountKey/channel_filters", rules)
            .putStringSet("$accountKey/disabled_channel_filters", disabled).apply()
    }

    var channelFilters: Set<String>
        get() = preferences.getStringSet("$accountKey/channel_filters", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet("$accountKey/channel_filters", value).apply() }

    var epgEnabled: Boolean
        get() = preferences.getBoolean("$accountKey/epg_enabled", true)
        set(value) { preferences.edit().putBoolean("$accountKey/epg_enabled", value).apply() }

    var epgLimit: Int
        get() = preferences.getInt("$accountKey/epg_limit", 8)
        set(value) { preferences.edit().putInt("$accountKey/epg_limit", value).apply() }

    var categoryLayout: CategoryLayout
        get() = CategoryLayout.entries.firstOrNull { it.name == preferences.getString("$accountKey/layout", null) }
            ?: CategoryLayout.TOP
        set(value) { preferences.edit().putString("$accountKey/layout", value.name).apply() }

    var refreshInterval: RefreshInterval
        get() = RefreshInterval.entries.firstOrNull { it.name == preferences.getString("$accountKey/refresh", null) }
            ?: RefreshInterval.DAILY
        set(value) { preferences.edit().putString("$accountKey/refresh", value.name).apply() }

    var groupChannels: Boolean
        get() = preferences.getBoolean("$accountKey/group_channels", true)
        set(value) { preferences.edit().putBoolean("$accountKey/group_channels", value).apply() }

    var quality: ChannelQuality
        get() = ChannelQuality.entries.firstOrNull { it.name == preferences.getString("$accountKey/quality", null) }
            ?: ChannelQuality.AUTO
        set(value) { preferences.edit().putString("$accountKey/quality", value.name).apply() }
}
