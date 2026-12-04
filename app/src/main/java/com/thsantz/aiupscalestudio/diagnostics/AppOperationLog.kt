package com.thsantz.aiupscalestudio.diagnostics

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small persistent, bounded operation log shared by the UI and background workers. */
object AppOperationLog {
    private const val PREFS = "operation_diagnostics"
    private const val KEY_EVENTS = "events"
    private const val MAX_EVENTS = 300
    private const val MAX_CHARS = 48_000

    @Synchronized
    fun record(context: Context, event: String, details: String? = null, error: Throwable? = null) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
        val throwable = error?.let {
            val writer = StringWriter()
            it.printStackTrace(PrintWriter(writer))
            "\n${writer}"
        }.orEmpty()
        val line = buildString {
            append("[").append(stamp).append("] ").append(event)
            if (!details.isNullOrBlank()) append(" | ").append(details.replace("\n", " "))
            append(throwable)
        }
        val events = (prefs.getString(KEY_EVENTS, "").orEmpty().lines() + line)
            .filter { it.isNotBlank() }.takeLast(MAX_EVENTS)
        var joined = events.joinToString("\n")
        if (joined.length > MAX_CHARS) joined = joined.takeLast(MAX_CHARS)
        prefs.edit().putString(KEY_EVENTS, joined).commit()
    }

    fun snapshot(context: Context): String = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EVENTS, "").orEmpty()

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_EVENTS).commit()
        record(context, "Log limpo pelo usuário")
    }
}