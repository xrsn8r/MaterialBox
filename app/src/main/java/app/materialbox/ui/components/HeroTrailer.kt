package app.materialbox.ui.components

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
          html,body{margin:0;height:100%;overflow:hidden;background:#000}
          #p{position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);
             width:max(100vw,calc(100vh*16/9))!important;height:max(100vh,calc(100vw*9/16))!important;border:0;pointer-events:none}
        </style></head><body><div id="p"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
          function onYouTubeIframeAPIReady(){
            new YT.Player('p',{videoId:'$id',host:'https://www.youtube-nocookie.com',
              playerVars:{autoplay:1,mute:1,controls:0,loop:1,playlist:'$id',playsinline:1,rel:0,
                iv_load_policy:3,disablekb:1,fs:0,cc_load_policy:0,origin:'https://materialbox.app'},
              events:{
                onReady:function(e){e.target.mute();try{e.target.unloadModule('captions');}catch(x){}e.target.playVideo();},
                onStateChange:function(e){ if(e.data==1){ try{e.target.unloadModule('captions');e.target.unloadModule('cc');}catch(x){} Bridge.playing(); } },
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
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : WebView(ctx) {
                // Never take touches: swipes and taps belong to the hero underneath.
                @SuppressLint("ClickableViewAccessibility")
                override fun dispatchTouchEvent(event: MotionEvent?) = false
            }.apply {
                setBackgroundColor(Color.BLACK)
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
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}
