package com.loreexe.spendy.util

/**
 * Confronto delle versioni `x.y.z` usate da `VERSION`, dai tag GitHub e da
 * `BuildConfig.VERSION_NAME`. Accetta il prefisso `v` dei tag.
 */
object Versions {
    data class Parsed(val major: Int, val minor: Int, val patch: Int) : Comparable<Parsed> {
        override fun compareTo(other: Parsed): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
    }

    private val pattern = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")

    fun parse(value: String): Parsed? {
        val match = pattern.matchEntire(value.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return Parsed(major, minor, patch)
    }

    fun isNewer(current: String, latest: String): Boolean {
        val currentVersion = parse(current) ?: return false
        val latestVersion = parse(latest) ?: return false
        return latestVersion > currentVersion
    }
}
