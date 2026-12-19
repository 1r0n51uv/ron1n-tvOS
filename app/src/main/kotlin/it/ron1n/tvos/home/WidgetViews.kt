package it.ron1n.tvos.home

import it.ron1n.tvos.firetv.HomeFixService
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.widgets.Match
import it.ron1n.tvos.widgets.WeatherData
import it.ron1n.tvos.widgets.WeatherIcons
import it.ron1n.tvos.widgets.WeatherRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Widget Meteo (ADR 0015). Compatto = per la colonna a destra; altrimenti con tre giorni di previsione. */
class WeatherWidget(c: Context, private val compact: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) : GlassFrame(c, 26f, lensDp = 12f) {
    private val icon = ImageView(c)
    private val temp = c.label(sizeSp = if (compact) 36f else 44f)
    private val text = c.label(sizeSp = 14f)
    private val place = c.label(sizeSp = 13f, color = Palette.TEXT_DIM).apply { maxLines = 1 }
    private val forecast = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
    private val details = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    /** Si allarga da solo col focus (Impostazioni → Widget) invece che con OK. */
    var autoExpand = true
    var expanded = false
        private set
    private val autoOpen = Runnable { if (isFocused) setExpanded(true) }
    private var heightAnim: android.animation.ValueAnimator? = null

