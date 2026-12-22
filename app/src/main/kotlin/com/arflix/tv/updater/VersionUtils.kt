package com.arflix.tv.updater

object VersionUtils {
    fun normalize(raw: String?): String =
        raw.orEmpty().trim().removePrefix("v").removePrefix("V")

    private val stable = Regex("[0-9]+(?:\\.[0-9]+){0,3}")
    private val installed = Regex("([0-9]+(?:\\.[0-9]+){0,3})(?:[-_][A-Za-z0-9.-]+)?")

    /** Only stable numeric release tags count as app updates. */
    fun isStableTag(raw: String?): Boolean = parseVersionParts(normalize(raw), false) != null

    private fun parseVersionParts(value: String, local: Boolean): List<Int>? {
        val numeric = if (local) installed.matchEntire(value)?.groupValues?.get(1)
            else value.takeIf { stable.matches(it) }
        return numeric?.split('.')?.map { it.toIntOrNull() ?: return null }
    }

    fun isRemoteNewer(remote: String?, local: String?): Boolean {
        val remoteParts = parseVersionParts(normalize(remote), false) ?: return false
        val localParts = parseVersionParts(normalize(local), true) ?: return false
        val max = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until max) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }
}
