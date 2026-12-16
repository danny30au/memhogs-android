package dev.collinsthomas.memhogs.shizuku

import android.os.IBinder
import android.os.ParcelFileDescriptor
import dev.collinsthomas.memhogs.IShellService
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.system.exitProcess

private const val COMMAND_TIMEOUT_SECONDS = 60L
private const val READ_BUFFER_BYTES = 16_384
private const val DUMP_INITIAL_BYTES = 65_536
private const val USER_ALL = -1
private const val USER_CURRENT = -2

class ShellService : IShellService.Stub() {

    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "shell-io").apply { isDaemon = true }
    }

    private val serviceCache = ConcurrentHashMap<String, IBinder>()

    private val getServiceMethod: Method? by lazy {
        runCatching {
            Class.forName("android.os.ServiceManager")
                .getDeclaredMethod("getService", String::class.java)
        }.getOrNull()
    }

    private val amMethods: ActivityManagerMethods? by lazy {
        runCatching {
            val amClass = Class.forName("android.app.IActivityManager")
            val stubClass = Class.forName("android.app.IActivityManager\$Stub")
            ActivityManagerMethods(
                asInterface = stubClass.getDeclaredMethod("asInterface", IBinder::class.java),
                killBackground = amClass.getDeclaredMethod(
                    "killBackgroundProcesses",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                ),
                forceStop = amClass.getDeclaredMethod(
                    "forceStopPackage",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                ),
            )
        }.getOrNull()
    }

    @Volatile
    private var cachedAm: Pair<IBinder, Any>? = null

    override fun destroy() {
        ioExecutor.shutdownNow()
        exitProcess(0)
    }

    override fun exit() {
        destroy()
    }

    override fun meminfo(): String =
        dumpService("meminfo")
            ?: execute("dumpsys", "meminfo", initialBufferBytes = DUMP_INITIAL_BYTES)

    override fun activityProcesses(): String =
        dumpService("activity", "lru")
            ?: execute("dumpsys", "activity", "lru", initialBufferBytes = DUMP_INITIAL_BYTES)

    override fun killBackgroundProcesses(packageName: String) {
        val pkg = validPackageName(packageName)
        if (!invokeActivityManager { methods, proxy -> methods.killBackground.invoke(proxy, pkg, USER_CURRENT) }) {
            execute("cmd", "activity", "kill", pkg)
        }
    }

    override fun forceStop(packageName: String) {
        val pkg = validPackageName(packageName)
        if (!invokeActivityManager { methods, proxy -> methods.forceStop.invoke(proxy, pkg, USER_ALL) }) {
            execute("cmd", "activity", "force-stop", pkg)
        }
    }

    private fun validPackageName(packageName: String): String {
        require(isValidPackageName(packageName)) { "not a package name: $packageName" }
        return packageName
    }

    private fun getSystemService(name: String): IBinder? {
        serviceCache[name]?.takeIf { it.isBinderAlive }?.let { return it }
        val binder = runCatching { getServiceMethod?.invoke(null, name) as? IBinder }.getOrNull()
        if (binder != null) serviceCache[name] = binder
        return binder
    }

    private inline fun invokeActivityManager(call: (ActivityManagerMethods, Any) -> Unit): Boolean {
        val methods = amMethods ?: return false
        val binder = getSystemService("activity") ?: return false
        val current = cachedAm
        val proxy = if (current != null && current.first === binder) {
            current.second
        } else {
            val resolved = runCatching { methods.asInterface.invoke(null, binder) }.getOrNull()
                ?: return false
            cachedAm = binder to resolved
            resolved
        }
        return runCatching { call(methods, proxy) }.isSuccess
    }

    private fun dumpService(serviceName: String, vararg args: String): String? {
        val binder = getSystemService(serviceName) ?: return null
        val pipe = ParcelFileDescriptor.createPipe()
        val readFd = pipe[0]
        val writeFd = pipe[1]

        val readFuture = ioExecutor.submit(Callable {
            ParcelFileDescriptor.AutoCloseInputStream(readFd).use { input ->
                readUtf8(input, DUMP_INITIAL_BYTES)
            }
        })
        val dumpFuture = ioExecutor.submit(Callable {
            writeFd.use { fd ->
                binder.dump(fd.fileDescriptor, args)
            }
        })

        return try {
            dumpFuture.get(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            readFuture.get(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS).takeIf { it.isNotEmpty() }
        } catch (e: InterruptedException) {
            dumpFuture.cancel(true)
            readFuture.cancel(true)
            runCatching { writeFd.close() }
            runCatching { readFd.close() }
            Thread.currentThread().interrupt()
            throw e
        } catch (_: TimeoutException) {
            dumpFuture.cancel(true)
            readFuture.cancel(true)
            runCatching { writeFd.close() }
            runCatching { readFd.close() }
            error("dump $serviceName timed out after $COMMAND_TIMEOUT_SECONDS s")
        } catch (_: Exception) {
            dumpFuture.cancel(true)
            readFuture.cancel(true)
            runCatching { writeFd.close() }
            runCatching { readFd.close() }
            null
        }
    }

    private fun execute(vararg command: String, initialBufferBytes: Int = 4_096): String {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        runCatching { process.outputStream.close() }

        val outputFuture = ioExecutor.submit(Callable {
            process.inputStream.use { readUtf8(it, initialBufferBytes) }
        })

        try {
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                outputFuture.cancel(true)
                error("${command.joinToString(" ")} timed out after $COMMAND_TIMEOUT_SECONDS s")
            }
            val output = outputFuture.get(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val exitCode = process.exitValue()
            check(exitCode == 0) { "${command.joinToString(" ")} exited with $exitCode: $output" }
            return output
        } catch (e: InterruptedException) {
            process.destroyForcibly()
            outputFuture.cancel(true)
            Thread.currentThread().interrupt()
            throw e
        } catch (_: TimeoutException) {
            process.destroyForcibly()
            outputFuture.cancel(true)
            error("${command.joinToString(" ")} output read timed out after $COMMAND_TIMEOUT_SECONDS s")
        } finally {
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
        }
    }

    private fun readUtf8(input: InputStream, initialCapacity: Int): String {
        val out = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(READ_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private class ActivityManagerMethods(
        val asInterface: Method,
        val killBackground: Method,
        val forceStop: Method,
    )
}
