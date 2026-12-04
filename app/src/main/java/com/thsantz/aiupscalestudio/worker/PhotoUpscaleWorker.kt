package com.thsantz.aiupscalestudio.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.thsantz.aiupscalestudio.ai.OnnxBitmapTileInference
import com.thsantz.aiupscalestudio.ai.PhotoModelCatalog
import com.thsantz.aiupscalestudio.ai.PhotoModelInstaller
import com.thsantz.aiupscalestudio.media.PhotoProcessingArtifact
import com.thsantz.aiupscalestudio.media.PhotoTileProcessor
import com.thsantz.aiupscalestudio.media.TileProgress
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * Durable foreground worker for local photo super-resolution.
 *
 * WorkManager persists the request and can recreate this worker after process death.
 * Tile-level checkpoints are not persisted yet: an interrupted job restarts from tile 1.
 */
class PhotoUpscaleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val input = inputData.getString(KEY_INPUT_URI)?.let(Uri::parse)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Imagem de entrada ausente."))
        val output = inputData.getString(KEY_OUTPUT_URI)?.let(Uri::parse)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Destino de saída ausente."))
        val scale = inputData.getInt(KEY_SCALE, DEFAULT_SCALE)
        if (scale !in setOf(2, 4, 8)) {
            return Result.failure(workDataOf(KEY_ERROR to "Escala inválida."))
        }

        createNotificationChannel()
        setForeground(createForegroundInfo(0, "Preparando processamento…"))
        setProgress(workDataOf(KEY_PERCENT to 0, KEY_STATUS to "Preparando"))

        var artifact: PhotoProcessingArtifact? = null
        var session: com.thsantz.aiupscalestudio.ai.OnnxModelSession? = null
        var exportCompleted = false
        try {
            val asset = PhotoModelCatalog.realEsrganX4Plus
            require(scale == 4) {
                "O modelo fotográfico instalado atualmente suporta apenas saída 4x."
            }
            val memory = android.app.ActivityManager.MemoryInfo()
            applicationContext.getSystemService(android.app.ActivityManager::class.java)
                ?.getMemoryInfo(memory)
            require(memory.availMem >= MIN_AVAILABLE_RAM_BYTES) {
                "RAM disponível insuficiente. Libere pelo menos 1,5 GB e tente novamente."
            }

            val modelDirectory = File(applicationContext.filesDir, "ai_models")
            session = PhotoModelInstaller.installAndOpen(
                asset = asset,
                privateModelsDirectory = modelDirectory,
                onProgress = { progress ->
                    val percent = progress.fraction?.let { (it * 100).toInt().coerceIn(0, 100) } ?: 0
                    setProgressAsync(workDataOf(
                        KEY_PERCENT to percent,
                        KEY_STATUS to "Baixando modelo",
                        KEY_DOWNLOADED to progress.downloadedBytes
                    ))
                }
            )

            val processor = PhotoTileProcessor(
                contentResolver = applicationContext.contentResolver,
                cacheDirectory = File(applicationContext.cacheDir, "photo_tiles")
            )
            artifact = processor.process(
                input = input,
                scale = scale,
                tileEdge = asset.recommendedTileEdge,
                overlap = asset.tileOverlap,
                inference = OnnxBitmapTileInference(session, asset.tensorSpec),
                onProgress = { progress -> publishProgress(progress) }
            )

            setProgress(workDataOf(
                KEY_PERCENT to 100,
                KEY_STATUS to "Salvando PNG",
                KEY_COMPLETED_TILES to artifact?.width
            ))
            setForeground(createForegroundInfo(100, "Salvando imagem PNG…"))
            processor.exportPng(artifact!!, output).getOrThrow()
            exportCompleted = true

            setProgress(workDataOf(
                KEY_PERCENT to 100,
                KEY_STATUS to "Concluído",
                KEY_OUTPUT_WIDTH to artifact!!.width,
                KEY_OUTPUT_HEIGHT to artifact!!.height
            ))
            Result.success(workDataOf(
                KEY_OUTPUT_URI to output.toString(),
                KEY_OUTPUT_WIDTH to artifact!!.width,
                KEY_OUTPUT_HEIGHT to artifact!!.height
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(workDataOf(KEY_ERROR to (error.message ?: "Falha no processamento da foto.")))
        } finally {
            runCatching { session?.close() }
            artifact?.close()
            if (!exportCompleted) {
                runCatching { applicationContext.contentResolver.delete(output, null, null) }
            }
        }
    }

    private suspend fun publishProgress(progress: TileProgress) {
        val percent = progress.percent.coerceIn(0, 100)
        setProgress(workDataOf(
            KEY_PERCENT to percent,
            KEY_STATUS to "Processando imagem",
            KEY_COMPLETED_TILES to progress.completedTiles,
            KEY_TOTAL_TILES to progress.totalTiles
        ))
        setForeground(createForegroundInfo(percent, "Processando foto: $percent%"))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Processamento de IA", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progresso do upscale de fotos"
                }
            )
        }
    }

    private fun createForegroundInfo(percent: Int, message: String): ForegroundInfo {
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(applicationContext, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(applicationContext)
        }.setContentTitle("AI Upscale Studio")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOnlyAlertOnce(true)
            .setOngoing(percent < 100)
            .setProgress(100, percent, false)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_INPUT_URI = "photo_input_uri"
        const val KEY_OUTPUT_URI = "photo_output_uri"
        const val KEY_SCALE = "photo_scale"
        const val KEY_PERCENT = "progress_percent"
        const val KEY_STATUS = "progress_status"
        const val KEY_COMPLETED_TILES = "completed_tiles"
        const val KEY_TOTAL_TILES = "total_tiles"
        const val KEY_DOWNLOADED = "model_downloaded_bytes"
        const val KEY_OUTPUT_WIDTH = "output_width"
        const val KEY_OUTPUT_HEIGHT = "output_height"
        const val KEY_ERROR = "error_message"
        const val CHANNEL_ID = "photo_ai_processing"
        const val NOTIFICATION_ID = 4201
        const val DEFAULT_SCALE = 4
        private const val MIN_AVAILABLE_RAM_BYTES = 1536L * 1024L * 1024L
    }
}
