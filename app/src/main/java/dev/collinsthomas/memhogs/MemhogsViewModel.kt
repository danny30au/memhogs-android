package dev.collinsthomas.memhogs

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.collinsthomas.memhogs.mem.ActivityLruParser
import dev.collinsthomas.memhogs.mem.MeminfoParser
import dev.collinsthomas.memhogs.shizuku.SHIZUKU_PACKAGE
import dev.collinsthomas.memhogs.shizuku.ShizukuAccess
import dev.collinsthomas.memhogs.shizuku.ShizukuConnection
import dev.collinsthomas.memhogs.ui.Gauge
import dev.collinsthomas.memhogs.ui.LoadError
import dev.collinsthomas.memhogs.ui.MemhogsUiState
import dev.collinsthomas.memhogs.ui.PendingReclaim
import dev.collinsthomas.memhogs.ui.UiGroup
import dev.collinsthomas.memhogs.ui.toUiSnapshot
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RECLAIM_SETTLE_MILLIS = 900L
private const val RECLAIM_MESSAGE_MILLIS = 5_000L

class MemhogsViewModel(application: Application) :
    AndroidViewModel(application),
    ShizukuConnection.Listener {

    private data class AppMeta(val label: String?, val isPersistent: Boolean)

    private val packageManager = application.packageManager
    private val activityManager = application.getSystemService(ActivityManager::class.java)
    private val shizuku = ShizukuConnection(this)

    private val mutableState = MutableStateFlow(MemhogsUiState())
    val state: StateFlow<MemhogsUiState> = mutableState.asStateFlow()

    // Caches avoid repeated PackageManager Binder IPCs across refreshes
    private val appMetaCache = ConcurrentHashMap<String, AppMeta>()
    private val uidPackageCache = ConcurrentHashMap<Int, String>()

    private var pendingReclaim: PendingReclaim? = null
    private var reclaimMessageJob: Job? = null
    private var snapshotJob: Job? = null

    init {
        shizuku.start()
    }

    fun onResume(animationsEnabled: Boolean) {
        shizuku.evaluateAccess()
        viewModelScope.launch {
            val (installed, gauge) = withContext(Dispatchers.IO) {
                isInstalled(SHIZUKU_PACKAGE) to readGauge()
            }
            mutableState.update {
                it.copy(
                    motion = animationsEnabled,
                    shizukuInstalled = installed,
                    gauge = gauge,
                )
            }
        }
    }

    fun refresh() {
        shizuku.evaluateAccess()
        viewModelScope.launch {
            val gauge = withContext(Dispatchers.IO) { readGauge() }
            mutableState.update { it.copy(gauge = gauge, error = null) }
        }
        loadSnapshot()
    }

    fun requestPermission() {
        shizuku.requestPermission()
    }

    fun reclaimBackgroundMemory(packageNames: Set<String>) {
        reclaim(packageNames, UiGroup::canReclaim, IShellService::killBackgroundProcesses)
    }

    fun forceStop(packageNames: Set<String>) {
        reclaim(packageNames, UiGroup::canForceStop, IShellService::forceStop)
    }

    private fun reclaim(
        packageNames: Set<String>,
        eligible: (UiGroup) -> Boolean,
        stop: IShellService.(String) -> Unit,
    ) {
        val shell = shizuku.shell ?: return
        val snapshot = state.value.snapshot ?: return
        val pending = PendingReclaim.of(snapshot, packageNames, eligible) ?: return
        pendingReclaim = pending
        viewModelScope.launch {
            reportingFailures {
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        pending.packageNames.map { pkg ->
                            async { shell.stop(pkg) }
                        }.awaitAll()
                    }
                }
                delay(RECLAIM_SETTLE_MILLIS)
                loadSnapshot()
            }
        }
    }

    override fun onAccessChanged(access: ShizukuAccess) {
        mutableState.update { it.copy(access = access) }
    }

    override fun onShellConnected() {
        loadSnapshot()
    }

    override fun onShellFailed(error: Throwable) {
        showFailure(error)
    }

    override fun onShellTimedOut() {
        mutableState.update { it.copy(error = LoadError.ShellDidNotStart) }
    }

    override fun onCleared() {
        shizuku.stop()
    }

    private fun loadSnapshot() {
        val shell = shizuku.shell ?: return
        if (snapshotJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = true, error = null) }
        snapshotJob = viewModelScope.launch {
            try {
                reportingFailures { measure(shell) }
            } finally {
                mutableState.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun measure(shell: IShellService) {
        val (meminfo, activityProcesses, gauge) = withContext(Dispatchers.IO) {
            coroutineScope {
                val meminfoDeferred = async { shell.meminfo() }
                val processesDeferred = async { shell.activityProcesses() }
                val gaugeDeferred = async { readGauge() }
                Triple(
                    meminfoDeferred.await(),
                    processesDeferred.await(),
                    gaugeDeferred.await(),
                )
            }
        }

        val snapshot = withContext(Dispatchers.Default) {
            val parsed = MeminfoParser.parse(meminfo)
            if (parsed.processes.isEmpty()) return@withContext null

            val hostPackages = hostPackagesOfIsolatedProcesses(activityProcesses)
            parsed.toUiSnapshot(
                appLabelOf = { appMeta(it).label },
                ownPackage = BuildConfig.APPLICATION_ID,
                isPersistentApp = { appMeta(it).isPersistent },
                hostPackageOfPid = hostPackages,
            )
        }

        if (snapshot == null) {
            mutableState.update { it.copy(gauge = gauge, error = LoadError.EmptyMeminfo) }
            return
        }

        val pending = pendingReclaim
        pendingReclaim = null
        val reclaimResult = pending?.resultAgainst(snapshot)

        mutableState.update {
            it.copy(
                gauge = gauge,
                snapshot = snapshot,
                reclaimResult = reclaimResult ?: it.reclaimResult,
            )
        }

        if (reclaimResult != null) {
            reclaimMessageJob?.cancel()
            reclaimMessageJob = viewModelScope.launch {
                delay(RECLAIM_MESSAGE_MILLIS)
                mutableState.update { it.copy(reclaimResult = null) }
            }
        }
    }

    private inline fun reportingFailures(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showFailure(e)
        }
    }

    private fun showFailure(error: Throwable) {
        pendingReclaim = null
        mutableState.update { it.copy(error = LoadError.Failed(error.message ?: error.toString())) }
    }

    private fun readGauge(): Gauge {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return Gauge(totalBytes = info.totalMem, availBytes = info.availMem, low = info.lowMemory)
    }

    private fun hostPackagesOfIsolatedProcesses(activityProcesses: String): Map<Int, String> {
        val hostUids = ActivityLruParser.hostUidsOfIsolatedProcesses(activityProcesses)
        if (hostUids.isEmpty()) return emptyMap()
        val result = HashMap<Int, String>(hostUids.size)
        for ((pid, hostUid) in hostUids) {
            val pkg = packageOfUid(hostUid)
            if (pkg != null) result[pid] = pkg
        }
        return result
    }

    private fun packageOfUid(uid: Int): String? {
        uidPackageCache[uid]?.let { return it }
        val pkg = packageManager.getPackagesForUid(uid)?.firstOrNull() ?: return null
        uidPackageCache[uid] = pkg
        return pkg
    }

    private fun appMeta(packageName: String): AppMeta =
        appMetaCache.computeIfAbsent(packageName) { pkg ->
            val info = applicationInfo(pkg)
            if (info == null) {
                AppMeta(label = null, isPersistent = false)
            } else {
                AppMeta(
                    label = packageManager.getApplicationLabel(info).toString(),
                    isPersistent = (info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0,
                )
            }
        }

    private fun isInstalled(packageName: String): Boolean = applicationInfo(packageName) != null

    private fun applicationInfo(packageName: String): ApplicationInfo? = try {
        packageManager.getApplicationInfo(packageName, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
