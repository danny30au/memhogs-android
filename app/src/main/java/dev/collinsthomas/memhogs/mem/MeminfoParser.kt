package dev.collinsthomas.memhogs.mem

object MeminfoParser {

    data class ProcessSample(val name: String, val pid: Int, val pss: Kibibytes)

    data class Snapshot(
        val totalRam: Kibibytes,
        val freeRam: Kibibytes,
        val usedRam: Kibibytes,
        val processes: List<ProcessSample>,
    )

    private const val PROCESS_SECTION_HEADER = "Total PSS by process:"
    private const val ANY_SECTION_HEADER_PREFIX = "Total PSS by"
    private const val TOTAL_RAM_LABEL = "Total RAM:"
    private const val FREE_RAM_LABEL = "Free RAM:"
    private const val USED_RAM_LABEL = "Used RAM:"
    private const val PID_TOKEN = "(pid"
    private const val INITIAL_PROCESS_CAPACITY = 128

    private val SAMPLE_PSS_DESC = Comparator<ProcessSample> { a, b ->
        b.pss.value.compareTo(a.pss.value)
    }

    private val EMPTY = Snapshot(
        totalRam = Kibibytes.ZERO,
        freeRam = Kibibytes.ZERO,
        usedRam = Kibibytes.ZERO,
        processes = emptyList(),
    )

    fun parse(text: String): Snapshot {
        val len = text.length
        if (len == 0) return EMPTY

        var pos = 0
        var processes: ArrayList<ProcessSample>? = null

        val headerLineEnd = findExactTrimmedLine(text, PROCESS_SECTION_HEADER)
        if (headerLineEnd >= 0) {
            pos = if (headerLineEnd < len) headerLineEnd + 1 else len
            val list = ArrayList<ProcessSample>(INITIAL_PROCESS_CAPACITY)
            var prevPss = Long.MAX_VALUE
            var isSorted = true

            while (pos < len) {
                val nl = text.indexOf('\n', pos)
                val rawEnd = if (nl < 0) len else nl

                var lineStart = pos
                while (lineStart < rawEnd && isAsciiSpace(text[lineStart])) lineStart++
                var lineEnd = rawEnd
                while (lineEnd > lineStart && isAsciiSpace(text[lineEnd - 1])) lineEnd--

                if (lineStart == lineEnd) {
                    pos = if (nl < 0) len else nl + 1
                    break
                }
                if (text.regionMatches(lineStart, ANY_SECTION_HEADER_PREFIX, 0, ANY_SECTION_HEADER_PREFIX.length)) {
                    break
                }

                parseProcessLine(text, lineStart, lineEnd)?.let { sample ->
                    list.add(sample)
                    if (sample.pss.value > prevPss) isSorted = false
                    prevPss = sample.pss.value
                }

                pos = if (nl < 0) len else nl + 1
            }

            if (!isSorted) list.sortWith(SAMPLE_PSS_DESC)
            processes = list
        }

        val totalLine = findRamLabel(text, TOTAL_RAM_LABEL, pos)
        val totalRam = parseRamSummary(text, totalLine, TOTAL_RAM_LABEL.length)

        val freeSearchStart = if (totalLine >= 0) totalLine else pos
        val freeLine = findRamLabel(text, FREE_RAM_LABEL, freeSearchStart)
        val freeRam = parseRamSummary(text, freeLine, FREE_RAM_LABEL.length)

        val usedSearchStart = if (freeLine >= 0) freeLine else freeSearchStart
        val usedLine = findRamLabel(text, USED_RAM_LABEL, usedSearchStart)
        val usedRam = parseRamSummary(text, usedLine, USED_RAM_LABEL.length)

        val finalProcesses = processes ?: emptyList()
        val isEmptySummary = totalRam == Kibibytes.ZERO &&
            freeRam == Kibibytes.ZERO &&
            usedRam == Kibibytes.ZERO
        if (finalProcesses.isEmpty() && isEmptySummary) {
            return EMPTY
        }

        return Snapshot(
            totalRam = totalRam,
            freeRam = freeRam,
            usedRam = usedRam,
            processes = finalProcesses,
        )
    }

    private fun findRamLabel(text: String, label: String, preferredStart: Int): Int {
        val found = findTrimmedLineStartingWith(text, label, preferredStart, text.length)
        return if (found >= 0 || preferredStart == 0) {
            found
        } else {
            findTrimmedLineStartingWith(text, label, 0, preferredStart)
        }
    }

    private fun parseRamSummary(text: String, lineIdx: Int, labelLen: Int): Kibibytes =
        if (lineIdx >= 0) Kibibytes(parseFirstKbOnLine(text, lineIdx + labelLen)) else Kibibytes.ZERO

