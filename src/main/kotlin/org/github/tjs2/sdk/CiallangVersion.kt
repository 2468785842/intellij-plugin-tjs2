package org.github.tjs2.sdk

/**
 * The subset of semantic versioning used by Ciallang releases:
 * `major.minor.patch` with an optional `-prerelease` suffix.
 */
data class CiallangVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: String? = null,
) : Comparable<CiallangVersion> {

    override fun compareTo(other: CiallangVersion): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        if (prerelease == null) return if (other.prerelease == null) 0 else 1
        if (other.prerelease == null) return -1

        val left = prerelease.split('.')
        val right = other.prerelease.split('.')
        for (index in 0 until maxOf(left.size, right.size)) {
            if (index >= left.size) return -1
            if (index >= right.size) return 1
            val leftPart = left[index]
            val rightPart = right[index]
            val leftNumber = leftPart.toIntOrNull()
            val rightNumber = rightPart.toIntOrNull()
            val result = when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> leftPart.compareTo(rightPart)
            }
            if (result != 0) return result
        }
        return 0
    }

    override fun toString(): String =
        "$major.$minor.$patch" + if (prerelease == null) "" else "-$prerelease"

    companion object {
        private val VERSION_PATTERN =
            Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?$""")

        fun parse(value: String): CiallangVersion? {
            val match = VERSION_PATTERN.matchEntire(value.trim()) ?: return null
            val prerelease = match.groupValues[4].takeIf { it.isNotEmpty() }
            return CiallangVersion(
                major = match.groupValues[1].toIntOrNull() ?: return null,
                minor = match.groupValues[2].toIntOrNull() ?: return null,
                patch = match.groupValues[3].toIntOrNull() ?: return null,
                prerelease = prerelease,
            )
        }
    }
}
