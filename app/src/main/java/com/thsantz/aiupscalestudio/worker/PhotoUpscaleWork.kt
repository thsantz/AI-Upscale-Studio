package com.thsantz.aiupscalestudio.worker

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.thsantz.aiupscalestudio.core.AccelerationPreference
import java.util.UUID

/** Enqueues a uniquely identified, durable photo upscale request. */
object PhotoUpscaleWork {
    const val TAG = "photo-upscale"

    fun enqueue(
        context: Context,
        input: Uri,
        output: Uri,
        scale: Int = 4,
        acceleration: AccelerationPreference = AccelerationPreference.AUTOMATIC
    ): UUID {
        require(scale in setOf(2, 4, 8))
        persistGrant(context, input, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        persistGrant(context, output, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val request = OneTimeWorkRequestBuilder<PhotoUpscaleWorker>()
            .setInputData(Data.Builder()
                .putString(PhotoUpscaleWorker.KEY_INPUT_URI, input.toString())
                .putString(PhotoUpscaleWorker.KEY_OUTPUT_URI, output.toString())
                .putInt(PhotoUpscaleWorker.KEY_SCALE, scale)
                .putString(PhotoUpscaleWorker.KEY_ACCELERATION, acceleration.name)
                .build())
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("photo-upscale-${request.id}", ExistingWorkPolicy.KEEP, request)
        return request.id
    }

    private fun persistGrant(context: Context, uri: Uri, flags: Int) {
        try { context.contentResolver.takePersistableUriPermission(uri, flags) }
        catch (_: SecurityException) { /* Provider does not offer persistable grants. */ }
    }
}