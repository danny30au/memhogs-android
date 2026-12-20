package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.Kibibytes

data class ReclaimTarget(val packageName: String, val label: String, val before: Kibibytes)

data class PendingReclaim(val targets: List<ReclaimTarget>) {

    val packageNames: List<String> = targets.map { it.packageName }

    fun resultAgainst(after: UiSnapshot): ReclaimResult {
        if (targets.size == 1) {
            val target = targets[0]
            var afterKb = 0L
            for (group in after.groups) {
                if (group.key == target.packageName) {
                    afterKb = group.mem.value
                    break
                }
            }
            val freed = Kibibytes(target.before.value - afterKb)
            val labels = listOf(target.label)
            return if (freed > Kibibytes.ZERO) {
                ReclaimResult.Reclaimed(labels, freed)
            } else {
                ReclaimResult.NothingToReclaim(labels)
            }
        }

        val targetKeys = HashSet<String>((targets.size * 4) / 3 + 1)
        val labels = ArrayList<String>(targets.size)
        var beforeTotal = 0L
        for (target in targets) {
            targetKeys.add(target.packageName)
            labels.add(target.label)
            beforeTotal += target.before.value
        }

        var afterTotal = 0L
        var remaining = targetKeys.size
        if (remaining > 0) {
            for (group in after.groups) {
                if (group.key in targetKeys) {
                    afterTotal += group.mem.value
                    if (--remaining == 0) break
                }
            }
        }

        val freed = Kibibytes(beforeTotal - afterTotal)
        return if (freed > Kibibytes.ZERO) {
            ReclaimResult.Reclaimed(labels, freed)
        } else {
            ReclaimResult.NothingToReclaim(labels)
        }
    }

    companion object {
        fun of(snapshot: UiSnapshot, packageNames: Set<String>, eligible: (UiGroup) -> Boolean): PendingReclaim? {
            if (packageNames.isEmpty() || snapshot.groups.isEmpty()) return null
            var targets: ArrayList<ReclaimTarget>? = null
            var remaining = packageNames.size
            for (group in snapshot.groups) {
                if (group.key in packageNames) {
                    if (eligible(group)) {
                        val list = targets ?: ArrayList<ReclaimTarget>(minOf(remaining, 8)).also { targets = it }
                        list.add(ReclaimTarget(group.key, group.label, group.mem))
                    }
                    if (--remaining == 0) break
                }
            }
            return targets?.let(::PendingReclaim)
        }
    }
}
