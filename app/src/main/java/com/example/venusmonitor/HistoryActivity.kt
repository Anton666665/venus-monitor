package com.example.venusmonitor

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class HistoryActivity : Activity() {
    private lateinit var p: Prefs
    private lateinit var body: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = Prefs(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 40) }
        root.addView(TextView(this).apply {
            text = "Power history — last 7 days"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        })
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(Button(this).apply {
            text = "Settings"
            setOnClickListener { startActivity(Intent(this@HistoryActivity, MainActivity::class.java)) }
        })
        bar.addView(Button(this).apply { text = "Refresh"; setOnClickListener { refresh() } })
        root.addView(bar)
        val bar2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar2.addView(Button(this).apply { text = "Add: no power since…"; setOnClickListener { pickTime(0) } })
        bar2.addView(Button(this).apply { text = "Add: power on since…"; setOnClickListener { pickTime(1) } })
        root.addView(bar2)
        val bar3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar3.addView(Button(this).apply { text = "Set battery %…"; setOnClickListener { setSoc() } })
        root.addView(bar3)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        render()
        refresh()
    }

    private fun refresh() {
        thread { Refresh.run(this); runOnUiThread { render() } }
    }

    private fun done() {
        render()
        Widgets.updateAll(this)
    }

    /** Asks for a number 0–100. "Skip" (if onSkip is given) continues without a value. */
    private fun askPercent(title: String, onOk: (Int) -> Unit, onSkip: (() -> Unit)? = null) {
        val et = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "0–100" }
        val b = AlertDialog.Builder(this).setTitle(title).setView(et)
            .setPositiveButton("OK") { _, _ ->
                val v = et.text.toString().toIntOrNull()
                if (v != null && v in 0..100) onOk(v)
                else {
                    Toast.makeText(this, "Enter a number from 0 to 100", Toast.LENGTH_SHORT).show()
                    onSkip?.invoke()
                }
            }
        if (onSkip != null) b.setNegativeButton("Skip") { _, _ -> onSkip() } else b.setNegativeButton("Cancel", null)
        b.show()
    }

    /** Today at h:m, or yesterday if that is later than now. */
    private fun timeToTs(h: Int, m: Int): Long {
        val t = Calendar.getInstance()
        t.set(Calendar.HOUR_OF_DAY, h)
        t.set(Calendar.MINUTE, m)
        t.set(Calendar.SECOND, 0)
        t.set(Calendar.MILLISECOND, 0)
        if (t.timeInMillis > System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, -1)
        return t.timeInMillis
    }

    /** Records a battery level typed in by hand. "Now" also sets the current level (until the next read from the battery). */
    private fun setSoc() {
        askPercent("Battery level, %", { v ->
            AlertDialog.Builder(this).setTitle("When was this?")
                .setPositiveButton("Now") { _, _ ->
                    p.soc = v
                    SocLog.add(p, System.currentTimeMillis(), v, true)
                    done()
                }
                .setNeutralButton("Pick time…") { _, _ ->
                    val c = Calendar.getInstance()
                    TimePickerDialog(this, { _, h, m ->
                        SocLog.insert(p, timeToTs(h, m), v)
                        done()
                    }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        })
    }

    /** Asks for a time (today, or yesterday if it is later than now) and records that the state became `state` then. */
    private fun pickTime(state: Int) {
        val c = Calendar.getInstance()
        TimePickerDialog(this, { _, h, m ->
            val ts = timeToTs(h, m)
            if (state == 1) {
                val hm = SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(ts))
                askPercent("Battery level at $hm, %", { v ->
                    History.addManual(p, ts, 1)
                    SocLog.insert(p, ts, v)
                    done()
                }, {
                    History.addManual(p, ts, 1)
                    done()
                })
            } else {
                History.addManual(p, ts, 0)
                done()
            }
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
    }

    private fun tv(text: String, size: Float, bold: Boolean = false, top: Int = 0): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setPadding(0, top, 0, 0)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun render() {
        body.removeAllViews()
        val now = System.currentTimeMillis()
        val hm = SimpleDateFormat("HH:mm", Locale.ENGLISH)
        val dayFmt = SimpleDateFormat("EEE, MMM d", Locale.ENGLISH)
        body.addView(tv(Calc.gridText(p), 18f, true, 16))
        val days = History.days(p, now)
        if (days.all { it.segs.isEmpty() }) {
            body.addView(tv("No data yet. Changes are recorded while the app is monitoring the battery.", 15f, false, 16))
            return
        }
        for ((i, d) in days.withIndex()) {
            val label = (if (i == 0) "Today · " else if (i == 1) "Yesterday · " else "") + dayFmt.format(Date(d.start))
            body.addView(tv(label, 18f, true, 28))
            if (d.segs.isEmpty()) {
                body.addView(tv("no data", 14f))
                continue
            }
            body.addView(tv("💡 on ${Calc.fmtMs(d.onMs)}  ·  🔌 off ${Calc.fmtMs(d.offMs)}", 14f))
            for (s in d.segs) {
                val icon = if (s.state == 1) "💡 Power on " else "🔌 No power"
                val end = if (s.end >= now - 1000) "now" else hm.format(Date(s.end))
                body.addView(tv("$icon  ${hm.format(Date(s.start))} – $end  (${Calc.fmtMs(s.end - s.start)})${History.socText(p, s, now)}", 15f, false, 6))
            }
        }
    }
}
