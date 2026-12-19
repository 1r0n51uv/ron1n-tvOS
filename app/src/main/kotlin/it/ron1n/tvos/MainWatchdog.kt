package it.ron1n.tvos

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Sentinella del thread principale (0.19.4): se l'interfaccia resta bloccata oltre [limitMs], scrive nel log dove si trova
 * (le righe dell'app nello stack), così i rallentamenti sulla TV si trovano dal logcat. Un campione ogni [limitMs] finché dura.
 */
object MainWatchdog {
    private const val limitMs = 700L
    @Volatile private var lastBeat = SystemClock.uptimeMillis()

    fun start() {
        val main = Handler(Looper.getMainLooper())
        val beat = object : Runnable { override fun run() { lastBeat = SystemClock.uptimeMillis(); main.postDelayed(this, 200) } }
        main.post(beat)
        Thread({
            var lastReport = 0L
            while (true) {
                try { Thread.sleep(250) } catch (_: InterruptedException) { return@Thread }
                val now = SystemClock.uptimeMillis(); val stuck = now - lastBeat
                if (stuck < limitMs || now - lastReport < limitMs) continue
                lastReport = now
                val st = Looper.getMainLooper().thread.stackTrace
                val own = st.filter { it.className.startsWith("it.ron1n") }.take(8)
                val top = st.take(6)
                android.util.Log.w("ron1n", "W/Lento: interfaccia ferma da ${stuck}ms · " +
                    (top + own).distinct().joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
            }
        }, "main-watchdog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
}
