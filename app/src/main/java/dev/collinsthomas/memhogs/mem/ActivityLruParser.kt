package dev.collinsthomas.memhogs.mem

object ActivityLruParser {

    private const val PER_USER_UID_RANGE = 100_000
    private const val FIRST_APP_UID = 10_000

    fun hostUidsOfIsolatedProcesses(text: String): Map<Int, Int> {
        val len = text.length
        if (len == 0) return emptyMap()

        var result: HashMap<Int, Int>? = null
        var pos = 0

        while (pos < len) {
            val slashU = text.indexOf("/u", pos)
            if (slashU < 0) break

            var i = slashU + 2
            val userStart = i
            var userId = 0
            var overflow = false
            while (i < len && text[i] in '0'..'9') {
                val digit = text[i] - '0'
                if (userId > (Int.MAX_VALUE - digit) / 10) {
                    overflow = true
                    break
                }
                userId = userId * 10 + digit
                i++
            }
            if (overflow || i == userStart || i >= len || text[i] != 'a') {
                pos = i
                continue
            }
            i++

            val appStart = i
            var appId = 0
            while (i < len && text[i] in '0'..'9') {
                val digit = text[i] - '0'
                if (appId > (Int.MAX_VALUE - digit) / 10) {
                    overflow = true
                    break
                }
                appId = appId * 10 + digit
                i++
            }
            if (overflow || i == appStart || i >= len || text[i] != 'i') {
                pos = i
                continue
            }
            i++

            val isoStart = i
            while (i < len && text[i] in '0'..'9') {
                i++
            }
            pos = i
            if (i == isoStart || (i < len && text[i] > ' ')) continue

            var tokenStart = slashU - 1
            while (tokenStart >= 0 && text[tokenStart] > ' ') {
                tokenStart--
            }

            var p = tokenStart + 1
            val pidStart = p
            var pid = 0
            while (p < slashU && text[p] in '0'..'9') {
                val digit = text[p] - '0'
                if (pid > (Int.MAX_VALUE - digit) / 10) {
                    overflow = true
                    break
                }
                pid = pid * 10 + digit
                p++
            }
            if (overflow || p == pidStart || p + 1 >= slashU || text[p] != ':') continue

            val map = result ?: HashMap<Int, Int>().also { result = it }
            map[pid] = hostUid(userId, appId)
        }

        return result ?: emptyMap()
    }

    private fun hostUid(userId: Int, appId: Int): Int =
        userId * PER_USER_UID_RANGE + FIRST_APP_UID + appId
}
