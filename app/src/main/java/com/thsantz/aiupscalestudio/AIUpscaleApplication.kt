package com.thsantz.aiupscalestudio

import android.app.Application
import com.thsantz.aiupscalestudio.diagnostics.AppOperationLog

class AIUpscaleApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                AppOperationLog.record(
                    this,
                    "Exceção fatal não tratada",
                    "thread=${thread.name}",
                    error
                )
            }
            previous?.uncaughtException(thread, error)
        }
        AppOperationLog.record(this, "Processo do aplicativo iniciado", "sdk=${android.os.Build.VERSION.SDK_INT} fingerprint=${android.os.Build.FINGERPRINT}")
    }
}