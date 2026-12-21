package app.materialbox.ui.components

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** Trailers autoplay only on Wi-Fi (unmetered networks). */
fun isUnmetered(context: Context): Boolean =
    context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false

/** The embed page; the player is sized to cover the hero like the artwork does. */
internal fun trailerHtml(youtubeId: String): String {
    val id = youtubeId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    return """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
          html,body{margin:0;width:100%;height:100%;overflow:hidden;background:transparent}
          #p{position:absolute;border:0;pointer-events:none}
        </style></head><body><div id="p"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
          // Cover the whole hero like the artwork does, measured from the real window (the
          // WebView may load before it has its final size), plus extra height so YouTube's
          // title bar and "More videos" strip fall outside the visible area.
          function fit(){
            var f=document.getElementById('p'); if(!f) return;
            var w=window.innerWidth, h=window.innerHeight; if(!w||!h) return;
            var H=h+2*Math.max(90,h*0.12), W=H*16/9;
            if(W<w){ W=w; H=W*9/16; }
            f.style.width=W+'px'; f.style.height=H+'px';
            f.style.left=((w-W)/2)+'px'; f.style.top=((h-H)/2)+'px';
          }
          window.addEventListener('resize',fit);
          function onYouTubeIframeAPIReady(){
            new YT.Player('p',{videoId:'$id',host:'https://www.youtube-nocookie.com',
              playerVars:{autoplay:1,mute:1,controls:0,loop:1,playlist:'$id',playsinline:1,rel:0,
                iv_load_policy:3,disablekb:1,fs:0,cc_load_policy:0,origin:'https://materialbox.app'},
              events:{
                onReady:function(e){fit();e.target.mute();try{e.target.unloadModule('captions');}catch(x){}e.target.playVideo();},
                onStateChange:function(e){ fit(); if(e.data==0) e.target.playVideo(); if(e.data==1){ try{e.target.unloadModule('captions');e.target.unloadModule('cc');}catch(x){} Bridge.playing(); } },
                onError:function(){ Bridge.failed(); }
              }});
          }
        </script></body></html>
    """.trimIndent()
}

/**
 * Muted YouTube trailer drawn behind the hero's text. Touches pass through to the pager.
 * [onPlaying] fires once the video is actually playing, so the artwork stays until then.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HeroTrailer(youtubeId: String, onPlaying: () -> Unit, onFailed: () -> Unit, modifier: Modifier = Modifier) {
    // Pause the trailer (and its JavaScript) while the app is in the background.
    var view by remember { mutableStateOf<WebView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val v = view
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> v?.onPause()
                Lifecycle.Event.ON_RESUME -> v?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : WebView(ctx) {
                // Never take touches: swipes and taps belong to the hero underneath.
                @SuppressLint("ClickableViewAccessibility")
                override fun dispatchTouchEvent(event: MotionEvent?) = false
            }.apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(Color.TRANSPARENT)
                isFocusable = false
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.domStorageEnabled = true
                addJavascriptInterface(object {
                    @JavascriptInterface fun playing() = post { onPlaying() }
                    @JavascriptInterface fun failed() = post { onFailed() }
                }, "Bridge")
                // A real origin: YouTube refuses embeds that don't identify where they're shown.
                loadDataWithBaseURL("https://materialbox.app/", trailerHtml(youtubeId), "text/html", "utf-8", null)
            }.also { view = it }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}
