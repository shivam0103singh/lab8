package com.sleeptracker

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : AppCompatActivity() {

    // UI Components
    private lateinit var chronometer: Chronometer
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnReset: Button
    private lateinit var btnSettings: Button
    private lateinit var tvSleepStage: TextView
    private lateinit var tvGoalStatus: TextView
    private lateinit var tvAvgSleep: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvSleepStageIcon: TextView
    private lateinit var progressSleep: ProgressBar

    // State
    private var isTracking = false
    private var startTime: Long = 0L
    private var elapsedMillis: Long = 0L
    private var goalMinutes: Int = 480 // default 8 hours

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences
    private val gson = Gson()

    // Stage thresholds in minutes
    private val STAGE_LIGHT = 30
    private val STAGE_DEEP = 90
    private val STAGE_REM = 180

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("SleepTracker", Context.MODE_PRIVATE)
        goalMinutes = prefs.getInt("goal_minutes", 480)

        bindViews()
        setupListeners()
        updateSummary()
        updateDateDisplay()
        updateStageUI(0)
    }

    private fun bindViews() {
        chronometer    = findViewById(R.id.chronometer)
        btnStart       = findViewById(R.id.btnStart)
        btnStop        = findViewById(R.id.btnStop)
        btnReset       = findViewById(R.id.btnReset)
        btnSettings    = findViewById(R.id.btnSettings)
        tvSleepStage   = findViewById(R.id.tvSleepStage)
        tvGoalStatus   = findViewById(R.id.tvGoalStatus)
        tvAvgSleep     = findViewById(R.id.tvAvgSleep)
        tvDate         = findViewById(R.id.tvDate)
        tvSleepStageIcon = findViewById(R.id.tvSleepStageIcon)
        progressSleep  = findViewById(R.id.progressSleep)
    }

    private fun setupListeners() {
        btnStart.setOnClickListener { startTracking() }
        btnStop.setOnClickListener { stopTracking() }
        btnReset.setOnClickListener { resetTracking() }
        btnSettings.setOnClickListener { showSettingsDialog() }
    }

    // ─── Tracking Logic ────────────────────────────────────────────────────────

    private fun startTracking() {
        if (isTracking) {
            Toast.makeText(this, "Already tracking sleep!", Toast.LENGTH_SHORT).show()
            return
        }
        isTracking = true
        startTime = System.currentTimeMillis() - elapsedMillis
        chronometer.base = android.os.SystemClock.elapsedRealtime() - elapsedMillis
        chronometer.start()
        btnStart.isEnabled = false
        btnStop.isEnabled  = true
        tvGoalStatus.text  = "Tracking in progress…"
        handler.post(stageUpdater)
    }

    private fun stopTracking() {
        if (!isTracking) {
            Toast.makeText(this, "No active session to stop.", Toast.LENGTH_SHORT).show()
            return
        }
        isTracking = false
        chronometer.stop()
        elapsedMillis = System.currentTimeMillis() - startTime
        handler.removeCallbacks(stageUpdater)
        btnStart.isEnabled = true
        btnStop.isEnabled  = false

        val minutes = (elapsedMillis / 60000).toInt()
        saveSleepRecord(minutes)
        updateGoalStatus(minutes)
        updateSummary()

        Toast.makeText(this,
            "Sleep recorded: ${formatDuration(minutes)}",
            Toast.LENGTH_LONG).show()
    }

    private fun resetTracking() {
        if (isTracking) {
            AlertDialog.Builder(this)
                .setTitle("Reset Session")
                .setMessage("This will discard the current session. Continue?")
                .setPositiveButton("Reset") { _, _ -> doReset() }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            doReset()
        }
    }

    private fun doReset() {
        isTracking = false
        elapsedMillis = 0L
        chronometer.stop()
        chronometer.base = android.os.SystemClock.elapsedRealtime()
        handler.removeCallbacks(stageUpdater)
        btnStart.isEnabled = true
        btnStop.isEnabled  = false
        tvGoalStatus.text  = "Set a goal and start tracking"
        updateStageUI(0)
        progressSleep.progress = 0
    }

    // ─── Stage Updater ──────────────────────────────────────────────────────────

    private val stageUpdater = object : Runnable {
        override fun run() {
            if (!isTracking) return
            val mins = ((System.currentTimeMillis() - startTime) / 60000).toInt()
            updateStageUI(mins)
            updateProgressBar(mins)
            handler.postDelayed(this, 30_000) // update every 30 sec
        }
    }

    private fun updateStageUI(minutes: Int) {
        val (stage, icon, color) = when {
            minutes == 0    -> Triple("Awake / Not Tracking", "🌙", "#607D8B")
            minutes < STAGE_LIGHT -> Triple("Falling Asleep", "😴", "#5C6BC0")
            minutes < STAGE_DEEP  -> Triple("Light Sleep", "💤", "#42A5F5")
            minutes < STAGE_REM   -> Triple("Deep Sleep", "🌊", "#26C6DA")
            else                  -> Triple("REM Sleep", "✨", "#AB47BC")
        }
        tvSleepStage.text = stage
        tvSleepStageIcon.text = icon
        tvSleepStage.setTextColor(android.graphics.Color.parseColor(color))
    }

    private fun updateProgressBar(minutes: Int) {
        val pct = ((minutes.toFloat() / goalMinutes) * 100).toInt().coerceAtMost(100)
        progressSleep.progress = pct
    }

    // ─── Data Persistence ───────────────────────────────────────────────────────

    private fun saveSleepRecord(minutes: Int) {
        val records = getSleepRecords().toMutableList()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        records.add(SleepRecord(today, minutes))
        // Keep only last 30 days
        val trimmed = if (records.size > 30) records.takeLast(30) else records
        prefs.edit()
            .putString("sleep_records", gson.toJson(trimmed))
            .apply()
    }

    private fun getSleepRecords(): List<SleepRecord> {
        val json = prefs.getString("sleep_records", null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<SleepRecord>>() {}.type
            gson.fromJson(json, type)
        } catch (e: Exception) { emptyList() }
    }

    private fun updateSummary() {
        val records = getSleepRecords()
        if (records.isEmpty()) {
            tvAvgSleep.text = "No records yet"
            return
        }
        val avg = records.map { it.durationMinutes }.average().toInt()
        tvAvgSleep.text = "Avg Sleep: ${formatDuration(avg)}"
    }

    // ─── Goal Status ────────────────────────────────────────────────────────────

    private fun updateGoalStatus(actualMinutes: Int) {
        val diff = actualMinutes - goalMinutes
        tvGoalStatus.text = when {
            diff >= 0  -> "✅ Goal met! ${formatDuration(diff)} above goal"
            else       -> "⚠️ ${formatDuration(-diff)} below your ${formatDuration(goalMinutes)} goal"
        }
    }

    // ─── Settings Dialog ────────────────────────────────────────────────────────

    private fun showSettingsDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_settings, null)
        val timePicker = dialogView.findViewById<TimePicker>(R.id.timePicker)
        val tvGoalHint = dialogView.findViewById<TextView>(R.id.tvGoalHint)

        // Pre-fill with current goal
        timePicker.setIs24HourView(false)
        timePicker.hour   = goalMinutes / 60
        timePicker.minute = goalMinutes % 60

        timePicker.setOnTimeChangedListener { _, hour, minute ->
            val total = hour * 60 + minute
            tvGoalHint.text = "Goal: ${formatDuration(total)}"
        }
        tvGoalHint.text = "Goal: ${formatDuration(goalMinutes)}"

        AlertDialog.Builder(this)
            .setTitle("Set Sleep Goal")
            .setView(dialogView)
            .setPositiveButton("Save") { _, _ ->
                val h = timePicker.hour
                val m = timePicker.minute
                if (h == 0 && m == 0) {
                    Toast.makeText(this, "Enter a valid bedtime goal", Toast.LENGTH_SHORT).show()
                } else {
                    goalMinutes = h * 60 + m
                    prefs.edit().putInt("goal_minutes", goalMinutes).apply()
                    Toast.makeText(this,
                        "Goal set to ${formatDuration(goalMinutes)}",
                        Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("View History") { _, _ -> showHistoryDialog() }
            .show()
    }

    private fun showHistoryDialog() {
        val records = getSleepRecords()
        if (records.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Sleep History")
                .setMessage("No sleep records yet.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val msg = records.takeLast(7).reversed().joinToString("\n") { r ->
            "📅 ${r.date}  →  ${formatDuration(r.durationMinutes)}"
        }
        AlertDialog.Builder(this)
            .setTitle("Last 7 Nights")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .setNegativeButton("Clear All") { _, _ ->
                prefs.edit().remove("sleep_records").apply()
                updateSummary()
                Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // ─── Helpers ────────────────────────────────────────────────────────────────

    private fun formatDuration(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    private fun updateDateDisplay() {
        val sdf = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        tvDate.text = sdf.format(Date())
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(stageUpdater)
    }

    data class SleepRecord(val date: String, val durationMinutes: Int)
}
