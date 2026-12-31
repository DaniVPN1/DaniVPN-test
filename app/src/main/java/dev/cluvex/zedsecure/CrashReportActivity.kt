package dev.cluvex.zedsecure

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Plain-view crash screen (runs in its own process; no Compose, no app container). */
class CrashReportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = CrashGuard.pending(this) ?: "No crash report was saved."
        val pad = (16 * resources.displayMetrics.density).toInt()

        val title = TextView(this).apply {
            text = "Dani VPN stopped unexpectedly / برنامه با خطا متوقف شد"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val hint = TextView(this).apply {
            text = "Please copy this report and send it to support.\nلطفاً این گزارش را کپی کرده و برای پشتیبانی بفرستید."
            setTextColor(Color.LTGRAY)
            setPadding(0, pad / 2, 0, pad / 2)
        }
        val body = TextView(this).apply {
            text = report
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(Color.rgb(230, 230, 230))
            setTextIsSelectable(true)
        }
        val copy = Button(this).apply {
            text = "Copy / کپی"
            setOnClickListener {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("Dani VPN crash", report))
                Toast.makeText(this@CrashReportActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val share = Button(this).apply {
            text = "Share / ارسال"
            setOnClickListener {
                runCatching {
                    startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Dani VPN crash",
                    ))
                }
            }
        }
        val reopen = Button(this).apply {
            text = "Restart app / اجرای دوباره"
            setOnClickListener {
                CrashGuard.clear(this@CrashReportActivity)
                runCatching {
                    startActivity(Intent(this@CrashReportActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                }
                finish()
            }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(copy); addView(share); addView(reopen)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(Color.rgb(14, 14, 16))
            addView(title); addView(hint); addView(buttons)
            addView(body)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(14, 14, 16))
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }
}
