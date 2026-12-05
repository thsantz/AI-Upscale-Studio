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
        val entry = buildString {
            append("[").append(stamp).append("] ").append(event)
            if (!details.isNullOrBlank()) append(" | ").append(details.replace("\n", " "))
            append(throwable)
        }
        val stored = OperationLogBuffer.append(
            prefs.getString(KEY_EVENTS, "").orEmpty(),
            entry,
            MAX_EVENTS,
            MAX_CHARS
        )
        prefs.edit().putString(KEY_EVENTS, stored).commit()
    }

    fun snapshot(context: Context): String = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_EVENTS, "").orEmpty()
        .replace(OperationLogBuffer.EVENT_SEPARATOR, "\n")

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_EVENTS).commit()
        record(context, "Log limpo pelo usuário")
    }
}

/** Pure bounded event storage; stack-trace newlines remain part of their original event. */
internal object OperationLogBuffer {
    const val EVENT_SEPARATOR = "\n\u001e\n"

    fun append(existing: String, event: String, maxEvents: Int, maxChars: Int): String {
        require(maxEvents > 0 && maxChars > 0)
        val events = (existing.split(EVENT_SEPARATOR).filter { it.isNotBlank() } + event)
            .takeLast(maxEvents)
            .toMutableList()
        while (events.size > 1 && events.joinToString(EVENT_SEPARATOR).length > maxChars) {
            events.removeAt(0)
        }
        var result = events.joinToString(EVENT_SEPARATOR)
        if (result.length > maxChars) result = result.takeLast(maxChars)
        return result
    }
}