    /**
     * Allarga o richiude in orizzontale con un'animazione morbida: il widget accanto (memoria) si stringe e sfuma, questo prende
     * tutta la riga e mostra i giorni dopo.
     */
    fun setExpanded(on: Boolean) {
        if (!compact || expanded == on) return
        expanded = on
        val row = parent as? LinearLayout ?: return
        val other = (0 until row.childCount).map { row.getChildAt(it) }.firstOrNull { it !== this } ?: return
        val olp = other.layoutParams as? LinearLayout.LayoutParams ?: return
        val mylp = layoutParams as? LinearLayout.LayoutParams ?: return
        details.visibility = if (on) View.VISIBLE else View.GONE
        if (on) { details.alpha = 0f; details.animate().alpha(1f).setDuration(240).setStartDelay(140).start() }
        other.animate().alpha(if (on) 0f else 1f).setDuration(220).start()
        heightAnim?.cancel()
        heightAnim = android.animation.ValueAnimator.ofFloat(olp.weight, if (on) 0f else 1f).apply {
            duration = 320; interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            val gap = mylp.rightMargin.takeIf { it > 0 } ?: dp(8)
            addUpdateListener { a ->
                val w = a.animatedValue as Float
                olp.weight = w; other.layoutParams = olp
                mylp.rightMargin = (gap * w).toInt(); layoutParams = mylp
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { other.visibility = if (on) View.GONE else View.VISIBLE; if (!on) { mylp.rightMargin = gap; layoutParams = mylp } }
                override fun onAnimationStart(animation: android.animation.Animator) { other.visibility = View.VISIBLE }
            })
            start()
        }
    }

    init { run {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }
        if (compact) {
            // Versione quadrata: icona e gradi sopra, la descrizione sotto.
            box.gravity = Gravity.CENTER
            box.setPadding(dp(8), dp(8), dp(8), dp(8))
            box.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(icon, LinearLayout.LayoutParams(dp(38), dp(38)))
                addView(temp.apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 26f) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
            })
            box.addView(text.apply { setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 1; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
            // Allargato in orizzontale: accanto a oggi, domani e i due giorni dopo (prende il posto del widget memoria).
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                addView(box, LinearLayout.LayoutParams(dp(112), MATCH))
                addView(details.apply { visibility = View.GONE }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(12) })
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            focusScale(1.04f)
            setOnClickListener { if (!autoExpand && !expanded) setExpanded(true) else onClick() }
            setOnLongClickListener { onLongClick(); true }
            val scaleL = onFocusChangeListener
            setOnFocusChangeListener { v, has -> scaleL?.onFocusChange(v, has); removeCallbacks(autoOpen); if (!has) setExpanded(false) else if (autoExpand) postDelayed(autoOpen, 450) }
            // Allargato, la memoria accanto è nascosta: → richiude il meteo e passa alla memoria (prima → non andava da nessuna parte).
            setOnKeyListener { _, code, e ->
                if (code != android.view.KeyEvent.KEYCODE_DPAD_RIGHT || !expanded) return@setOnKeyListener false
                if (e.action == android.view.KeyEvent.ACTION_DOWN) {
                    val row = parent as? LinearLayout
                    val other = row?.let { r -> (0 until r.childCount).map { r.getChildAt(it) }.firstOrNull { it !== this } }
                    removeCallbacks(autoOpen)
                    setExpanded(false)
                    // A fine animazione: finché la memoria è larga zero il focus non ci va.
                    other?.let { o -> o.visibility = View.VISIBLE; o.postDelayed({ if (o.isShown) o.requestFocus() }, 340) }
                }
                true
            }
            return@run
        }
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon, LinearLayout.LayoutParams(dp(if (compact) 48 else 56), dp(if (compact) 48 else 56)))
            addView(temp, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) })
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                addView(text)
                if (!compact) addView(place, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(12) })
        }
        box.addView(top)
        box.addView(forecast, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        focusScale(1.04f)
        setOnClickListener { onClick() }
        setOnLongClickListener { onLongClick(); true }
    } }

    fun bind(w: WeatherData?) {
        val c = context
        forecast.removeAllViews()
        details.removeAllViews()
        if (compact && w != null) {
            val dn = SimpleDateFormat("EEE", Locale.getDefault()); val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            w.days.drop(1).take(3).forEachIndexed { i, d ->
                val name = if (i == 0) c.getString(R.string.weather_tomorrow) else runCatching { dn.format(iso.parse(d.date)!!) }.getOrDefault("").replaceFirstChar { it.titlecase() }
                details.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    addView(c.label(name, 12f, bold = i == 0).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
                    addView(ImageView(c).apply { setImageBitmap(WeatherIcons.get(d.code, true, c.dp(18))) }, LinearLayout.LayoutParams(c.dp(18), c.dp(18)))
                    addView(c.label(c.getString(R.string.temp_range, d.max, d.min), 12f).apply { maxLines = 1 }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = c.dp(4) })
                }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (i > 0) topMargin = c.dp(4) })
            }
        }
        if (w == null) {
            icon.setImageBitmap(null)
            temp.text = "--°"
            text.setText(R.string.widget_loading)
            place.text = ""
            return
        }
        icon.setImageBitmap(WeatherIcons.get(w.code, w.day, c.dp(56)))
        temp.text = c.getString(R.string.temp, w.temp)
        text.text = c.getString(WeatherRepository.describe(w.code, w.day))
        place.text = c.getString(R.string.weather_place, w.place, w.max, w.min)
        val dayName = SimpleDateFormat("EEE", Locale.getDefault())
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        w.days.drop(1).take(if (compact) 1 else 3).forEach { d ->
            val name = if (compact) c.getString(R.string.weather_tomorrow)
            else runCatching { dayName.format(iso.parse(d.date)!!) }.getOrDefault("").replaceFirstChar { it.titlecase() }
            forecast.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(c.label(name, 13f, color = Palette.TEXT_DIM))
                addView(ImageView(c).apply { setImageBitmap(WeatherIcons.get(d.code, true, c.dp(22))) },
                    LinearLayout.LayoutParams(c.dp(22), c.dp(22)).apply { leftMargin = c.dp(6) })
                addView(c.label(c.getString(R.string.temp_range, d.max, d.min), 13f),
                    LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = c.dp(6) })
            }, LinearLayout.LayoutParams(if (compact) WRAP else 0, WRAP, if (compact) 0f else 1f))
        }
    }
}

/** Widget Calcio (ADR 0015): partite in corso, poi quelle delle squadre preferite, poi le prossime. */
class FootballWidget(c: Context, private var rowsShown: Int, onClick: () -> Unit, onLongClick: () -> Unit) : GlassFrame(c, 26f, lensDp = 12f) {
    private val matches = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    init {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            addView(c.label(c.getString(R.string.widget_football), 12f, bold = true, color = Palette.TEXT_DIM))
            addView(matches, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        }
        addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        focusScale(1.04f)
        setOnClickListener { onClick() }
        setOnLongClickListener { onLongClick(); true }
    }

