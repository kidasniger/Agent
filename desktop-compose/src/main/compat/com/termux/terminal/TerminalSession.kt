package com.termux.terminal

import java.io.File
import java.util.concurrent.Executors

/**
 * TerminalSession Termux → PTY réel (pty4j) sur desktop, avec repli sur
 * ProcessBuilder + tubes si le PTY natif est indisponible.
 * L'API est celle consommée par TerminalController : write(String),
 * finishIfRunning(), emulator, client.
 */
class TerminalSession(
    private val shellPath: String,
    private val cwdPath: String,
    private val argv: Array<String>,
    private val env: Array<String>,
    transcriptRows: Int,
    val client: TerminalSessionClient?
) {
    @Volatile var emulator: TerminalEmulator? = null
        private set

    var process: Process? = null
        private set

    private val readerPool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "terminal-reader").apply { isDaemon = true }
    }

    val ptyProcess: Process?

    init {
        emulator = TerminalEmulator(this, transcriptRows)
        val startDir = File(cwdPath).takeIf { it.isDirectory } ?: File(System.getProperty("user.home") ?: ".")
        val argvFull = if (argv.isEmpty()) arrayOf(shellPath) else arrayOf(shellPath, *argv)

        // 1) Tentative PTY réel (pty4j) — dimensions initiales 80×24.
        var proc: Process? = null
        runCatching {
            val builder = com.pty4j.PtyProcessBuilder(argvFull)
                .setDirectory(startDir.absolutePath)
                .setEnvironment(hashMapOf(*env.map { e ->
                    val i = e.indexOf('='); e.substring(0, i) to e.substring(i + 1)
                }.toTypedArray()))
                .setInitialColumns(80)
                .setInitialRows(24)
            val pty = builder.start()
            proc = pty
        }
        // 2) Repli : tubes simples (pas de TTY — bash passe en mode non interactif).
        if (proc == null) {
            runCatching {
                val pb = ProcessBuilder(*argvFull)
                pb.directory(startDir)
                env.forEach { e ->
                    val i = e.indexOf('=')
                    if (i > 0) pb.environment()[e.substring(0, i)] = e.substring(i + 1)
                }
                proc = pb.start()
            }
        }
        ptyProcess = proc

        proc?.let { p ->
            readerPool.submit {
                try {
                    val input = p.inputStream
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        emulator?.append(buf, n)
                    }
                } catch (_: Exception) {
                } finally {
                    client?.onSessionFinished(this)
                }
            }
        }
    }

    fun write(data: String) {
        write(data.toByteArray())
    }

    fun write(data: ByteArray) {
        try {
            process?.outputStream?.apply { write(data); flush() }
        } catch (_: Exception) {
        }
    }

    fun finishIfRunning() {
        try {
            process?.destroy()
            readerPool.shutdownNow()
        } catch (_: Exception) {
        }
    }

    /** Redimensionner (pty4j). */
    fun resizePty(cols: Int, rows: Int) {
        val emu = emulator ?: return
        emu.resize(cols, rows)
        (ptyProcess as? com.pty4j.PtyProcess)?.setWinSize(com.pty4j.WinSize(cols, rows))
    }

    val isRunning: Boolean get() = process?.isAlive == true
}
