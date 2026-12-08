package app.kyktv.player

import android.content.Context
import android.util.Base64
import java.security.MessageDigest

internal enum class AppTheme(val label: String) {
    DARK("Scuro"), LIGHT("Chiaro"), SYSTEM("Sistema")
}

internal enum class CategoryLayout(val label: String) {
    TOP("Orizzontali sopra"), RIGHT("Verticali a destra")
}

internal enum class RefreshInterval(val label: String, val intervalHours: Long) {
    MANUAL("Solo manuale", 0), ONE_HOUR("Ogni ora", 1), SIX_HOURS("Ogni 6 ore", 6),
    TWELVE_HOURS("Ogni 12 ore", 12), DAILY("Ogni 24 ore", 24)
}

internal class AppearancePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    var theme: AppTheme
        get() = AppTheme.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: AppTheme.DARK
        set(value) { preferences.edit().putString("theme", value.name).apply() }
}

internal class LibraryPreferences(context: Context, account: Account) {
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val accountKey = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(
            "${account.server}\n${account.username}".toByteArray(Charsets.UTF_8)
        ),
        Base64.URL_SAFE or Base64.NO_WRAP
    )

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

    var showChannelNumbers: Boolean
        get() = preferences.getBoolean("$accountKey/channel_numbers", false)
        set(value) { preferences.edit().putBoolean("$accountKey/channel_numbers", value).apply() }

    var categoryLayout: CategoryLayout
        get() = CategoryLayout.entries.firstOrNull { it.name == preferences.getString("$accountKey/layout", null) }
            ?: CategoryLayout.TOP
        set(value) { preferences.edit().putString("$accountKey/layout", value.name).apply() }

    var refreshInterval: RefreshInterval
        get() = RefreshInterval.entries.firstOrNull { it.name == preferences.getString("$accountKey/refresh", null) }
            ?: RefreshInterval.DAILY
        set(value) { preferences.edit().putString("$accountKey/refresh", value.name).apply() }
}
