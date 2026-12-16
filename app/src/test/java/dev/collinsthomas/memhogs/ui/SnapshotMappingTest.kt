package dev.collinsthomas.memhogs.ui

import androidx.compose.runtime.Immutable
import dev.collinsthomas.memhogs.mem.MeminfoParser
import dev.collinsthomas.memhogs.mem.groupByOwner

@Immutable
data class UiMember(
    val name: String,
    val pid: Int,
    val memKb: Long,
    val memText: String,
)

@Immutable
data class UiGroup(
    val key: String,
    val label: String,
    val isApp: Boolean,
    val memText: String,
    val memKb: Long,
    val shareOfRam: Double,
    val shareText: String,
    val canReclaim: Boolean,
    val canForceStop: Boolean,
    val members: List<UiMember>,
)

@Immutable
data class UiSnapshot(
    val totalKb: Long,
    val usedKb: Long,
    val totalText: String,
    val usedText: String,
    val usedFraction: Float,
    val processCount: Int,
    val groups: List<UiGroup>,
)

fun MeminfoParser.Snapshot.toUiSnapshot(
    appLabelOf: (String) -> String?,
    ownPackage: String,
    isPersistentApp: (String) -> Boolean,
    hostPackageOfPid: Map<Int, String> = emptyMap(),
): UiSnapshot {
    val rawGroups = groupByOwner(processes, hostPackageOfPid, appLabelOf)
    val hasTotal = totalRamKb > 0L
    val invTotalRam = if (hasTotal) 1.0 / totalRamKb.toDouble() else 0.0

    val uiGroups = ArrayList<UiGroup>(rawGroups.size)
    for (group in rawGroups) {
        val share = if (hasTotal) group.pssKb.toDouble() * invTotalRam else 0.0
        val canReclaim = group.isApp && group.owner != ownPackage
        val canForceStop = canReclaim && !isPersistentApp(group.owner)

        val members = ArrayList<UiMember>(group.members.size)
        for (member in group.members) {
            members.add(
                UiMember(
                    name = nameWithinGroup(member.name, group.owner),
                    pid = member.pid,
                    memKb = member.pssKb,
                    memText = humanReadableKb(member.pssKb),
                ),
            )
        }

        uiGroups.add(
            UiGroup(
                key = group.owner,
                label = group.label,
                isApp = group.isApp,
                memText = humanReadableKb(group.pssKb),
                memKb = group.pssKb,
                shareOfRam = share,
                shareText = formatSharePercent(share),
                canReclaim = canReclaim,
                canForceStop = canForceStop,
                members = members,
            ),
        )
    }

    val usedFraction = if (hasTotal) {
        (usedRamKb.toFloat() / totalRamKb.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    return UiSnapshot(
        totalKb = totalRamKb,
        usedKb = usedRamKb,
        totalText = humanReadableKb(totalRamKb),
        usedText = humanReadableKb(usedRamKb),
        usedFraction = usedFraction,
        processCount = processes.size,
        groups = uiGroups,
    )
}
