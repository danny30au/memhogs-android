package dev.collinsthomas.memhogs.ui

import androidx.compose.runtime.Immutable
import dev.collinsthomas.memhogs.mem.Bytes
import dev.collinsthomas.memhogs.mem.Kibibytes
import dev.collinsthomas.memhogs.shizuku.ShizukuAccess

@Immutable
data class MemhogsUiState(
    val access: ShizukuAccess = ShizukuAccess.NOT_RUNNING,
    val shizukuInstalled: Boolean = false,
    val motion: Boolean = true,
    val gauge: Gauge? = null,
    val snapshot: UiSnapshot? = null,
    val refreshing: Boolean = false,
    val error: LoadError? = null,
    val reclaimResult: ReclaimResult? = null,
)

@Immutable
data class Gauge(val total: Bytes, val avail: Bytes, val low: Boolean)

@Immutable
data class UiSnapshot(
    val total: Kibibytes,
    val used: Kibibytes,
    val totalText: String,
    val usedFraction: Float,
    val processCount: Int,
    val groups: List<UiGroup>,
)

@Immutable
data class UiGroup(
    val key: String,
    val label: String,
    val isApp: Boolean,
    val memText: String,
    val mem: Kibibytes,
    val shareOfRam: Double,
    val shareText: String,
    val canReclaim: Boolean,
    val canForceStop: Boolean,
    val members: List<UiMember>,
)

@Immutable
data class UiMember(val name: String, val pid: Int, val memText: String)

@Immutable
sealed interface LoadError {
    data object EmptyMeminfo : LoadError
    data object ShellDidNotStart : LoadError
    data class Failed(val detail: String) : LoadError
}

@Immutable
sealed interface ReclaimResult {
    val labels: List<String>

    @Immutable
    data class Reclaimed(override val labels: List<String>, val freed: Kibibytes) : ReclaimResult

    @Immutable
    data class NothingToReclaim(override val labels: List<String>) : ReclaimResult
}
