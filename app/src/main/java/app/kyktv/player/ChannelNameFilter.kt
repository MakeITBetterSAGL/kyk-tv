package app.kyktv.player

internal class ChannelNameFilter(pattern: String) {
    private val value = pattern.trim()
    private val wildcards = charArrayOf('%', '*')
    private val segments = value.split(*wildcards).filter(String::isNotEmpty)
    private val anchoredStart = value.firstOrNull()?.let { it !in wildcards } ?: true
    private val anchoredEnd = value.lastOrNull()?.let { it !in wildcards } ?: true

    fun matches(name: String): Boolean {
        if (value.isEmpty()) return false
        if (value.none { it == '%' || it == '*' }) return name.contains(value, ignoreCase = true)
        if (segments.isEmpty()) return true

        var offset = 0
        var first = 0
        var last = segments.size
        var end = name.length
        if (anchoredStart) {
            if (!name.startsWith(segments.first(), ignoreCase = true)) return false
            offset = segments.first().length
            first++
        }
        if (anchoredEnd) {
            if (!name.endsWith(segments.last(), ignoreCase = true)) return false
            end -= segments.last().length
            last--
        }
        if (offset > end) return false
        for (i in first until last) {
            val found = name.indexOf(segments[i], offset, ignoreCase = true)
            if (found < 0 || found + segments[i].length > end) return false
            offset = found + segments[i].length
        }
        return true
    }
}
