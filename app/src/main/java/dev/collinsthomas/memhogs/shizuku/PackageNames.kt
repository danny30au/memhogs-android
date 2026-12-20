package dev.collinsthomas.memhogs.shizuku

private const val MAX_PACKAGE_NAME_LENGTH = 255

@JvmInline
value class PackageName private constructor(val value: String) {
    companion object {
        fun parseOrNull(raw: String): PackageName? = if (isValidPackageName(raw)) PackageName(raw) else null

        fun parse(raw: String): PackageName = requireNotNull(parseOrNull(raw)) { "not a package name: $raw" }
    }
}

fun isValidPackageName(name: String): Boolean {
    val len = name.length
    if (len < 3 || len > MAX_PACKAGE_NAME_LENGTH || !isAsciiLetter(name[0])) return false

    var hasDot = false
    var expectLetter = false
    for (i in 1 until len) {
        val c = name[i]
        if (expectLetter) {
            if (!isAsciiLetter(c)) return false
            expectLetter = false
        } else if (c == '.') {
            hasDot = true
            expectLetter = true
        } else if (!isAsciiWordChar(c)) {
            return false
        }
    }
    return hasDot && !expectLetter
}

private fun isAsciiLetter(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z')

private fun isAsciiWordChar(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_'
