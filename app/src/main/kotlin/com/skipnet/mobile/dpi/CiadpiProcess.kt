package com.skipnet.mobile.dpi

import android.content.Context
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * Owns the `ciadpi` child process (byedpi, MIT).
 *
 * The binary is shipped inside the APK as `libciadpi.so` and extracted into
 * the application native library directory, which is executable on all
 * supported Android versions. Arguments are passed as a list, never via a
 * shell.
 */
class CiadpiProcess(
    private val context: Context,
    private val onLog: (String) -> Unit,
) {
    private var process: Process? = null
    private var reader: Thread? = null

    fun binary(): File = File(context.applicationInfo.nativeLibraryDir, "libciadpi.so")

    @Synchronized
    fun start(args: List<String>): Result<Unit> {
        stop()

        val binary = binary()
        if (!binary.isFile) {
            return Result.failure(IllegalStateException("ciadpi не найден: ${binary.absolutePath}"))
        }
        if (!binary.canExecute()) {
            binary.setExecutable(true)
        }
        if (!binary.canExecute()) {
            return Result.failure(IllegalStateException("ciadpi не исполняемый: ${binary.absolutePath}"))
        }

        return try {
            val builder = ProcessBuilder(listOf(binary.absolutePath) + args)
            builder.redirectErrorStream(true)
            builder.environment()["LD_LIBRARY_PATH"] = context.applicationInfo.nativeLibraryDir
            val started = builder.start()
            process = started
            reader = Thread({ readLoop(started) }, "ciadpi-log").apply {
                isDaemon = true
                start()
            }
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /** Waits until ciadpi accepts TCP connections on the loopback port. */
    fun waitForPort(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val current = process
            if (current == null || !current.isAlive) return false
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 250)
                }
                return true
            } catch (_: Exception) {
                // not listening yet
            }
            Thread.sleep(50)
        }
        return false
    }

    fun isAlive(): Boolean = process?.isAlive == true

    @Synchronized
    fun stop() {
        val current = process
        process = null
        if (current != null) {
            runCatching { current.destroy() }
            try {
                if (!current.waitFor(800, TimeUnit.MILLISECONDS)) {
                    current.destroyForcibly()
                    current.waitFor(800, TimeUnit.MILLISECONDS)
                }
            } catch (_: Exception) {
            }
        }
        reader?.interrupt()
        reader = null
    }

    private fun readLoop(target: Process) {
        try {
            target.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isBlank()) continue
                    onLog(line.trim().take(300))
                }
            }
        } catch (_: Exception) {
        }
    }
}
