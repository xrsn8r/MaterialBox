package app.materialbox.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import app.materialbox.CrashActivity
import app.materialbox.CrashReporter
import app.materialbox.MaterialBoxApp
import app.materialbox.data.ThemeMode
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.MaterialBoxTheme

/** Entry point on Android TV / Google TV (launched from the TV home screen's app row). */
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (CrashReporter.pending(this) != null) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        val container = (application as MaterialBoxApp).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                // TVs are dark rooms: always dark, pure black backgrounds (cheaper and no glow on OLED TVs).
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { TvRoot() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val container = (application as MaterialBoxApp).container
        container.updates.onResume()
        container.updates.checkOnLaunch(minGapMs = 30 * 60_000L)
        container.sync.requestSync()
    }

    override fun onStart() {
        super.onStart()
        (application as MaterialBoxApp).container.live.retain("foreground")
    }

    override fun onStop() {
        super.onStop()
        (application as MaterialBoxApp).container.live.release("foreground")
        (application as MaterialBoxApp).container.sync.flush()
    }
}
