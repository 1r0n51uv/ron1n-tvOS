package it.ron1n.tvos.apps

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import it.ron1n.tvos.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** Un'app installata che si può aprire dalla TV. */
class AppEntry(
    val packageName: String,
    val label: String,
    /** Il banner 16:9 delle app per TV, se c'è. */
    val banner: Drawable?,
    val icon: Drawable?,
    val launch: Intent,
)

/**
 * Le app installate (ADR 0008), lette in background e aggiornate quando se ne installa o
 * toglie una. Come in tvOS-Launcher: prima le app per TV (LEANBACK_LAUNCHER), poi le altre.
 */
class AppsRepository(private val context: Context, private val settings: AppSettings) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = reload()
    }

    init {
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        reload()
    }

    fun reload() {
        scope.launch {
            val list = load()
            _apps.value = list
            fillDockOnce(list)
        }
    }

    /** Le app del dock, nell'ordine salvato, saltando quelle disinstallate. */
    fun dock(all: List<AppEntry>, dock: List<String>?): List<AppEntry> {
        val byPkg = all.associateBy { it.packageName }
        return dock.orEmpty().mapNotNull { byPkg[it] }
    }

    fun addToDock(pkg: String) = settings.edit { s ->
        val d = s.dock.orEmpty()
        if (pkg in d) s else s.copy(dock = d + pkg)
    }

    fun removeFromDock(pkg: String) = settings.edit { s -> s.copy(dock = s.dock.orEmpty() - pkg) }

    fun moveInDock(pkg: String, delta: Int) = settings.edit { s ->
        val d = s.dock.orEmpty().toMutableList()
        val i = d.indexOf(pkg)
        val j = (i + delta).coerceIn(0, d.lastIndex)
        if (i < 0 || i == j) s else s.copy(dock = d.apply { add(j, removeAt(i)) })
    }

    fun launch(app: AppEntry): Boolean = runCatching {
        context.startActivity(Intent(app.launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    private fun fillDockOnce(list: List<AppEntry>) {
        if (settings.current.dock != null || list.isEmpty()) return
        // Prima volta: le app per TV, fino a 8.
        val first = list.filter { it.banner != null }.ifEmpty { list }.take(DOCK_START).map { it.packageName }
        settings.edit { if (it.dock == null) it.copy(dock = first) else it }
    }

    private fun load(): List<AppEntry> {
        val pm = context.packageManager
        val seen = LinkedHashMap<String, AppEntry>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            val found = runCatching { pm.queryIntentActivities(query, 0) }.getOrDefault(emptyList())
            for (info in found) {
                val ai = info.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == context.packageName || pkg in seen) continue
                val tv = category == Intent.CATEGORY_LEANBACK_LAUNCHER
                val launch = Intent(Intent.ACTION_MAIN).addCategory(category).setClassName(pkg, ai.name)
                seen[pkg] = AppEntry(
                    packageName = pkg,
                    label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg },
                    banner = if (tv) runCatching { ai.loadBanner(pm) ?: pm.getApplicationBanner(pkg) }.getOrNull() else null,
                    icon = runCatching { info.loadIcon(pm) }.getOrNull(),
                    launch = launch,
                )
            }
        }
        val collator = Collator.getInstance(Locale.ITALIAN)
        return seen.values.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private companion object {
        const val DOCK_START = 8
    }
}

