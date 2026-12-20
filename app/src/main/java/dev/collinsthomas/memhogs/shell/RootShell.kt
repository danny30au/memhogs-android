package dev.collinsthomas.memhogs.shell

import android.util.Log
import com.topjohnwu.superuser.Shell
import dev.collinsthomas.memhogs.BuildConfig
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "RootShell"
private const val SHELL_TIMEOUT_SECONDS = 15L
private const val INITIAL_MEMINFO_LINES = 512
private const val INITIAL_LRU_LINES = 256
private const val PROCESS_SECTION_HEADER = "Total PSS by process:"
private const val ANY_SECTION_HEADER_PREFIX = "Total PSS by"
private const val TOTAL_RAM_LABEL = "Total RAM:"
private const val FREE_RAM_LABEL = "Free RAM:"
private const val USED_RAM_LABEL = "Used RAM:"

object RootShell {

    private val configured = AtomicBoolean(false)

    fun isReady(): Boolean {
        ensureConfigured()
        val cached = Shell.getCachedShell() ?: return false
        return cached.isAlive && cached.isRoot
    }

    fun connect(): RootAccess {
        ensureConfigured()
        val cached = Shell.getCachedShell()
        if (cached != null) {
            if (cached.isAlive && cached.isRoot) return RootAccess.READY
            if (cached.isAlive) closeQuietly(cached)
        }
        val shell = Shell.getShell()
        return if (shell.isRoot) RootAccess.READY else RootAccess.DENIED
    }

    fun meminfo(): String {
        val lines = runCommand("dumpsys meminfo", INITIAL_MEMINFO_LINES)
        return compactMeminfo(lines)
    }

    fun activityProcesses(): String {
        val lines = runCommand("dumpsys activity lru", INITIAL_LRU_LINES)
        return lines.joinToString("\n")
    }

    fun killBackgroundProcesses(packageName: String) {
        val pkg = PackageName.parse(packageName).value
        runCommand("cmd activity kill $pkg", initialCapacity = 8)
    }

    fun forceStop(packageName: String) {
        val pkg = PackageName.parse(packageName).value
        runCommand("cmd activity force-stop $pkg", initialCapacity = 8)
    }

    private fun runCommand(command: String, initialCapacity: Int): List<String> {
        val shell = requireRootShell()
        val stdout = ArrayList<String>(initialCapacity)
        val stderr = ArrayList<String>()
        val result = shell.newJob().add(command).to(stdout, stderr).exec()
        if (!result.isSuccess) {
            val detail = (stderr.ifEmpty { stdout }).joinToString("\n")
            error("$command exited with ${result.code}: $detail")
        }
        return stdout
    }

    private fun requireRootShell(): Shell {
        ensureConfigured()
        val cached = Shell.getCachedShell()
        if (cached != null && cached.isAlive && cached.isRoot) return cached
        if (cached != null && cached.isAlive) closeQuietly(cached)
        val shell = Shell.getShell()
        check(shell.isRoot) { "root shell is not available" }
        return shell
    }

    private fun ensureConfigured() {
        if (!configured.compareAndSet(false, true)) return
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setTimeout(SHELL_TIMEOUT_SECONDS),
        )
    }

    private fun compactMeminfo(lines: List<String>): String {
        val headerIndex = lines.indexOfFirst { it.contains(PROCESS_SECTION_HEADER) }
        if (headerIndex < 0) return lines.joinToString("\n")

        val out = StringBuilder(lines.size * 48)
        var i = headerIndex
        out.append(lines[i]).append('\n')
        i++

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.isEmpty() || trimmed.startsWith(ANY_SECTION_HEADER_PREFIX)) break
            out.append(line).append('\n')
            i++
        }

        out.append('\n')
        var foundTotal = false
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (!foundTotal) {
                if (trimmed.startsWith(TOTAL_RAM_LABEL)) {
                    foundTotal = true
                    out.append(line).append('\n')
                }
            } else if (trimmed.startsWith(FREE_RAM_LABEL) || trimmed.startsWith(USED_RAM_LABEL)) {
                out.append(line).append('\n')
            }
            i++
        }

        return out.toString()
    }

    private fun closeQuietly(shell: Shell) {
        try {
            shell.close()
        } catch (e: IOException) {
            Log.w(TAG, "Failed to close non-root shell", e)
        }
    }
}