    fun bind(list: List<Match>) {
        val c = context
        matches.removeAllViews()
        if (list.isEmpty()) {
            matches.addView(c.label(c.getString(R.string.widget_football_empty), 13f, color = Palette.TEXT_DIM))
            return
        }
        list.take(rowsShown).forEach { matches.addView(line(c, it), LinearLayout.LayoutParams(MATCH, c.dp(32))) }
    }

    private fun line(c: Context, m: Match): View = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val status = when {
            m.live -> c.label(m.detail.ifEmpty { "LIVE" }, 12f, bold = true, color = Palette.LIVE)
            m.finished -> c.label(c.getString(R.string.match_finished), 12f, color = Palette.TEXT_DIM)
            else -> c.label(startText(m.startMs), 12f, color = Palette.TEXT_DIM)
        }
        addView(status.apply { maxLines = 1; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f) }, LinearLayout.LayoutParams(c.dp(44), WRAP))
        addView(logo(c, m.homeLogo))
        addView(c.label(m.home, 13f).apply { maxLines = 1; gravity = Gravity.END },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = c.dp(5) })
        val score = if (m.live || m.finished) "${m.homeScore}-${m.awayScore}" else "-"
        addView(c.label(score, 13f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(c.dp(30), WRAP))
        addView(c.label(m.away, 13f).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = c.dp(5) })
        addView(logo(c, m.awayLogo))
    }

    private fun logo(c: Context, url: String) = ImageView(c).apply {
        layoutParams = LinearLayout.LayoutParams(c.dp(18), c.dp(18))
        if (url.isNotEmpty()) load(url)
    }

    private fun startText(ms: Long): String {
        val now = System.currentTimeMillis()
        val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US).let { it.format(Date(ms)) == it.format(Date(now)) }
        return SimpleDateFormat(if (sameDay) "HH:mm" else "EEE HH:mm", Locale.getDefault()).format(Date(ms))
    }
}

/**
 * Widget Memoria, quadrato: anello con la percentuale e «Libera». OK chiude le app in secondo piano
 * (come il tvOS-Launcher) e mostra quanta memoria è tornata libera.
 */
class MemoryWidget(c: Context) : GlassFrame(c, 26f, lensDp = 12f) {
    private val ring = Ring(c)
    private val detail = c.label(sizeSp = 11f, color = Palette.TEXT_DIM)

    init {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(8), dp(6), dp(8))
            addView(ring, LinearLayout.LayoutParams(dp(50), dp(50)))
            addView(detail.apply { maxLines = 1; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4) })
        }
        addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        focusScale(1.04f)
        contentDescription = c.getString(R.string.widget_memory)
        setOnClickListener { free() }
    }

    /** Chiude i processi in secondo piano di tutte le altre app e riferisce quanta RAM si è liberata. */
    private fun free() {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val before = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
        val pm = context.packageManager
        pm.getInstalledApplications(0).filter { it.packageName != context.packageName }.forEach { runCatching { am.killBackgroundProcesses(it.packageName) } }
        postDelayed({
            refresh()
            val after = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
            android.widget.Toast.makeText(context, context.getString(R.string.memory_freed, ((after - before).coerceAtLeast(0) / 1_048_576).toInt()), android.widget.Toast.LENGTH_SHORT).show()
        }, 900)
    }

    fun refresh() {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        if (info.totalMem <= 0) return
        val usedPct = (((info.totalMem - info.availMem) * 100) / info.totalMem).toInt().coerceIn(0, 100)
        ring.percent = usedPct
        detail.text = "$usedPct% · ${gb(info.totalMem - info.availMem)} GB"
    }

    private fun gb(bytes: Long) = String.format(Locale.getDefault(), "%.1f", bytes / 1_073_741_824.0)

    private class Ring(c: Context) : View(c) {
        var percent = 0
            set(v) { field = v; invalidate() }
        private val rect = RectF()
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

        override fun onDraw(canvas: Canvas) {
            val w = dp(5).toFloat()
            p.strokeWidth = w
            rect.set(w, w, width - w, height - w)
            p.color = 0x33FFFFFF
            canvas.drawArc(rect, 0f, 360f, false, p)
            p.color = if (percent > 85) Palette.LIVE else 0xFF3DDBC0.toInt()
            canvas.drawArc(rect, -90f, 360f * percent / 100f, false, p)
        }
    }
}

