package dev.collinsthomas.memhogs.mem

private const val HELPER_PROCESS_SEPARATOR = ':'
private const val PACKAGE_SEGMENT_SEPARATOR = '.'

private val SAMPLE_PSS_DESC = Comparator<MeminfoParser.ProcessSample> { a, b ->
    b.pss.value.compareTo(a.pss.value)
}

private val GROUP_PSS_DESC = Comparator<AppGroup> { a, b ->
    b.pss.value.compareTo(a.pss.value)
}

data class AppGroup(
    val owner: String,
    val label: String,
    val isApp: Boolean,
    val pss: Kibibytes,
    val members: List<MeminfoParser.ProcessSample>,
)

fun groupByOwner(
    processes: List<MeminfoParser.ProcessSample>,
    hostPackageOfPid: Map<Int, String> = emptyMap(),
    appLabelOf: (String) -> String?,
): List<AppGroup> {
    if (processes.isEmpty()) return emptyList()

    val groups = HashMap<String, MutableGroup>((processes.size * 4) / 3 + 1)
    val missCache = HashSet<String>()

    processLoop@ for (sample in processes) {
        val hostPkg = hostPackageOfPid[sample.pid]
        if (hostPkg != null) {
            val existingHost = groups[hostPkg]
            if (existingHost != null) {
                existingHost.add(sample)
            } else {
                val hostLabel = if (hostPkg in missCache) {
                    null
                } else {
                    appLabelOf(hostPkg).also { if (it == null) missCache.add(hostPkg) }
                }
                groups[hostPkg] = MutableGroup(
                    owner = hostPkg,
                    label = hostLabel ?: hostPkg,
                    isApp = hostLabel != null,
                    firstMember = sample,
                )
            }
            continue@processLoop
        }

        val rawName = sample.name
        val colon = rawName.indexOf(HELPER_PROCESS_SEPARATOR)
        val base = if (colon >= 0) rawName.substring(0, colon) else rawName
        val firstDot = base.indexOf(PACKAGE_SEGMENT_SEPARATOR)

        if (firstDot > 0) {
            val existingBase = groups[base]
            if (existingBase != null && existingBase.isApp) {
                existingBase.add(sample)
                continue@processLoop
            }
            if (base !in missCache) {
                val label = appLabelOf(base)
                if (label != null) {
                    putAppSample(groups, existingBase, base, label, sample)
                    continue@processLoop
                }
                missCache.add(base)
            }

            var dot = base.lastIndexOf(PACKAGE_SEGMENT_SEPARATOR)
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
                        putAppSample(groups, existingPrefix, prefix, label, sample)
                        continue@processLoop
                    }
                    missCache.add(prefix)
                }
                dot = base.lastIndexOf(PACKAGE_SEGMENT_SEPARATOR, startIndex = dot - 1)
            }
        }

        val existingDaemon = groups[base]
        if (existingDaemon != null) {
            existingDaemon.add(sample)
        } else {
            groups[base] = MutableGroup(owner = base, label = base, isApp = false, firstMember = sample)
        }
    }

    val result = ArrayList<AppGroup>(groups.size)
    for (group in groups.values) {
        result.add(group.toAppGroup())
    }
    result.sortWith(GROUP_PSS_DESC)
    return result
}

private fun putAppSample(
    groups: HashMap<String, MutableGroup>,
    existing: MutableGroup?,
    owner: String,
    label: String,
    sample: MeminfoParser.ProcessSample,
) {
    if (existing != null) {
        existing.add(sample)
    } else {
        groups[owner] = MutableGroup(owner = owner, label = label, isApp = true, firstMember = sample)
    }
}

private class MutableGroup(
    val owner: String,
    val label: String,
    val isApp: Boolean,
    private val firstMember: MeminfoParser.ProcessSample,
) {
    private var pssKb: Long = firstMember.pss.value
    private var extraMembers: ArrayList<MeminfoParser.ProcessSample>? = null

    fun add(sample: MeminfoParser.ProcessSample) {
        pssKb += sample.pss.value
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

    fun toAppGroup(): AppGroup {
        val list = extraMembers
        val sortedMembers = when {
            list == null -> listOf(firstMember)
            list.size == 2 -> {
                if (list[0].pss.value < list[1].pss.value) {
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
        return AppGroup(
            owner = owner,
            label = label,
            isApp = isApp,
            pss = Kibibytes(pssKb),
            members = sortedMembers,
        )
    }
}
