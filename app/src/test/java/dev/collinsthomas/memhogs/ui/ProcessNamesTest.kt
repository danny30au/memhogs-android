package dev.collinsthomas.memhogs.ui

fun nameWithinGroup(processName: String, owner: String): String {
    val prefixLen = owner.length
    return if (
        processName.length > prefixLen + 1 &&
        processName[prefixLen] == ':' &&
        processName.regionMatches(0, owner, 0, prefixLen)
    ) {
        processName.substring(prefixLen + 1)
    } else {
        processName
    }
}