/**
 * Un dispositivo collegato all'HDMI (0.19.2): l'immagine del dispositivo (Switch, PS5, PC; per gli altri l'icona e il nome),
 * il nome e la porta; attenuato se è in standby. OK passa a quell'ingresso.
 */
/** [compact]: piccolo, tre per riga dentro il rettangolo delle sorgenti (quando ce n'è più d'una). */
class InputTile(c: Context, val device: it.ron1n.tvos.inputs.HdmiInputs.Device, onClick: () -> Unit, onLongClick: () -> Unit, private val compact: Boolean = false) : GlassFrame(c, if (compact) 16f else 22f, lensDp = 10f) {
    /** L'immagine (o l'icona): senza focus al centro, col focus sale e lascia posto al nome. */
    private val art: View
    /** Quanto è alta l'immagine rispetto al centro, in frazione dell'altezza (le immagini hanno il logo nella parte alta). */
    private val artRise: Float
    /** Il nome e la porta con la sfumatura scura dietro: compaiono solo col focus. */
    private val caption = mutableListOf<View>()

    init {
        clipToOutline = true
        isFocusable = true
        val asset = device.kind.asset
        val bmp = asset?.let { a -> cache.getOrPut(a) { runCatching { c.assets.open(a).use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull() } }
        if (bmp != null) {
            // Dietro, il colore dell'angolo in alto dell'immagine: quando scende al centro, sopra non resta una striscia scura.
            addView(android.view.View(c).apply { setBackgroundColor(bmp.getPixel(bmp.width / 2, 2)) }, FrameLayout.LayoutParams(MATCH, MATCH))
            art = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp) }
            addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
            // Nelle immagini quadrate il logo sta tra l'8% e il 58% dell'altezza: centro al 33%.
            artRise = 0.17f
        } else {
            // Senza foto: il colore del marchio e l'icona del tipo (console, PC, decoder…).
            val k = device.kind
            addView(android.view.View(c).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(k.color, (k.color and 0x00FFFFFF) or 0x99000000.toInt())) },
                FrameLayout.LayoutParams(MATCH, MATCH))
            art = ImageView(c).apply { setImageResource(k.icon); alpha = 0.95f }
            val icon = if (compact) 30 else 46
            addView(art, FrameLayout.LayoutParams(dp(icon), dp(icon), Gravity.CENTER).apply { bottomMargin = dp(if (compact) 22 else 32) })
            artRise = 0f
        }
        caption += android.view.View(c).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xCC000000.toInt())) }
            .also { addView(it, FrameLayout.LayoutParams(MATCH, dp(if (compact) 38 else 52), Gravity.BOTTOM)) }
        caption += LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            if (compact) setPadding(dp(6), 0, dp(6), dp(5)) else setPadding(dp(10), 0, dp(10), dp(8))
            addView(c.label(device.name, if (compact) 10f else 13f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(c.label(device.portLabel + if (device.standby) "  ·  " + c.getString(R.string.input_standby) else "", if (compact) 8f else 10f, color = Palette.TEXT_DIM).apply { maxLines = 1 })
        }.also { addView(it, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM)) }
        alpha = if (device.standby) 0.6f else 1f
        caption.forEach { it.alpha = 0f }
        setOnFocusChangeListener { _, has -> showCaption(has, animate = true) }
        focusScale(1.06f)
        setOnClickListener { onClick() }
        setOnLongClickListener { onLongClick(); true }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        showCaption(hasFocus(), animate = false)
    }

    /** Senza focus l'immagine al centro e niente scritte; col focus sale e compaiono nome e porta. */
    private fun showCaption(on: Boolean, animate: Boolean) {
        val down = if (on) 0f else if (artRise > 0f) height * artRise else dp(if (compact) 11 else 16).toFloat()
        val a = if (on) 1f else 0f
        if (animate) {
            art.animate().translationY(down).setDuration(220).start()
            caption.forEach { it.animate().alpha(a).setDuration(220).start() }
        } else {
            art.animate().cancel(); art.translationY = down
            caption.forEach { it.animate().cancel(); it.alpha = a }
        }
    }

    private companion object { val cache = HashMap<String, android.graphics.Bitmap?>() }
}


