package dev.collinsthomas.memhogs.mem

private const val PER_USER_RANGE = 100_000
private const val FIRST_APPLICATION_UID = 10_000

object ActivityLruParser {

    fun hostUidsOfIsolatedProcesses(output: String): Map<Int, Int> {
        val len = output.length
        if (len == 0) return emptyMap()

        var result: HashMap<Int, Int>? = null
        var pos = 0

        while (pos < len) {
            val slashU = output.indexOf("/u", pos)
            if (slashU < 0) break

            var i = slashU + 2
            val userStart = i
            var userId = 0
            while (i < len && output[i] in '0'..'9') {
                userId = userId * 10 + (output[i] - '0')
                i++
            }
            if (i == userStart || i >= len || output[i] != 'a') {
                pos = i
                continue
            }
            i++ // skip 'a'

            val appStart = i
            var appId = 0
            while (i < len && output[i] in '0'..'9') {
                appId = appId * 10 + (output[i] - '0')
                i++
            }
            if (i == appStart || i >= len || output[i] != 'i') {
                pos = i
                continue
            }
            i++ // skip 'i'

            val isoStart = i
            while (i < len && output[i] in '0'..'9') {
                i++
            }
            if (i == isoStart || (i < len && output[i] > ' ')) {
                pos = i
                continue
            }
            pos = i

            // Walk backwards to the start of the "<pid>:<processName>/u..." token
            var tokenStart = slashU - 1
            while (tokenStart >= 0 && output[tokenStart] > ' ') {
                tokenStart--
            }
            tokenStart++

            var p = tokenStart
            var pid = 0
            while (p < slashU && output[p] in '0'..'9') {
                pid = pid * 10 + (output[p] - '0')
                p++
            }
            if (p == tokenStart || p >= slashU || output[p] != ':') continue

            val map = result ?: HashMap<Int, Int>().also { result = it }
            map[pid] = userId * PER_USER_RANGE + FIRST_APPLICATION_UID + appId
        }

        return result ?: emptyMap()
    }
}
