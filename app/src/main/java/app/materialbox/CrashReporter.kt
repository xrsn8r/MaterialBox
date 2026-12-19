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

/**
 * Saves uncaught crashes to a file so the next launch can show them, letting the
 * user copy the error without adb. Installed first thing in Application.onCreate.
 */
object CrashReporter {
    private fun file(context: Context) = File(context.filesDir, "last_crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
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
        super.onCreate(savedInstanceState)
        val report = CrashReporter.pending(this) ?: run { finish(); return }
        val pad = (16 * resources.displayMetrics.density).toInt()

        val text = TextView(this).apply {
            setText(report)
            setTextIsSelectable(true)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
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
                startActivity(Intent(this@CrashActivity, MainActivity::class.java))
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
    }
}
