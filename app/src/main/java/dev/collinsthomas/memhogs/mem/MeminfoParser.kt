package dev.collinsthomas.memhogs.mem

object MeminfoParser {

    data class ProcessSample(val name: String, val pid: Int, val pssKb: Long)

    data class Snapshot(
        val totalRamKb: Long,
        val freeRamKb: Long,
        val usedRamKb: Long,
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
        b.pssKb.compareTo(a.pssKb)
    }

    private val EMPTY = Snapshot(
        totalRamKb = 0L,
        freeRamKb = 0L,
        usedRamKb = 0L,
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
                while (lineStart < rawEnd && text[lineStart].isWhitespace()) lineStart++
                var lineEnd = rawEnd
                while (lineEnd > lineStart && text[lineEnd - 1].isWhitespace()) lineEnd--

                if (lineStart == lineEnd) {
                    pos = if (nl < 0) len else nl + 1
                    break
                }
                if (text.regionMatches(lineStart, ANY_SECTION_HEADER_PREFIX, 0, ANY_SECTION_HEADER_PREFIX.length)) {
                    break
                }

                parseProcessLine(text, lineStart, lineEnd)?.let { sample ->
                    list.add(sample)
                    if (sample.pssKb > prevPss) isSorted = false
                    prevPss = sample.pssKb
                }

                pos = if (nl < 0) len else nl + 1
            }

            if (!isSorted) list.sortWith(SAMPLE_PSS_DESC)
            processes = list
        }

        // Jump straight past OOM adjustment & category sections to the RAM summary
        val totalLine = findTrimmedLineStartingWith(text, TOTAL_RAM_LABEL, pos)
            .let { if (it < 0 && pos > 0) findTrimmedLineStartingWith(text, TOTAL_RAM_LABEL, 0) else it }
        val totalRamKb = if (totalLine >= 0) parseFirstKbOnLine(text, totalLine + TOTAL_RAM_LABEL.length) else 0L

        val freeSearchStart = if (totalLine >= 0) totalLine else pos
        val freeLine = findTrimmedLineStartingWith(text, FREE_RAM_LABEL, freeSearchStart)
            .let { if (it < 0 && freeSearchStart > 0) findTrimmedLineStartingWith(text, FREE_RAM_LABEL, 0) else it }
        val freeRamKb = if (freeLine >= 0) parseFirstKbOnLine(text, freeLine + FREE_RAM_LABEL.length) else 0L

        val usedSearchStart = if (freeLine >= 0) freeLine else freeSearchStart
        val usedLine = findTrimmedLineStartingWith(text, USED_RAM_LABEL, usedSearchStart)
            .let { if (it < 0 && usedSearchStart > 0) findTrimmedLineStartingWith(text, USED_RAM_LABEL, 0) else it }
        val usedRamKb = if (usedLine >= 0) parseFirstKbOnLine(text, usedLine + USED_RAM_LABEL.length) else 0L

        val finalProcesses = processes ?: emptyList()
        if (finalProcesses.isEmpty() && totalRamKb == 0L && freeRamKb == 0L && usedRamKb == 0L) {
            return EMPTY
        }

        return Snapshot(
            totalRamKb = totalRamKb,
            freeRamKb = freeRamKb,
            usedRamKb = usedRamKb,
            processes = finalProcesses,
        )
    }

    private fun parseProcessLine(text: String, lineStart: Int, lineEnd: Int): ProcessSample? {
        if (text[lineEnd - 1] != ')') return null

        var i = lineStart
        var pssKb = 0L
        var hasDigit = false
        while (i < lineEnd) {
            val c = text[i]
            if (c in '0'..'9') {
                pssKb = pssKb * 10L + (c - '0')
                hasDigit = true
                i++
            } else if (c == ',') {
                i++
            } else {
                break
            }
        }
        if (!hasDigit || i + 1 >= lineEnd || text[i] != 'K' || text[i + 1] != ':') return null
        i += 2

        val afterColon = i
        while (i < lineEnd && text[i].isWhitespace()) i++
        if (i == afterColon || i >= lineEnd) return null
        val nameStart = i

        var searchFrom = nameStart + 1
        while (searchFrom < lineEnd) {
            val pidParen = text.indexOf(PID_TOKEN, searchFrom)
            if (pidParen < 0 || pidParen >= lineEnd) return null

            if (text[pidParen - 1].isWhitespace()) {
                var p = pidParen + PID_TOKEN.length
                val afterPidWord = p
                while (p < lineEnd && text[p].isWhitespace()) p++
                if (p > afterPidWord) {
                    val pidStart = p
                    var pid = 0
                    while (p < lineEnd && text[p] in '0'..'9') {
                        pid = pid * 10 + (text[p] - '0')
                        p++
                    }
                    if (p > pidStart) {
                        var hasEarlyCloseParen = false
                        for (k in p until lineEnd - 1) {
                            if (text[k] == ')') {
                                hasEarlyCloseParen = true
                                break
                            }
                        }
                        if (!hasEarlyCloseParen) {
                            var nameEnd = pidParen
                            while (nameEnd > nameStart && text[nameEnd - 1].isWhitespace()) nameEnd--
                            if (nameEnd > nameStart) {
                                return ProcessSample(
                                    name = text.substring(nameStart, nameEnd),
                                    pid = pid,
                                    pssKb = pssKb,
                                )
                            }
                        }
                    }
                }
            }
            searchFrom = pidParen + 1
        }
        return null
    }

    private fun findExactTrimmedLine(text: String, target: String): Int {
        val len = text.length
        var searchFrom = 0
        while (searchFrom < len) {
            val idx = text.indexOf(target, searchFrom)
            if (idx < 0) return -1

            var lineStart = idx - 1
            var leadingOnlyWs = true
            while (lineStart >= 0 && text[lineStart] != '\n') {
                if (!text[lineStart].isWhitespace()) {
                    leadingOnlyWs = false
                    break
                }
                lineStart--
            }

            if (leadingOnlyWs) {
                var after = idx + target.length
                var trailingOnlyWs = true
                while (after < len && text[after] != '\n') {
                    if (!text[after].isWhitespace()) {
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

    private fun findTrimmedLineStartingWith(text: String, prefix: String, startIndex: Int): Int {
        val len = text.length
        var searchFrom = startIndex
        while (searchFrom < len) {
            val idx = text.indexOf(prefix, searchFrom)
            if (idx < 0) return -1

            var i = idx - 1
            var leadingOnlyWs = true
            while (i >= 0 && text[i] != '\n') {
                if (!text[i].isWhitespace()) {
                    leadingOnlyWs = false
                    break
                }
                i--
            }
            if (leadingOnlyWs) return idx
            searchFrom = idx + prefix.length
        }
        return -1
    }

    private fun parseFirstKbOnLine(text: String, start: Int): Long {
        val len = text.length
        var i = start
        while (i < len && text[i] != '\n') {
            if (text[i] in '0'..'9') {
                var value = 0L
                while (i < len && text[i] != '\n') {
                    val c = text[i]
                    if (c in '0'..'9') {
                        value = value * 10L + (c - '0')
                        i++
                    } else if (c == ',') {
                        i++
                    } else {
                        break
                    }
                }
                if (i < len && text[i] == 'K') return value
            } else {
                i++
            }
        }
        return 0L
    }
}
