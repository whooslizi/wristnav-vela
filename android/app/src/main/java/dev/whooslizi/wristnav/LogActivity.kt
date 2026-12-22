package dev.whooslizi.wristnav

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Shows WristNav's own log, read from logcat. Apps may read their own process's entries without READ_LOGS.
 * shortcut: only the current process is shown, so entries from before the app was last killed are gone; write a
 * log file if that turns out to matter.
 */
class LogActivity : Activity() {
    private lateinit var text: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        text = findViewById(R.id.log_text)
        findViewById<TextView>(R.id.log_refresh).setOnClickListener { load() }
        findViewById<TextView>(R.id.log_copy).setOnClickListener {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("WristNav log", text.text))
            Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
        }
        findViewById<TextView>(R.id.log_share).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.text.toString())
            startActivity(Intent.createChooser(send, getString(R.string.log_share)))
        }
        findViewById<TextView>(R.id.log_back).setOnClickListener { finish() }
        load()
    }

    private fun load() {
        Thread {
            val log = runCatching {
                val args = listOf("logcat", "-d", "-v", "time", "-t", MAX_LINES.toString(), "--pid=${Process.myPid()}") +
                    TAGS.map { "$it:V" } + "AndroidRuntime:E" + "*:S" // our tags and crashes only: some phones log hundreds of system warnings a minute
                val p = ProcessBuilder(args)
                    .redirectErrorStream(true).start()
                p.inputStream.bufferedReader().use { it.readText() }.also { p.waitFor() }
            }.getOrElse { "logcat failed: ${it.message}" }
            runOnUiThread {
                text.text = log.ifBlank { getString(R.string.log_empty) }
                val scroll = findViewById<ScrollView>(R.id.log_scroll)
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
        }.start()
    }

    companion object {
        private const val MAX_LINES = 1000
        // Keep in step with the TAGs used across the app.
        private val TAGS = listOf("BandLink", "GadgetbridgeLink", "MainActivity", "NavHub", "NavService", "WazeMod", "WristNavCapture")
    }
}
