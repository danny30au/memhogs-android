package dev.collinsthomas.memhogs.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.collinsthomas.memhogs.BuildConfig
import dev.collinsthomas.memhogs.IShellService
import rikka.shizuku.Shizuku

const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

private const val PERMISSION_REQUEST_CODE = 1
private const val TAG = "ShizukuConnection"
private const val SHELL_START_TIMEOUT_MILLIS = 10_000L

class ShizukuConnection(private val listener: Listener) {

    interface Listener {
        fun onAccessChanged(access: ShizukuAccess)
        fun onShellConnected()
        fun onShellFailed(error: Throwable)
        fun onShellTimedOut()
    }

    @Volatile
    var shell: IShellService? = null
        private set

    private var lastAccess: ShizukuAccess? = null
    private var awaitingShell = false
    private var bound = false
    private var stopped = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val shellStartTimedOut = Runnable {
        if (!awaitingShell) return@Runnable
        awaitingShell = false
        unbindShell()
        listener.onShellTimedOut()
    }

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            runOnMain {
                stopAwaitingShell()
                if (stopped || !binder.pingBinder()) {
                    unbindShell()
                    return@runOnMain
                }
                shell = IShellService.Stub.asInterface(binder)
                listener.onShellConnected()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            runOnMain {
                stopAwaitingShell()
                bound = false
                shell = null
                if (!stopped) evaluateAccessOnMain()
            }
        }
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener { evaluateAccess() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        runOnMain {
            stopAwaitingShell()
            bound = false
            shell = null
            evaluateAccessOnMain()
        }
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == PERMISSION_REQUEST_CODE) evaluateAccess()
    }

    fun start() {
        runOnMain {
            stopped = false
            Shizuku.addBinderReceivedListenerSticky(binderReceived)
            Shizuku.addBinderDeadListener(binderDead)
            Shizuku.addRequestPermissionResultListener(permissionResult)
        }
    }

    fun stop() {
        runOnMain {
            stopped = true
            stopAwaitingShell()
            Shizuku.removeBinderReceivedListener(binderReceived)
            Shizuku.removeBinderDeadListener(binderDead)
            Shizuku.removeRequestPermissionResultListener(permissionResult)
            if (bound || shell != null) unbindShell()
        }
    }

    fun requestPermission() {
        runOnMain {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            } else {
                evaluateAccessOnMain()
            }
        }
    }

    fun evaluateAccess() {
        runOnMain { evaluateAccessOnMain() }
    }

    private fun evaluateAccessOnMain() {
        if (stopped) return
        val access = currentAccess()
        if (access != lastAccess) {
            lastAccess = access
            listener.onAccessChanged(access)
        }
        if (access == ShizukuAccess.READY) {
            val current = shell
            if (current != null && !current.asBinder().isBinderAlive) {
                shell = null
                bound = false
            }
            if (shell == null && !awaitingShell) bindShell()
        } else if (bound || shell != null || awaitingShell) {
            stopAwaitingShell()
            unbindShell()
        }
    }

    private fun currentAccess(): ShizukuAccess = when {
        !Shizuku.pingBinder() || Shizuku.isPreV11() -> ShizukuAccess.NOT_RUNNING
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuAccess.READY
        else -> ShizukuAccess.NEEDS_PERMISSION
    }

    private fun bindShell() {
        if (stopped || bound) return
        try {
            bound = true
            awaitingShell = true
            mainHandler.postDelayed(shellStartTimedOut, SHELL_START_TIMEOUT_MILLIS)
            Shizuku.bindUserService(serviceArgs, serviceConnection)
        } catch (e: RuntimeException) {
            bound = false
            stopAwaitingShell()
            listener.onShellFailed(e)
        }
    }

    private fun unbindShell() {
        bound = false
        shell = null
        try {
            Shizuku.unbindUserService(serviceArgs, serviceConnection, true)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Shizuku was gone before the shell could be unbound", e)
        }
    }

    private fun stopAwaitingShell() {
        awaitingShell = false
        mainHandler.removeCallbacks(shellStartTimedOut)
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }
}