/**
 * Lo stato della rete accanto all'orologio: il Wi-Fi con le tacche accese secondo il segnale (verde pieno, giallo, arancio, rosso),
 * il cavo (Ethernet) tutto acceso in azzurro, niente rete in grigio con la barra. Si aggiorna ogni 5 secondi finché si vede.
 * OK apre le impostazioni di rete.
 */
class NetworkWidget(c: Context) : GlassFrame(c, 21f, lensDp = 10f) {
    private val icon = WifiBars(c)
    private val tick = object : Runnable { override fun run() { refresh(); postDelayed(this, 5_000) } }

    init {
        addView(icon, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        focusScale(1.08f)
        setOnClickListener {
            runCatching { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
                .onFailure { runCatching { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) } }
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); removeCallbacks(tick); if (v == View.VISIBLE) post(tick) }

    @Suppress("DEPRECATION")
    fun refresh() {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val (level, kind) = when {
            caps == null -> -1 to WifiBars.NONE
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> 4 to WifiBars.ETHERNET
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> {
                val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                val rssi = runCatching { wm?.connectionInfo?.rssi }.getOrNull() ?: -100
                android.net.wifi.WifiManager.calculateSignalLevel(rssi, 5) to WifiBars.WIFI
            }
            else -> 2 to WifiBars.WIFI
        }
        icon.set(level, kind)
        contentDescription = when (kind) { WifiBars.NONE -> context.getString(R.string.net_none); WifiBars.ETHERNET -> context.getString(R.string.net_ethernet); else -> context.getString(R.string.net_wifi, level) }
    }
}

/** Il ventaglio del Wi-Fi: un punto e tre archi; [level] 0..4 dice quanti se ne accendono e di che colore. */
class WifiBars(c: Context) : View(c) {
    private var level = -1
    private var kind = NONE
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND }
    private val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    fun set(level: Int, kind: Int) { if (this.level != level || this.kind != kind) { this.level = level; this.kind = kind; invalidate() } }

    private fun color(): Int = when {
        kind == ETHERNET -> 0xFF5AC8FA.toInt()
        kind == NONE -> 0xFF8E8E93.toInt()
        level >= 4 -> 0xFF34C759.toInt()
        level == 3 -> 0xFF8BD450.toInt()
        level == 2 -> 0xFFFFCC00.toInt()
        level == 1 -> 0xFFFF9500.toInt()
        else -> 0xFFFF3B30.toInt()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h * 0.86f
        val stroke = w * 0.11f
        paint.strokeWidth = stroke
        val on = color(); val off = 0x40FFFFFF
        // Tacche accese: il punto da 1, poi un arco ogni livello (4 = tutti).
        val lit = when { kind == NONE -> 0; kind == ETHERNET -> 4; else -> level.coerceIn(0, 4) }
        dot.color = if (lit >= 1 || (kind == WIFI && level == 0)) on else off
        canvas.drawCircle(cx, cy - stroke * 0.3f, stroke * 0.85f, dot)
        for (i in 1..3) {
            val r = h * (0.24f + 0.22f * i)
            paint.color = if (lit >= i + 1) on else off
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, 225f, 90f, false, paint)
        }
        if (kind == NONE) {
            paint.color = 0xFFFF3B30.toInt()
            canvas.drawLine(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.82f, paint)
        }
    }

    companion object { const val NONE = 0; const val WIFI = 1; const val ETHERNET = 2 }
}

/** Il pulsante tondo accanto all'orologio che apre le Impostazioni della Fire TV (senza che il fix della home le chiuda). */
class SettingsShortcut(c: Context) : GlassFrame(c, 21f, lensDp = 10f) {
    init {
        addView(ImageView(c).apply { setImageResource(R.drawable.ic_settings) }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        contentDescription = c.getString(R.string.set_tv_settings)
        focusScale(1.08f)
        setOnClickListener {
            HomeFixService.allowStockHome(5_000)
            runCatching { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
        }
    }
}
