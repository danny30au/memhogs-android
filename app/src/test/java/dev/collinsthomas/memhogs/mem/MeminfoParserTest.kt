package dev.collinsthomas.memhogs.mem

private const val PROCESS_SECTION_HEADER = "Total PSS by process:"
private const val PID_MARKER = " (pid "
private const val TOTAL_RAM_MARKER = "Total RAM:"
private const val FREE_RAM_MARKER = "Free RAM:"
private const val USED_RAM_MARKER = "Used RAM:"
private const val INITIAL_PROCESS_CAPACITY = 128

private val SAMPLE_PSS_DESC = Comparator<MeminfoParser.ProcessSample> { a, b ->
    b.pssKb.compareTo(a.pssKb)
}

object MeminfoParser {

    data class ProcessSample(
        val name: String,
        val pid: Int,
        val pssKb: Long,
    )

    data class Snapshot(
        val processes: List<ProcessSample>,
        val totalRamKb: Long,
        val freeRamKb: Long,
        val usedRamKb: Long,
    )

    private val EMPTY = Snapshot(
        processes = emptyList(),
        totalRamKb = 0L,
        freeRamKb = 0L,
        usedRamKb = 0L,
    )

    fun parse(output: String): Snapshot {
        val len = output.length
        if (len == 0) return EMPTY

        var pos = 0
        var processes: ArrayList<ProcessSample>? = null

        val sectionIdx = output.indexOf(PROCESS_SECTION_HEADER)
        if (sectionIdx >= 0) {
            val afterHeader = output.indexOf('\n', sectionIdx + PROCESS_SECTION_HEADER.length)
            if (afterHeader >= 0) {
                pos = afterHeader + 1
                val list = ArrayList<ProcessSample>(INITIAL_PROCESS_CAPACITY)
                var prevPss = Long.MAX_VALUE
                var isSorted = true

                while (pos < len) {
                    val nl = output.indexOf('\n', pos)
                    val lineEnd = if (nl < 0) len else nl
                    val contentEnd = if (lineEnd > pos && output[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd

                    var i = pos
                    while (i < contentEnd && output[i] == ' ') i++

                    // Blank line or non-indented header terminates the process section
                    if (i == contentEnd) {
                        pos = if (nl < 0) len else nl + 1
                        break
                    }
                    if (i == pos) break

                    // Parse PSS value (e.g. "354,123K:" or "354,123kB:")
                    var pssKb = 0L
                    var hasDigit = false
                    while (i < contentEnd) {
                        val c = output[i]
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

                    if (hasDigit) {
                        if (i < contentEnd && (output[i] == 'K' || output[i] == 'k')) {
                            i++
                            if (i < contentEnd && (output[i] == 'B' || output[i] == 'b')) i++
                        }
                        if (i < contentEnd && output[i] == ':') {
                            i++
                            while (i < contentEnd && output[i] == ' ') i++
                            val nameStart = i
                            val pidMarkerIdx = output.indexOf(PID_MARKER, nameStart)
                            if (pidMarkerIdx in (nameStart + 1) until contentEnd) {
                                var p = pidMarkerIdx + PID_MARKER.length
                                val pidStart = p
                                var pid = 0
                                while (p < contentEnd && output[p] in '0'..'9') {
                                    pid = pid * 10 + (output[p] - '0')
                                    p++
                                }
                                if (p > pidStart && (p == contentEnd || output[p] == ')' || output[p] == ' ')) {
                                    list.add(
                                        ProcessSample(
                                            name = output.substring(nameStart, pidMarkerIdx),
                                            pid = pid,
                                            pssKb = pssKb,
                                        ),
                                    )
                                    if (pssKb > prevPss) isSorted = false
                                    prevPss = pssKb
                                }
                            }
                        }
                    }

                    pos = if (nl < 0) len else nl + 1
                }

                if (!isSorted) list.sortWith(SAMPLE_PSS_DESC)
                processes = list
            }
        }

        // Jump directly over OOM adjustment and category sections to RAM totals
        var totalRamKb = 0L
        var freeRamKb = 0L
        var usedRamKb = 0L

        val totalIdx = output.indexOf(TOTAL_RAM_MARKER, pos)
        if (totalIdx >= 0) {
            totalRamKb = parseKbAfter(output, totalIdx + TOTAL_RAM_MARKER.length)
            val freeIdx = output.indexOf(FREE_RAM_MARKER, totalIdx + TOTAL_RAM_MARKER.length)
            if (freeIdx >= 0) {
                freeRamKb = parseKbAfter(output, freeIdx + FREE_RAM_MARKER.length)
            }
            val usedSearchStart = if (freeIdx >= 0) freeIdx + FREE_RAM_MARKER.length else totalIdx + TOTAL_RAM_MARKER.length
            val usedIdx = output.indexOf(USED_RAM_MARKER, usedSearchStart)
            if (usedIdx >= 0) {
                usedRamKb = parseKbAfter(output, usedIdx + USED_RAM_MARKER.length)
            }
        }

        val finalProcesses = processes ?: emptyList()
        if (finalProcesses.isEmpty() && totalRamKb == 0L && freeRamKb == 0L && usedRamKb == 0L) {
            return EMPTY
        }

        return Snapshot(
            processes = finalProcesses,
            totalRamKb = totalRamKb,
            freeRamKb = freeRamKb,
            usedRamKb = usedRamKb,
        )
    }

    private fun parseKbAfter(output: String, start: Int): Long {
        val len = output.length
        var i = start
        while (i < len && output[i] == ' ') i++
        var value = 0L
        while (i < len) {
            val c = output[i]
            if (c in '0'..'9') {
                value = value * 10L + (c - '0')
                i++
            } else if (c == ',') {
                i++
            } else {
                break
            }
        }
        return value
    }
}
