package dev.collinsthomas.memhogs.mem

private const val HELPER_PROCESS_SEPARATOR = ':'
private const val PACKAGE_SEGMENT_SEPARATOR = '.'

private val MEMBER_PSS_DESC = Comparator<Member> { a, b ->
    b.pssKb.compareTo(a.pssKb)
}

private val GROUP_PSS_DESC = Comparator<AppGroup> { a, b ->
    b.pssKb.compareTo(a.pssKb)
}

data class Member(val processName: String, val pid: Int, val pssKb: Long)

data class AppGroup(
    val owner: String,
    val label: String,
    val isApp: Boolean,
    val pssKb: Long,
    val members: List<Member>,
)

fun groupByOwner(
    processes: List<MeminfoParser.ProcessSample>,
    hostPackageOfPid: Map<Int, String> = emptyMap(),
    appLabelOf: (String) -> String?,
): List<AppGroup> {
    if (processes.isEmpty()) return emptyList()

    val groups = HashMap<String, MutableGroup>(processes.size)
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
                    firstSample = sample,
                )
            }
            continue@processLoop
        }

        val rawName = sample.name
        val colon = rawName.indexOf(HELPER_PROCESS_SEPARATOR)
        val base = if (colon >= 0) rawName.substring(0, colon) else rawName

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

        // Walk enclosing dot-separated packages, stopping before single-segment names (e.g. "android")
        val firstDot = base.indexOf(PACKAGE_SEGMENT_SEPARATOR)
        if (firstDot > 0) {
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
                        addToGroup(groups, prefix, label, isApp = true, sample)
                        continue@processLoop
                    }
                    missCache.add(prefix)
                }
                dot = base.lastIndexOf(PACKAGE_SEGMENT_SEPARATOR, startIndex = dot - 1)
            }
        }

        addToGroup(groups, base, base, isApp = false, sample)
    }

    val result = ArrayList<AppGroup>(groups.size)
    for (group in groups.values) {
        result.add(group.toAppGroup())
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
    firstSample: MeminfoParser.ProcessSample,
) {
    private val firstMember = Member(firstSample.name, firstSample.pid, firstSample.pssKb)
    var pssKb: Long = firstSample.pssKb
        private set

    private var extraMembers: ArrayList<Member>? = null

    fun add(sample: MeminfoParser.ProcessSample) {
        pssKb += sample.pssKb
        val member = Member(sample.name, sample.pid, sample.pssKb)
        val list = extraMembers
        if (list == null) {
            extraMembers = ArrayList<Member>(4).apply {
                add(firstMember)
                add(member)
            }
        } else {
            list.add(member)
        }
    }

    fun toAppGroup(): AppGroup {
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
                list.sortWith(MEMBER_PSS_DESC)
                list
            }
        }
        return AppGroup(
            owner = owner,
            label = label,
            isApp = isApp,
            pssKb = pssKb,
            members = sortedMembers,
        )
    }
}
