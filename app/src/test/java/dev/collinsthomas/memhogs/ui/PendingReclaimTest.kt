package dev.collinsthomas.memhogs.ui

data class ReclaimTarget(
    val packageName: String,
    val label: String,
    val beforeKb: Long,
)

sealed interface ReclaimResult {
    val labels: List<String>

    data class Reclaimed(
        override val labels: List<String>,
        val freedKb: Long,
    ) : ReclaimResult

    data class NothingToReclaim(
        override val labels: List<String>,
    ) : ReclaimResult
}

data class PendingReclaim(
    val targets: List<ReclaimTarget>,
) {
    val packageNames: List<String>
        get() = ArrayList<String>(targets.size).apply {
            for (target in targets) add(target.packageName)
        }

    fun resultAgainst(after: UiSnapshot): ReclaimResult {
        if (targets.size == 1) {
            val target = targets[0]
            var afterKb = 0L
            for (group in after.groups) {
                if (group.key == target.packageName) {
                    afterKb = group.memKb
                    break
                }
            }
            val freedKb = target.beforeKb - afterKb
            val labels = listOf(target.label)
            return if (freedKb > 0L) {
                ReclaimResult.Reclaimed(labels, freedKb)
            } else {
                ReclaimResult.NothingToReclaim(labels)
            }
        }

        val targetKeys = HashSet<String>(targets.size * 2)
        val labels = ArrayList<String>(targets.size)
        var beforeTotal = 0L
        for (target in targets) {
            targetKeys.add(target.packageName)
            labels.add(target.label)
            beforeTotal += target.beforeKb
        }

        var afterTotal = 0L
        var remaining = targetKeys.size
        if (remaining > 0) {
            for (group in after.groups) {
                if (group.key in targetKeys) {
                    afterTotal += group.memKb
                    if (--remaining == 0) break
                }
            }
        }

        val freedKb = beforeTotal - afterTotal
        return if (freedKb > 0L) {
            ReclaimResult.Reclaimed(labels, freedKb)
        } else {
            ReclaimResult.NothingToReclaim(labels)
        }
    }

    companion object {
        fun of(
            snapshot: UiSnapshot,
            packageNames: Set<String>,
            eligible: (UiGroup) -> Boolean,
        ): PendingReclaim? {
            if (packageNames.isEmpty() || snapshot.groups.isEmpty()) return null

            var targets: ArrayList<ReclaimTarget>? = null
            var remaining = packageNames.size
            for (group in snapshot.groups) {
                if (group.key in packageNames) {
                    if (eligible(group)) {
                        val list = targets ?: ArrayList<ReclaimTarget>(minOf(remaining, 8)).also { targets = it }
                        list.add(
                            ReclaimTarget(
                                packageName = group.key,
                                label = group.label,
                                beforeKb = group.memKb,
                            ),
                        )
                    }
                    if (--remaining == 0) break
                }
            }
            return targets?.let(::PendingReclaim)
        }
    }
}
