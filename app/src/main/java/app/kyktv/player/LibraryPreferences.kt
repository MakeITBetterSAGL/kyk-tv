package app.kyktv.player

import android.content.Context
import android.util.Base64
import java.security.MessageDigest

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
}
