package it.ron1n.tvos.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Il trailer nello sfondo della home dopo qualche secondo di focus fermo su un titolo (come Nuvio).
 * Usa il player incorporabile ufficiale di YouTube in una WebView, creata solo quando serve e
 * distrutta appena finisce, per non tenere in memoria 100 MB a riposo. Parte muto (salvo impostazione)
 * e compare in dissolvenza solo quando YouTube dice che sta davvero riproducendo; se il video non è
 * incorporabile (errore 101/150) non si vede nulla.
 */
class TrailerView(context: Context) : FrameLayout(context) {
    private var web: WebView? = null
    private val main = Handler(Looper.getMainLooper())
    private var videoId = ""

    init { alpha = 0f; setBackgroundColor(Color.BLACK); isClickable = false; isFocusable = false; descendantFocusability = FOCUS_BLOCK_DESCENDANTS }

    val active get() = web != null

    @SuppressLint("SetJavaScriptEnabled")
    fun play(id: String, sound: Boolean, onFail: () -> Unit = {}, onPlaying: () -> Unit = {}) {
        if (id == videoId && web != null) return
        stop(immediate = true)
        videoId = id
        android.util.Log.i("ron1n", "I/Trailer: avvio $id")
        val w = runCatching { WebView(context) }.onFailure { android.util.Log.w("ron1n", "W/Trailer: WebView non disponibile: ${it.message}") }.getOrNull() ?: return onFail()
        web = w
        w.apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = false
            isClickable = false
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(object {
                @JavascriptInterface fun playing() { android.util.Log.i("ron1n", "I/Trailer: in riproduzione"); main.post { if (web === w) { animate().alpha(1f).setDuration(700).start(); onPlaying() } } }
                @JavascriptInterface fun ended() { main.post { if (web === w) stop() } }
                @JavascriptInterface fun error(code: Int) { android.util.Log.w("ron1n", "W/Trailer: errore YouTube $code"); main.post { if (web === w) { stop(); onFail() } } }
            }, "Android")
        }
        // Il video è 16:9 come lo schermo: la WebView riempie tutto e YouTube lo adatta.
        addView(w, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val vol = if (sound) "e.target.unMute();e.target.setVolume(35);" else "e.target.mute();"
        val html = """<html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
<body style="margin:0;background:#000;overflow:hidden"><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
function onYouTubeIframeAPIReady(){
 new YT.Player('p',{width:'100%',height:'100%',videoId:'$id',
  playerVars:{autoplay:1,mute:${if (sound) 0 else 1},controls:0,disablekb:1,fs:0,modestbranding:1,rel:0,iv_load_policy:3,playsinline:1,cc_load_policy:0,loop:0,origin:'https://www.youtube.com'},
  events:{onReady:function(e){$vol e.target.playVideo();},
   onStateChange:function(e){if(e.data==1)Android.playing();if(e.data==0)Android.ended();},
   onError:function(e){Android.error(e.data);}}});}
</script></body></html>"""
        w.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "utf-8", null)
    }

    fun stop(immediate: Boolean = false) {
        val w = web ?: return
        web = null
        videoId = ""
        val done = Runnable { runCatching { removeView(w); w.stopLoading(); w.loadUrl("about:blank"); w.destroy() } }
        if (immediate) { alpha = 0f; done.run() } else animate().alpha(0f).setDuration(350).withEndAction(done).start()
    }
}
