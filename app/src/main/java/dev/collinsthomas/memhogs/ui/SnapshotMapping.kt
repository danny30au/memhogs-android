package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.AppGroup
import dev.collinsthomas.memhogs.mem.Kibibytes
import dev.collinsthomas.memhogs.mem.MeminfoParser
import dev.collinsthomas.memhogs.mem.groupByOwner

fun MeminfoParser.Snapshot.toUiSnapshot(
    appLabelOf: (String) -> String?,
    ownPackage: String,
    isPersistentApp: (String) -> Boolean,
    hostPackageOfPid: Map<Int, String> = emptyMap(),
): UiSnapshot {
    val groups = groupByOwner(processes, hostPackageOfPid, appLabelOf)
    return UiSnapshot(
        total = totalRam,
        used = usedRam,
        totalText = humanReadableKb(totalRam),
        usedFraction = usedRam.fractionOf(totalRam).toFloat().coerceIn(0f, 1f),
        processCount = processes.size,
        groups = groups.map { it.toUiGroup(totalRam, ownPackage, isPersistentApp) },
    )
}

internal fun nameWithinGroup(processName: String, owner: String): String {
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

private fun AppGroup.toUiGroup(
    totalRam: Kibibytes,
    ownPackage: String,
    isPersistentApp: (String) -> Boolean,
): UiGroup {
    val share = pss.fractionOf(totalRam)
    val canReclaim = isApp && owner != ownPackage
    return UiGroup(
        key = owner,
        label = label,
        isApp = isApp,
        memText = humanReadableKb(pss),
        mem = pss,
        shareOfRam = share,
        shareText = percent(share),
        canReclaim = canReclaim,
        canForceStop = canReclaim && !isPersistentApp(owner),
        members = members.map { sample ->
            UiMember(
                name = nameWithinGroup(sample.name, owner),
                pid = sample.pid,
                memText = humanReadableKb(sample.pss),
            )
        },
    )
}
