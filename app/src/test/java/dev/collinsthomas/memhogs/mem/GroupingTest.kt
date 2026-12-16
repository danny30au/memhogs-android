package dev.collinsthomas.memhogs.mem

private val SAMPLE_PSS_DESC = Comparator<MeminfoParser.ProcessSample> { a, b ->
    b.pssKb.compareTo(a.pssKb)
}

private val GROUP_PSS_DESC = Comparator<ProcessGroup> { a, b ->
    b.pssKb.compareTo(a.pssKb)
}

data class ProcessGroup(
    val owner: String,
    val label: String,
    val isApp: Boolean,
    val pssKb: Long,
    val members: List<MeminfoParser.ProcessSample>,
)

fun groupByOwner(
    processes: List<MeminfoParser.ProcessSample>,
    hostPackageOfPid: Map<Int, String> = emptyMap(),
    appLabelOf: (String) -> String?,
): List<ProcessGroup> {
    if (processes.isEmpty()) return emptyList()

    val groups = HashMap<String, MutableGroup>(processes.size)
    val missCache = HashSet<String>()

    processLoop@ for (sample in processes) {
        val hostPkg = hostPackageOfPid[sample.pid]
        if (hostPkg != null) {
            val existingHost = groups[hostPkg]
            if (existingHost != null && existingHost.isApp) {
                existingHost.add(sample)
                continue@processLoop
            }
            if (hostPkg !in missCache) {
                val hostLabel = appLabelOf(hostPkg)
                if (hostLabel != null) {
                    addToGroup(groups, hostPkg, hostLabel, isApp = true, sample)
                    continue@processLoop
                }
                missCache.add(hostPkg)
            }
        }

        val rawName = sample.name
        val colon = rawName.indexOf(':')
        val base = if (colon > 0) rawName.substring(0, colon) else rawName
        val firstDot = base.indexOf('.')

        if (firstDot > 0) {
            val existingBase = groups[base]
            if (existingBase != null && existingBase.isApp) {
                existingBase.add(sample)
                continue@processLoop
            }
            if (base !in missCache) {
                val label = appLabelOf(base)
                if (label != null) {
                    addToGroup(groups, base, label, isApp = true, sample)
                    continue@processLoop
                }
                missCache.add(base)
            }

            // Walk dot-separated prefixes backwards, stopping before single-segment names (e.g. "android")
            var dot = base.lastIndexOf('.')
            while (dot > firstDot) {
                val prefix = base.substring(0, dot)
                val existingPrefix = groups[prefix]
                if (existingPrefix != null && existingPrefix.isApp) {
                    existingPrefix.add(sample)
                    continue@processLoop
                }
                if (prefix !in missCache) {
                    val label = appLabelOf(prefix)
                    if (label != null) {
                        addToGroup(groups, prefix, label, isApp = true, sample)
                        continue@processLoop
                    }
                    missCache.add(prefix)
                }
                dot = base.lastIndexOf('.', startIndex = dot - 1)
            }
        }

        addToGroup(groups, rawName, rawName, isApp = false, sample)
    }

    val result = ArrayList<ProcessGroup>(groups.size)
    for (group in groups.values) {
        result.add(group.toProcessGroup())
    }
    result.sortWith(GROUP_PSS_DESC)
    return result
}

private fun addToGroup(
    groups: HashMap<String, MutableGroup>,
    owner: String,
    label: String,
    isApp: Boolean,
    sample: MeminfoParser.ProcessSample,
) {
    val existing = groups[owner]
    if (existing != null) {
        existing.add(sample)
    } else {
        groups[owner] = MutableGroup(owner, label, isApp, sample)
    }
}

private class MutableGroup(
    val owner: String,
    val label: String,
    val isApp: Boolean,
    private val firstMember: MeminfoParser.ProcessSample,
) {
    var pssKb: Long = firstMember.pssKb
        private set

    private var extraMembers: ArrayList<MeminfoParser.ProcessSample>? = null

    fun add(sample: MeminfoParser.ProcessSample) {
        pssKb += sample.pssKb
        val list = extraMembers
        if (list == null) {
            extraMembers = ArrayList<MeminfoParser.ProcessSample>(4).apply {
                add(firstMember)
                add(sample)
            }
        } else {
            list.add(sample)
        }
    }

    fun toProcessGroup(): ProcessGroup {
        val list = extraMembers
        val sortedMembers = when {
            list == null -> listOf(firstMember)
            list.size == 2 -> {
                if (list[0].pssKb < list[1].pssKb) {
                    val tmp = list[0]
                    list[0] = list[1]
                    list[1] = tmp
                }
                list
            }
            else -> {
                list.sortWith(SAMPLE_PSS_DESC)
                list
            }
        }
        return ProcessGroup(
            owner = owner,
            label = label,
            isApp = isApp,
            pssKb = pssKb,
            members = sortedMembers,
        )
    }
}
