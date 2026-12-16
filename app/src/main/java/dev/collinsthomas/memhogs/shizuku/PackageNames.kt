package dev.collinsthomas.memhogs.shizuku

fun isValidPackageName(name: String): Boolean {
    val len = name.length
    if (len < 3 || !isAsciiLetter(name[0])) return false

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

private fun isAsciiLetter(c: Char): Boolean =
    (c in 'a'..'z') || (c in 'A'..'Z')

private fun isAsciiWordChar(c: Char): Boolean =
    (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '_'