    private fun parseProcessLine(text: String, lineStart: Int, lineEnd: Int): ProcessSample? {
        if (text[lineEnd - 1] != ')') return null

        var i = lineStart
        var pssKb = 0L
        var hasDigit = false
        while (i < lineEnd) {
            val c = text[i]
            if (c in '0'..'9') {
                val digit = c - '0'
                if (pssKb > (Long.MAX_VALUE - digit) / 10L) return null
                pssKb = pssKb * 10L + digit
                hasDigit = true
                i++
            } else if (c == ',') {
                i++
            } else {
                break
            }
        }
        if (!hasDigit) return null

        while (i < lineEnd && text[i] == ' ') i++
        i = skipKbUnit(text, i, lineEnd)
        if (i < 0 || i >= lineEnd || text[i] != ':') return null
        i++

        val afterColon = i
        while (i < lineEnd && isAsciiSpace(text[i])) i++
        if (i == afterColon || i >= lineEnd) return null
        val nameStart = i

        var searchFrom = nameStart + 1
        while (searchFrom < lineEnd) {
            val pidParen = indexOfInRange(text, PID_TOKEN, searchFrom, lineEnd)
            if (pidParen < 0) return null

            if (isAsciiSpace(text[pidParen - 1])) {
                var p = pidParen + PID_TOKEN.length
                val afterPidWord = p
                while (p < lineEnd && isAsciiSpace(text[p])) p++
                if (p > afterPidWord) {
                    val pidStart = p
                    var pid = 0
                    var overflow = false
                    while (p < lineEnd && text[p] in '0'..'9') {
                        val digit = text[p] - '0'
                        if (pid > (Int.MAX_VALUE - digit) / 10) {
                            overflow = true
                            break
                        }
                        pid = pid * 10 + digit
                        p++
                    }
                    val validPidEnd = !overflow &&
                        p > pidStart &&
                        (p == lineEnd - 1 || text[p] == ')' || isAsciiSpace(text[p]))
                    if (validPidEnd && !containsChar(text, ')', p, lineEnd - 1)) {
                        var nameEnd = pidParen
                        while (nameEnd > nameStart && isAsciiSpace(text[nameEnd - 1])) nameEnd--
                        if (nameEnd > nameStart) {
                            return ProcessSample(
                                name = text.substring(nameStart, nameEnd),
                                pid = pid,
                                pss = Kibibytes(pssKb),
                            )
                        }
                    }
                }
            }
            searchFrom = pidParen + 1
        }
        return null
    }

    private fun skipKbUnit(text: String, start: Int, limit: Int): Int {
        if (start >= limit) return -1
        val unit = text[start]
        if (unit != 'K' && unit != 'k') return -1
        var next = start + 1
        if (next < limit && (text[next] == 'B' || text[next] == 'b')) next++
        return next
    }

    private fun indexOfInRange(text: String, token: String, start: Int, end: Int): Int {
        val tokenLen = token.length
        val maxStart = end - tokenLen
        if (start > maxStart) return -1
        val firstChar = token[0]
        var i = start
        while (i <= maxStart) {
            if (text[i] == firstChar && text.regionMatches(i, token, 0, tokenLen)) return i
            i++
        }
        return -1
    }

    private fun containsChar(text: String, target: Char, start: Int, end: Int): Boolean {
        for (k in start until end) {
            if (text[k] == target) return true
        }
        return false
    }

    private fun findExactTrimmedLine(text: String, target: String): Int {
        val len = text.length
        var searchFrom = 0
        while (searchFrom < len) {
            val idx = text.indexOf(target, searchFrom)
            if (idx < 0) return -1

            if (hasOnlyLeadingSpacesOnLine(text, idx)) {
                var after = idx + target.length
                var trailingOnlyWs = true
                while (after < len && text[after] != '\n') {
                    if (!isAsciiSpace(text[after])) {
                        trailingOnlyWs = false
                        break
                    }
                    after++
                }
                if (trailingOnlyWs) return after
            }

            searchFrom = idx + target.length
        }
        return -1
    }

    private fun findTrimmedLineStartingWith(text: String, prefix: String, startIndex: Int, endIndex: Int): Int {
        var searchFrom = startIndex
        while (searchFrom < endIndex) {
            val idx = text.indexOf(prefix, searchFrom)
            if (idx < 0 || idx >= endIndex) return -1

            if (hasOnlyLeadingSpacesOnLine(text, idx)) return idx
            searchFrom = idx + prefix.length
        }
        return -1
    }

    private fun hasOnlyLeadingSpacesOnLine(text: String, index: Int): Boolean {
        var i = index - 1
        while (i >= 0 && text[i] != '\n') {
            if (!isAsciiSpace(text[i])) return false
            i--
        }
        return true
    }

    private fun parseFirstKbOnLine(text: String, start: Int): Long {
        val len = text.length
        var i = start
        while (i < len && text[i] != '\n') {
            if (text[i] in '0'..'9') {
                var value = 0L
                var overflow = false
                while (i < len && text[i] != '\n') {
                    val c = text[i]
                    if (c in '0'..'9') {
                        val digit = c - '0'
                        if (value > (Long.MAX_VALUE - digit) / 10L) {
                            overflow = true
                        } else {
                            value = value * 10L + digit
                        }
                        i++
                    } else if (c == ',') {
                        i++
                    } else {
                        break
                    }
                }
                while (i < len && text[i] == ' ') i++
                if (!overflow && skipKbUnit(text, i, len) >= 0) return value
            } else {
                i++
            }
        }
        return 0L
    }

    private fun isAsciiSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\r'
}
