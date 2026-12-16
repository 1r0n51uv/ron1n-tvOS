package it.ron1n.tvos.core.log

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Log locale degli ultimi giorni (ADR 0025): un file al giorno `ron1n-AAAA-MM-GG.log`,
 * si tengono gli ultimi [keepDays] giorni e ogni file si ferma a [maxBytesPerDay].
 * Le scritture passano da un solo thread, così l'avvio non aspetta il disco.
 */
class RotatingLog(
    private val dir: File,
    private val keepDays: Int = 3,
    private val maxBytesPerDay: Long = 512 * 1024,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Copia ogni riga anche altrove (logcat), così si legge via adb anche sulle build release. */
    private val echo: (String) -> Unit = {},
    private val runner: (Runnable) -> Unit = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ron1n-log").apply { isDaemon = true }
    }::execute,
) {
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    /** Apre una sessione: toglie i file vecchi e scrive in testa le righe del profilo. */
    fun start(header: List<String>) = runner(Runnable {
        dir.mkdirs()
        append("=== avvio ===")
        header.forEach { append(it) }
        prune()
    })

    fun i(tag: String, message: String) = write("I", tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) = write("W", tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = write("E", tag, message, error)

    /** Un crash si scrive subito, sul thread che sta morendo: il processo sta per chiudersi. */
    @Synchronized
    fun crash(thread: String, error: Throwable) {
        dir.mkdirs()
        append("E/Crash: thread $thread\n" + error.stackTraceToString())
    }

    /** I file presenti, dal più recente. */
    /** Il testo del log degli ultimi giorni, dal più vecchio al più nuovo, per leggerlo dal telefono (QR). Max ~1 MB. */
    fun read(maxChars: Int = 1_000_000): String = files().sortedBy { it.name }.joinToString("\n") { runCatching { it.readText() }.getOrDefault("") }.takeLast(maxChars)

    fun files(): List<File> = (dir.listFiles { f -> f.name.matches(NAME) } ?: emptyArray())
        .sortedByDescending { it.name }

    private fun write(level: String, tag: String, message: String, error: Throwable? = null) = runner(Runnable {
        dir.mkdirs()
        append("$level/$tag: $message" + (error?.let { "\n" + it.stackTraceToString() } ?: ""))
    })

    @Synchronized
    private fun append(line: String) {
        echo(line)
        val now = Date(clock())
        val file = File(dir, "ron1n-${dayFormat.format(now)}.log")
        if (file.length() >= maxBytesPerDay) return
        file.appendText("${timeFormat.format(now)} $line\n")
    }

    private fun prune() {
        files().drop(keepDays).forEach { it.delete() }
    }

    private companion object {
        val NAME = Regex("""ron1n-\d{4}-\d{2}-\d{2}\.log""")
    }
}
