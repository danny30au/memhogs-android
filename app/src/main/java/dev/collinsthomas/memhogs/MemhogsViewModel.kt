package dev.collinsthomas.memhogs

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.collinsthomas.memhogs.mem.ActivityLruParser
import dev.collinsthomas.memhogs.mem.Bytes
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val RECLAIM_SETTLE_MILLIS = 900L
private const val RECLAIM_MESSAGE_MILLIS = 5_000L
private const val MAX_CONCURRENT_STOPS = 4

class MemhogsViewModel(application: Application) :
    AndroidViewModel(application),
    ShizukuConnection.Listener {

    private data class InstalledApp(val info: ApplicationInfo, val isPersistent: Boolean)

    private val packageManager = application.packageManager
    private val activityManager = application.getSystemService(ActivityManager::class.java)
    private val shizuku = ShizukuConnection(this)

    private val mutableState = MutableStateFlow(MemhogsUiState())
    val state: StateFlow<MemhogsUiState> = mutableState.asStateFlow()

    @Volatile
    private var installedApps: Map<String, InstalledApp> = emptyMap()
    private val labelCache = ConcurrentHashMap<String, String>()
    private val uidPackageCache = ConcurrentHashMap<Int, String>()

    private var resumeJob: Job? = null
    private var reclaimMessageJob: Job? = null
    private var snapshotJob: Job? = null
    private var reclaimJob: Job? = null

    init {
        shizuku.start()
    }

    fun onResume(animationsEnabled: Boolean) {
        shizuku.evaluateAccess()
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch {
            val (installed, gauge) = withContext(Dispatchers.IO) {
                val apps = refreshInstalledApps()
                (SHIZUKU_PACKAGE in apps) to readGauge()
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
        if (shizuku.shell == null) {
            viewModelScope.launch {
                val gauge = withContext(Dispatchers.IO) { readGauge() }
                mutableState.update { it.copy(gauge = gauge, error = null) }
            }
            return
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
        reclaimJob?.cancel()
        reclaimJob = viewModelScope.launch {
            reportingFailures {
                withContext(Dispatchers.IO) {
                    val limiter = Semaphore(MAX_CONCURRENT_STOPS)
                    coroutineScope {
                        pending.packageNames.map { pkg ->
                            async {
                                limiter.withPermit { shell.stop(pkg) }
                            }
                        }.awaitAll()
                    }
                }
                delay(RECLAIM_SETTLE_MILLIS)
                loadSnapshot(pending = pending, forceRestart = true)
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

    private fun loadSnapshot(pending: PendingReclaim? = null, forceRestart: Boolean = false) {
        val shell = shizuku.shell ?: return
        if (forceRestart) {
            snapshotJob?.cancel()
        } else if (snapshotJob?.isActive == true) {
            return
        }
        mutableState.update { it.copy(refreshing = true, error = null) }
        snapshotJob = viewModelScope.launch {
            try {
                reportingFailures { measure(shell, pending) }
            } finally {
                mutableState.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun measure(shell: IShellService, pending: PendingReclaim?) {
        val (meminfo, activityProcesses, gauge) = withContext(Dispatchers.IO) {
            coroutineScope {
                val meminfoDeferred = async { shell.meminfo() }
                val processesDeferred = async { shell.activityProcesses() }
                val gaugeDeferred = async { readGauge() }
                if (installedApps.isEmpty()) refreshInstalledApps()
                Triple(
                    meminfoDeferred.await(),
                    processesDeferred.await(),
                    gaugeDeferred.await(),
                )
            }
        }

        val (parsed, hostUids) = withContext(Dispatchers.Default) {
            MeminfoParser.parse(meminfo) to ActivityLruParser.hostUidsOfIsolatedProcesses(activityProcesses)
        }

        if (parsed.processes.isEmpty()) {
            mutableState.update { it.copy(gauge = gauge, error = LoadError.EmptyMeminfo) }
            return
        }

        val apps = installedApps
        val (hostPackages, resolvedLabels) = withContext(Dispatchers.IO) {
            val hosts = hostPackagesOfIsolatedProcesses(hostUids)
            val labels = resolveLabelsFor(parsed.processes, hosts, apps)
            hosts to labels
        }

        val snapshot = withContext(Dispatchers.Default) {
            parsed.toUiSnapshot(
                appLabelOf = { resolvedLabels[it] },
                ownPackage = BuildConfig.APPLICATION_ID,
                isPersistentApp = { apps[it]?.isPersistent == true },
                hostPackageOfPid = hostPackages,
            )
        }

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
        mutableState.update { it.copy(error = LoadError.Failed(error.message ?: error.toString())) }
    }

    private fun readGauge(): Gauge {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return Gauge(total = Bytes(info.totalMem), avail = Bytes(info.availMem), low = info.lowMemory)
    }

    private fun refreshInstalledApps(): Map<String, InstalledApp> {
        val list = packageManager.getInstalledApplications(0)
        val map = HashMap<String, InstalledApp>((list.size * 4) / 3 + 1)
        for (info in list) {
            map[info.packageName] = InstalledApp(
                info = info,
                isPersistent = (info.flags and ApplicationInfo.FLAG_PERSISTENT) != 0,
            )
        }
        installedApps = map
        labelCache.keys.retainAll(map.keys)
        uidPackageCache.clear()
        return map
    }

    private fun hostPackagesOfIsolatedProcesses(hostUids: Map<Int, Int>): Map<Int, String> {
        if (hostUids.isEmpty()) return emptyMap()
        val result = HashMap<Int, String>((hostUids.size * 4) / 3 + 1)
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

    private fun resolveLabelsFor(
        processes: List<MeminfoParser.ProcessSample>,
        hostPackages: Map<Int, String>,
        apps: Map<String, InstalledApp>,
    ): Map<String, String> {
        val labels = HashMap<String, String>(processes.size)
        for (pkg in hostPackages.values) {
            resolveLabelIfInstalled(pkg, apps, labels)
        }
        for (sample in processes) {
            val rawName = sample.name
            val colon = rawName.indexOf(':')
            val base = if (colon >= 0) rawName.substring(0, colon) else rawName
            val firstDot = base.indexOf('.')
            if (firstDot <= 0) continue

            if (resolveLabelIfInstalled(base, apps, labels)) continue
            var dot = base.lastIndexOf('.')
            while (dot > firstDot) {
                val prefix = base.substring(0, dot)
                if (resolveLabelIfInstalled(prefix, apps, labels)) break
                dot = base.lastIndexOf('.', startIndex = dot - 1)
            }
        }
        return labels
    }

    private fun resolveLabelIfInstalled(
        packageName: String,
        apps: Map<String, InstalledApp>,
        out: HashMap<String, String>,
    ): Boolean {
        val app = apps[packageName] ?: return false
        if (packageName !in out) {
            out[packageName] = labelCache.computeIfAbsent(packageName) {
                packageManager.getApplicationLabel(app.info).toString()
            }
        }
        return true
    }
}
