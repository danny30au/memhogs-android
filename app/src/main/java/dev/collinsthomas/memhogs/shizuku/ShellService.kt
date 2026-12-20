package dev.collinsthomas.memhogs.shizuku

import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import dev.collinsthomas.memhogs.IShellService
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.system.exitProcess

private const val TAG = "ShellService"
private const val COMMAND_TIMEOUT_SECONDS = 60L
private const val MAX_IO_THREADS = 16
private const val IDLE_THREAD_KEEP_ALIVE_SECONDS = 30L
private const val READ_BUFFER_BYTES = 16_384
private const val DUMP_INITIAL_BYTES = 65_536
private const val USER_ALL = -1
private const val USER_CURRENT = -2
private const val PROCESS_SECTION_HEADER = "Total PSS by process:"
private const val ANY_SECTION_HEADER_PREFIX = "Total PSS by"
private const val LRU_HEADER_TOKEN = "LRU"
private const val TOTAL_RAM_LABEL = "Total RAM:"
private const val FREE_RAM_LABEL = "Free RAM:"
private const val USED_RAM_LABEL = "Used RAM:"

class ShellService : IShellService.Stub() {

    private val ioExecutor: ExecutorService = ThreadPoolExecutor(
        0,
        MAX_IO_THREADS,
        IDLE_THREAD_KEEP_ALIVE_SECONDS,
        TimeUnit.SECONDS,
        SynchronousQueue(),
    ) { runnable ->
        Thread(runnable, "shell-io").apply { isDaemon = true }
    }

    private val serviceCache = ConcurrentHashMap<String, IBinder>()

    private val getServiceMethod: Method? by lazy {
        try {
            Class.forName("android.os.ServiceManager")
                .getDeclaredMethod("getService", String::class.java)
        } catch (_: ReflectiveOperationException) {
            null
        }
    }

    private val amMethods: ActivityManagerMethods? by lazy {
        try {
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
        } catch (_: ReflectiveOperationException) {
            null
        }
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

    override fun meminfo(): String {
        val raw = dumpService("meminfo")?.takeIf { it.contains(PROCESS_SECTION_HEADER) }
            ?: execute("dumpsys", "meminfo", initialBufferBytes = DUMP_INITIAL_BYTES)
        return compactMeminfo(raw)
    }

    override fun activityProcesses(): String = dumpService("activity", "lru")
        ?.takeIf { it.contains(LRU_HEADER_TOKEN, ignoreCase = true) }
        ?: execute("dumpsys", "activity", "lru", initialBufferBytes = DUMP_INITIAL_BYTES)

    override fun killBackgroundProcesses(packageName: String) {
        val pkg = PackageName.parse(packageName).value
        if (!invokeActivityManager { methods, proxy -> methods.killBackground.invoke(proxy, pkg, USER_CURRENT) }) {
            execute("cmd", "activity", "kill", pkg)
        }
    }

    override fun forceStop(packageName: String) {
        val pkg = PackageName.parse(packageName).value
        if (!invokeActivityManager { methods, proxy -> methods.forceStop.invoke(proxy, pkg, USER_ALL) }) {
            execute("cmd", "activity", "force-stop", pkg)
        }
    }

    private fun getSystemService(name: String): IBinder? {
        serviceCache[name]?.takeIf { it.isBinderAlive }?.let { return it }
        serviceCache.remove(name)
        val binder = try {
            getServiceMethod?.invoke(null, name) as? IBinder
        } catch (_: ReflectiveOperationException) {
            null
        }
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
            val resolved = try {
                methods.asInterface.invoke(null, binder)
            } catch (_: ReflectiveOperationException) {
                null
            } ?: return false
            cachedAm = binder to resolved
            resolved
        }
        return try {
            call(methods, proxy)
            true
        } catch (e: InvocationTargetException) {
            when (val cause = e.cause) {
                is SecurityException -> throw cause
                is RemoteException -> {
                    serviceCache.remove("activity")
                    cachedAm = null
                    false
                }
                else -> false
            }
        } catch (_: ReflectiveOperationException) {
            false
        }
    }

