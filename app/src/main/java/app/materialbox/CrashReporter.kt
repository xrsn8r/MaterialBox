package app.materialbox

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.system.exitProcess
import android.app.UiModeManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import app.materialbox.data.CrashThemePrefs
import app.materialbox.tv.TvActivity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Saves uncaught crashes to a file so the next launch can show them, letting the
 * user copy the error without adb. Installed first thing in Application.onCreate.
 */
object CrashReporter {
    private fun file(context: Context) = File(context.filesDir, "last_crash.txt")

    fun install(context: Context) {
        // During attachBaseContext the application context isn't set up yet; the app itself works.
        val app = context.applicationContext ?: context
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file(app).writeText(
                    buildString {
                        appendLine("MaterialBox ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        appendLine("Thread: ${thread.name}")
                        appendLine()
                        append(error.stackTraceToString())
                    }
                )
            } catch (_: Throwable) {
                // Never let crash reporting itself mask the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error) else exitProcess(2)
        }
    }

    fun pending(context: Context): String? = file(context).takeIf { it.exists() }?.readText()

    fun clear(context: Context) {
        file(context).delete()
    }
}

/** Plain-View screen (no Compose) so it still works if the crash came from the UI layer. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        applyAppTheme()
        super.onCreate(savedInstanceState)
        val report = CrashReporter.pending(this) ?: run { finish(); return }
        val pad = (16 * resources.displayMetrics.density).toInt()

        val text = TextView(this).apply {
            setText(report)
            setTextIsSelectable(true)
            textSize = 12f
            typeface = Typeface.MONOSPACE
        }
        val title = TextView(this).apply {
            setText("MaterialBox crashed last time.\nCopy this report and send it to the developer.")
            textSize = 18f
            setPadding(0, 0, 0, pad)
        }
        val copy = Button(this).apply {
            setText("Copy report")
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("MaterialBox crash", report))
                Toast.makeText(this@CrashActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val share = Button(this).apply {
            setText("Share")
            setOnClickListener {
                startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report),
                    "Share crash report",
                ))
            }
        }
        val reopen = Button(this).apply {
            setText("Open MaterialBox")
            setOnClickListener {
                CrashReporter.clear(this@CrashActivity)
                // Back to the TV app on a TV, the phone app otherwise.
                val tv = (getSystemService(UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
                startActivity(Intent(this@CrashActivity, if (tv) TvActivity::class.java else MainActivity::class.java))
                finish()
            }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad * 3)
            addView(title)
            addView(copy)
            addView(share)
            addView(reopen)
            addView(text)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        if (pureBlack) window.decorView.setBackgroundColor(Color.BLACK)
    }

    private var pureBlack = false

    /**
     * Follows the app's Light/Dark/System choice instead of only the phone's. Read defensively:
     * if settings can't be read (they may be what crashed), the phone's setting is used.
     */
    private fun applyAppTheme() {
        val prefs = runCatching {
            runBlocking {
                withTimeoutOrNull(500) { CrashThemePrefs.read(this@CrashActivity) }
            }
        }.getOrNull() ?: return
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val dark = when (prefs.first) { "LIGHT" -> false; "DARK" -> true; else -> systemDark }
        setTheme(if (dark) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light)
        pureBlack = dark && prefs.second
    }
}
