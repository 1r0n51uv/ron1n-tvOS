package it.ron1n.tvos.update

// Installazione presa da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/AppUpdater.java: downloadAndInstall,
// launchPackageInstallerSessionAsync, InstallStatusReceiver). Per ora solo la sessione di
// PackageInstaller; il ripiego via ADB e il FileProvider del launcher arrivano se servono.

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import it.ron1n.tvos.core.log.RotatingLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Scarica l'APK della release e lo passa all'installer di sistema, che chiede conferma. */
class AppUpdater(
    private val context: Context,
    private val checker: ReleaseChecker,
    private val http: OkHttpClient,
    private val log: RotatingLog,
) {
    suspend fun check(): Release? = try {
        checker.newerRelease().also { log.i(TAG, "controllo: ${it?.version ?: "nessuna novità"}") }
    } catch (e: Exception) {
        log.w(TAG, "controllo fallito: ${e.message}")
        null
    }

    suspend fun downloadAndInstall(release: Release, onProgress: (Float) -> Unit = {}, onInstall: () -> Unit = {}) {
        val apk = withContext(Dispatchers.IO) { download(release, onProgress) }
        log.i(TAG, "scaricata ${release.version} (${apk.length() / 1024} kB), installo")
        // Prima della consegna: l'esito può arrivare subito.
        onInstall()
        withContext(Dispatchers.IO) { install(apk) }
    }

    /** Confermata, il sistema sta installando davvero: l'avanzamento supera l'80%, dove resta fermo finché si aspetta la conferma. */
    fun working(): Boolean = runCatching { context.packageManager.packageInstaller.getSessionInfo(currentSession)?.let { it.progress > 0.85f } }.getOrNull() == true

    private fun download(release: Release, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "ron1n-tvos-${release.version}.apk")
        val request = Request.Builder().url(release.apkUrl).header("User-Agent", "ron1n-tvOS-Updater").build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "download HTTP ${response.code}" }
            val body = response.body!!
            val total = body.contentLength().takeIf { it > 0 }
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPct = -1
                body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total != null) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; onProgress(done.toFloat() / total) }
                        }
                    }
                }
            }
        }
        return file
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        // Una sessione di prima, rimasta in attesa di una conferma mai data, non deve intralciare questa.
        currentSession = -1
        installer.mySessions.forEach { s -> runCatching { installer.abandonSession(s.sessionId) } }
        val id = installer.createSession(params)
        currentSession = id
        installer.openSession(id).use { session ->
            session.openWrite("update.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val callback = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallStatusReceiver::class.java), flags,
            )
            session.commit(callback.intentSender)
        }
    }

    companion object {
        const val TAG = "Updater"

        /** La sessione dell'ultima installazione: gli esiti delle altre (es. quelle abbandonate) non contano. */
        @Volatile var currentSession = -1
            private set
    }
}

/** Riceve l'esito dall'installer e lo passa a [UpdateCoordinator]: se serve la conferma dell'utente apre la schermata di sistema. */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != AppUpdater.currentSession) return
        val updates = org.koin.java.KoinJavaComponent.get<UpdateCoordinator>(UpdateCoordinator::class.java)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                // CLEAR_TASK: usciti con Home da una conferma di prima, Android riporterebbe davanti quella, di una sessione che non c'è più.
                val opened = confirm != null && runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }.isSuccess
                if (opened) updates.confirming() else updates.installEnded(PackageInstaller.STATUS_FAILURE)
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                android.util.Log.w("ron1n", "installazione fallita ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                updates.installEnded(status)
            }
        }
    }
}