    private fun dumpService(serviceName: String, vararg args: String): String? {
        val binder = getSystemService(serviceName) ?: return null
        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (_: IOException) {
            return null
        }
        val readFd = pipe[0]
        val writeFd = pipe[1]
        var readFuture: Future<String>? = null
        var dumpFuture: Future<Unit>? = null

        return try {
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(COMMAND_TIMEOUT_SECONDS)
            readFuture = ioExecutor.submit(
                Callable {
                    ParcelFileDescriptor.AutoCloseInputStream(readFd).use { input ->
                        readUtf8(input, DUMP_INITIAL_BYTES)
                    }
                },
            )
            dumpFuture = ioExecutor.submit(
                Callable {
                    writeFd.use { fd ->
                        binder.dump(fd.fileDescriptor, args)
                    }
                },
            )

            dumpFuture.get(remainingNanos(deadlineNanos), TimeUnit.NANOSECONDS)
            readFuture.get(remainingNanos(deadlineNanos), TimeUnit.NANOSECONDS).takeIf { it.isNotEmpty() }
        } catch (e: InterruptedException) {
            dumpFuture?.cancel(true)
            readFuture?.cancel(true)
            closeQuietly(writeFd)
            closeQuietly(readFd)
            Thread.currentThread().interrupt()
            throw e
        } catch (_: TimeoutException) {
            dumpFuture?.cancel(true)
            readFuture?.cancel(true)
            closeQuietly(writeFd)
            closeQuietly(readFd)
            error("dump $serviceName timed out after $COMMAND_TIMEOUT_SECONDS s")
        } catch (e: ExecutionException) {
            dumpFuture?.cancel(true)
            readFuture?.cancel(true)
            closeQuietly(writeFd)
            closeQuietly(readFd)
            if (e.cause is RemoteException) serviceCache.remove(serviceName)
            null
        } catch (_: RejectedExecutionException) {
            closeQuietly(writeFd)
            closeQuietly(readFd)
            null
        }
    }

    private fun execute(vararg command: String, initialBufferBytes: Int = 4_096): String {
        val process = ProcessBuilder(*command)
            .redirectErrorStream(true)
            .start()
        closeQuietly(process.outputStream)

        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(COMMAND_TIMEOUT_SECONDS)
        val outputFuture = ioExecutor.submit(
            Callable {
                process.inputStream.use { readUtf8(it, initialBufferBytes) }
            },
        )

        try {
            if (!process.waitFor(remainingNanos(deadlineNanos), TimeUnit.NANOSECONDS)) {
                process.destroyForcibly()
                outputFuture.cancel(true)
                error("${command.joinToString(" ")} timed out after $COMMAND_TIMEOUT_SECONDS s")
            }
            val output = outputFuture.get(remainingNanos(deadlineNanos), TimeUnit.NANOSECONDS)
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
            closeQuietly(process.inputStream)
            closeQuietly(process.errorStream)
        }
    }

    private fun remainingNanos(deadlineNanos: Long): Long = (deadlineNanos - System.nanoTime()).coerceAtLeast(1L)

    private fun readUtf8(input: InputStream, initialCapacity: Int): String {
        val out = DirectByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(READ_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        return out.toUtf8String()
    }

    private fun compactMeminfo(raw: String): String {
        val processHeaderIdx = raw.indexOf(PROCESS_SECTION_HEADER)
        if (processHeaderIdx < 0) return raw

        val len = raw.length
        var sectionEnd = raw.indexOf('\n', processHeaderIdx + PROCESS_SECTION_HEADER.length)
        if (sectionEnd < 0) return raw
        sectionEnd++

        while (sectionEnd < len) {
            val nl = raw.indexOf('\n', sectionEnd)
            val lineEnd = if (nl < 0) len else nl
            var start = sectionEnd
            while (start < lineEnd && (raw[start] == ' ' || raw[start] == '\t' || raw[start] == '\r')) start++
            if (start == lineEnd) break
            if (raw.regionMatches(start, ANY_SECTION_HEADER_PREFIX, 0, ANY_SECTION_HEADER_PREFIX.length)) break
            sectionEnd = if (nl < 0) len else nl + 1
        }

        val totalIdx = raw.indexOf(TOTAL_RAM_LABEL, sectionEnd)
        val summaryStart = if (totalIdx >= 0) totalIdx else return raw

        val out = StringBuilder((sectionEnd - processHeaderIdx) + 512)
        out.append(raw, processHeaderIdx, sectionEnd)
        out.append('\n')
        appendSummaryLine(raw, summaryStart, TOTAL_RAM_LABEL, out)
        appendSummaryLine(raw, summaryStart, FREE_RAM_LABEL, out)
        appendSummaryLine(raw, summaryStart, USED_RAM_LABEL, out)
        return out.toString()
    }

    private fun appendSummaryLine(raw: String, searchFrom: Int, label: String, out: StringBuilder) {
        val idx = raw.indexOf(label, searchFrom)
        if (idx < 0) return
        val nl = raw.indexOf('\n', idx)
        val end = if (nl < 0) raw.length else nl
        out.append(raw, idx, end)
        out.append('\n')
    }

    private fun closeQuietly(closeable: Closeable) {
        try {
            closeable.close()
        } catch (e: IOException) {
            Log.w(TAG, "Failed to close shell stream", e)
        }
    }

    private class DirectByteArrayOutputStream(initialCapacity: Int) : ByteArrayOutputStream(initialCapacity) {
        fun toUtf8String(): String = String(buf, 0, count, Charsets.UTF_8)
    }

    private class ActivityManagerMethods(val asInterface: Method, val killBackground: Method, val forceStop: Method)
}
