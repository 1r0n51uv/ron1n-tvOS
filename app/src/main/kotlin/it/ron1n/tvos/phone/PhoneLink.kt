package it.ron1n.tvos.phone

import android.app.Activity
import it.ron1n.tvos.ui.GlassDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import it.ron1n.tvos.core.server.HttpRequest
import it.ron1n.tvos.core.server.HttpResponse
import it.ron1n.tvos.core.server.LocalServer
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * «Dal telefono» (ADR 0030): finestra con un QR che apre una pagina servita dalla TV. Il server
 * vive solo finché la finestra è aperta.
 */
object PhoneLink {

    /** L'indirizzo della TV sulla rete di casa, se c'è. */
    fun localAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    fun qr(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { if (m[it % size, it / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    /**
     * Mostra il QR e serve [handler]. [onDone] dice a [handler] quando chiudere: la finestra si
     * chiude da sola quando [handler] torna una risposta con [closeAfter] vero.
     */
    fun show(activity: Activity, title: Int, hint: Int, handler: (HttpRequest) -> Pair<HttpResponse, Boolean>) {
        val ip = localAddress() ?: return GlassDialog.Builder(activity).setTitle(title).setMessage(it.ron1n.tvos.R.string.phone_no_network).setPositiveButton(android.R.string.ok, null).show().let {}
        lateinit var dialog: Dialog
        val server = LocalServer { req ->
            val (resp, close) = handler(req)
            if (close) activity.runOnUiThread { runCatching { dialog.dismiss() } }
            resp
        }
        val url = "http://$ip:${server.start()}/"
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(activity.dp(24), activity.dp(16), activity.dp(24), activity.dp(8))
            addView(ImageView(activity).apply { setImageBitmap(qr(url, 360)) }, LinearLayout.LayoutParams(activity.dp(220), activity.dp(220)))
            addView(activity.label(url, 18f, bold = true, color = 0xFFFFFFFF.toInt()).apply { setShadowLayer(0f, 0f, 0f, 0) }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = activity.dp(10) })
            addView(activity.label(activity.getString(hint), 14f, color = 0xFFC8CCD6.toInt()).apply { gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = activity.dp(6) })
        }
        dialog = GlassDialog.Builder(activity).setTitle(title).setView(box).setNegativeButton(android.R.string.cancel, null).create()
        dialog.setOnDismissListener { server.close() }
        dialog.show()
    }

    /** Pagina con un campo di testo e un pulsante; invia `value` a [action] con POST. */
    fun page(title: String, label: String, action: String, message: String = ""): String = """
        <!doctype html><html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${esc(title)}</title><style>body{font-family:system-ui;margin:0;padding:24px;background:#0e1222;color:#f2f4f8}
        input,button{font-size:18px;padding:14px;border-radius:12px;border:0;width:100%;box-sizing:border-box;margin-top:12px}
        button{background:#6ea8fe;color:#0e1222;font-weight:600}.m{margin-top:16px;color:#7fe0a0}</style></head>
        <body><h2>${esc(title)}</h2><form method="post" action="$action"><label>${esc(label)}</label>
        <input name="value" autofocus autocomplete="off" autocapitalize="off"><button>Invia</button></form>
        <div class="m">${esc(message)}</div></body></html>""".trimIndent()

    /** Pagina per l'account IPTV: server (o indirizzo M3U), utente e password; se l'utente è vuoto è una playlist M3U. */
    fun iptvPage(title: String, message: String = ""): String = """
        <!doctype html><html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${esc(title)}</title><style>body{font-family:system-ui;margin:0;padding:24px;background:#0e1222;color:#f2f4f8}
        input,button{font-size:18px;padding:14px;border-radius:12px;border:0;width:100%;box-sizing:border-box;margin-top:12px}
        button{background:#6ea8fe;color:#0e1222;font-weight:600}.m{margin-top:16px;color:#7fe0a0}small{color:#9aa}</style></head>
        <body><h2>${esc(title)}</h2><form method="post" action="/iptv">
        <label>Server Xtream (http://host:porta) o indirizzo della playlist M3U</label><input name="server" autofocus autocomplete="off" autocapitalize="off">
        <label>Utente <small>(vuoto per una playlist M3U)</small></label><input name="user" autocomplete="off" autocapitalize="off">
        <label>Password</label><input name="pass" type="password" autocomplete="off"><button>Salva</button></form>
        <div class="m">${esc(message)}</div></body></html>""".trimIndent()

    /** Pagina di backup: scarica il file di sync, importane uno, leggi il log (ADR 0009, 0025). */
    fun backupPage(title: String, message: String = ""): String = """
        <!doctype html><html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${esc(title)}</title><style>body{font-family:system-ui;margin:0;padding:24px;background:#0e1222;color:#f2f4f8}
        textarea,button,a.b{font-size:18px;padding:14px;border-radius:12px;border:0;width:100%;box-sizing:border-box;margin-top:12px;display:block;text-align:center;text-decoration:none}
        textarea{height:160px;font-size:14px}button,a.b{background:#6ea8fe;color:#0e1222;font-weight:600}.m{margin-top:16px;color:#7fe0a0}</style></head>
        <body><h2>${esc(title)}</h2><a class="b" href="/sync.json" download="ron1n-tvos-sync.json">Scarica il file di sync</a>
        <a class="b" href="/log.txt">Leggi il log</a>
        <form method="post" action="/import"><label>Importa: incolla il contenuto di un file di sync</label><textarea name="value"></textarea><button>Importa</button></form>
        <div class="m">${esc(message)}</div></body></html>""".trimIndent()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
