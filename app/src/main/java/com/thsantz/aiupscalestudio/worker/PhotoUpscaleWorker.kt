package com.thsantz.aiupscalestudio.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.thsantz.aiupscalestudio.ai.OnnxBitmapTileInference
import com.thsantz.aiupscalestudio.ai.PhotoModelCatalog
import com.thsantz.aiupscalestudio.ai.PhotoModelInstaller
import com.thsantz.aiupscalestudio.device.AdaptiveTilePolicy
import com.thsantz.aiupscalestudio.device.DeviceAccelerationPolicy
import com.thsantz.aiupscalestudio.device.ThermalStatusInspector
import com.thsantz.aiupscalestudio.device.ThermalLevel
import com.thsantz.aiupscalestudio.media.PhotoProcessingArtifact
import com.thsantz.aiupscalestudio.media.PhotoTileProcessor
import com.thsantz.aiupscalestudio.media.PhotoTileResumeConfig
import com.thsantz.aiupscalestudio.media.TileTiming
import com.thsantz.aiupscalestudio.diagnostics.AppOperationLog
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Durable foreground worker for local photo super-resolution.
 *
 * WorkManager persists the request and can recreate this worker after process death.
 * Completed tiles are journaled with the output file so process interruption can resume safely.
 */
class PhotoUpscaleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val input = inputData.getString(KEY_INPUT_URI)?.let(Uri::parse)
            ?: run {
                AppOperationLog.record(applicationContext, "Falha de validação do trabalho", "URI de entrada ausente; workId=$id")
                return Result.failure(workDataOf(KEY_ERROR to "Imagem de entrada ausente."))
            }
        val output = inputData.getString(KEY_OUTPUT_URI)?.let(Uri::parse)
            ?: run {
                AppOperationLog.record(applicationContext, "Falha de validação do trabalho", "URI de destino ausente; workId=$id")
                return Result.failure(workDataOf(KEY_ERROR to "Destino de saída ausente."))
            }
        val scale = inputData.getInt(KEY_SCALE, DEFAULT_SCALE)
        val modelId = inputData.getString(KEY_MODEL_ID) ?: PhotoModelCatalog.defaultPhotoModel.descriptor.id
        val asset = runCatching { PhotoModelCatalog.findById(modelId) }.getOrElse { error ->
            AppOperationLog.record(applicationContext, "Falha de validação do modelo", error = error)
            return Result.failure(workDataOf(KEY_ERROR to (error.message ?: "Modelo fotográfico inválido.")))
        }
        if (scale !in 2..5) {
            AppOperationLog.record(applicationContext, "Falha de validação do trabalho", "Escala inválida: $scale; workId=$id")
            return Result.failure(workDataOf(KEY_ERROR to "Escala inválida."))
        }

        var stage = "validação inicial"
        AppOperationLog.record(applicationContext, "Trabalho de upscale iniciado", "workId=$id attempt=$runAttemptCount model=${asset.descriptor.id} scale=$scale inputAuthority=${input.authority ?: "unknown"} outputAuthority=${output.authority ?: "unknown"}")
        createNotificationChannel()
        setForeground(createForegroundInfo(0, "Preparando processamento…"))
        setProgress(workDataOf(KEY_PERCENT to 0, KEY_STATUS to "Preparando"))

        var artifact: PhotoProcessingArtifact? = null
        var session: com.thsantz.aiupscalestudio.ai.OnnxModelSession? = null
        var exportCompleted = false
        var wasCancelled = false
        var shouldRetryExport = false
        val resumeDirectory = File(applicationContext.filesDir, "upscale_jobs/$id")
        return try {
            stage = "verificação da identidade da imagem"
            setProgress(workDataOf(KEY_PERCENT to 0, KEY_STATUS to "Verificando arquivo de entrada…"))
            val sourceHash = sourceFingerprint(input)
            AppOperationLog.record(
                applicationContext,
                "Identidade do arquivo de entrada validada",
                "sha256=$sourceHash uriAuthority=${input.authority ?: "unknown"}"
            )
            val resumeConfig = PhotoTileResumeConfig(
                directory = resumeDirectory,
                sourceFingerprint = sourceHash,
                modelSha256 = asset.remote.expectedSha256
            )
            stage = "verificação do modelo e escala"
            // Catalogued models generate native 4x tiles; the adapter resamples
            // each tile to the requested 2x–5x output size before it enters the canvas.
            val memory = android.app.ActivityManager.MemoryInfo()
            applicationContext.getSystemService(android.app.ActivityManager::class.java)
                ?.getMemoryInfo(memory)
            require(memory.availMem >= MIN_AVAILABLE_RAM_BYTES) {
                "RAM disponível insuficiente. Libere pelo menos 1,5 GB e tente novamente."
            }

            stage = "abertura da sessão ONNX"
            val modelDirectory = File(applicationContext.filesDir, "ai_models")
            AppOperationLog.record(applicationContext, "Carregando modelo ONNX", "model=${asset.descriptor.id} version=${asset.descriptor.version} expectedSha256=${asset.remote.expectedSha256}")
            session = PhotoModelInstaller.installAndOpen(
                asset = asset,
                privateModelsDirectory = modelDirectory,
                acceleration = DeviceAccelerationPolicy.currentPhotoPreference(),
                availableMemoryBytes = memory.availMem,
                availableMemoryBytesProvider = {
                    applicationContext.getSystemService(android.app.ActivityManager::class.java)
                        ?.getMemoryInfo(memory)
                    memory.availMem
                },
                onProgress = { progress ->
                    val percent = progress.fraction?.let { (it * 100).toInt().coerceIn(0, 100) } ?: 0
                    if (percent == 0 || percent == 100 || percent % 25 == 0) {
                        AppOperationLog.record(applicationContext, "Download/verificação do modelo", "percent=$percent downloadedBytes=${progress.downloadedBytes} totalBytes=${progress.totalBytes ?: -1}")
                    }
                    setProgressAsync(workDataOf(
                        KEY_PERCENT to percent,
                        KEY_STATUS to "Baixando modelo",
                        KEY_DOWNLOADED to progress.downloadedBytes
                    ))
                }
            )

            AppOperationLog.record(
                applicationContext,
                "Modelo ONNX pronto",
                "backend=${session?.requestedBackend} fallback=${session?.fallbackReason ?: "none"} threads=${session?.intraOpThreads} inputs=${session?.inputNames?.joinToString()} outputs=${session?.outputNames?.joinToString()} tensorInput=${asset.tensorSpec.inputName} tensorOutput=${asset.tensorSpec.outputName} scale=${asset.tensorSpec.scaleFactor}x"
            )
            stage = "processamento por blocos"
            val processingMemory = android.app.ActivityManager.MemoryInfo()
            applicationContext.getSystemService(android.app.ActivityManager::class.java)
                ?.getMemoryInfo(processingMemory)
            val thermalLevel = ThermalStatusInspector.current(applicationContext)
            val selectedTileEdge = AdaptiveTilePolicy.choose(
                availableRamBytes = processingMemory.availMem,
                recommendedTileEdge = asset.recommendedTileEdge,
                thermalLevel = thermalLevel
            )
            AppOperationLog.record(
                applicationContext,
                "Tile adaptativo selecionado",
                "availableRamBytesAfterModelLoad=${processingMemory.availMem} thermalLevel=$thermalLevel modelRecommended=${asset.recommendedTileEdge} selected=$selectedTileEdge overlap=${asset.tileOverlap}"
            )
            AppOperationLog.record(applicationContext, "Iniciando pipeline de tiles", "tileEdge=$selectedTileEdge modelRecommendedTile=${asset.recommendedTileEdge} overlap=${asset.tileOverlap} inputUriAuthority=${input.authority ?: "unknown"}")
            var lastLoggedPercent = -10
            var measuredTiles = 0
            var readTotalNanos = 0L
            var inferenceTotalNanos = 0L
            var cropTotalNanos = 0L
            var writeTotalNanos = 0L
            var thermalWaitMs = 0L
            var memoryWaitMs = 0L
            // Reuse Android's memory snapshot object; this callback runs once per tile.
            val activityManager = applicationContext.getSystemService(android.app.ActivityManager::class.java)
            val liveMemory = android.app.ActivityManager.MemoryInfo()
            val memoryPacing = com.thsantz.aiupscalestudio.device.MemoryPacingController(
                initialAvailableBytes = processingMemory.availMem
            )
            var lastMemoryPressure = memoryPacing.pressure
            val processor = PhotoTileProcessor(
                contentResolver = applicationContext.contentResolver,
                cacheDirectory = File(applicationContext.cacheDir, "photo_tiles")
            )
            val thermalPacing = com.thsantz.aiupscalestudio.device.ThermalPacingController(thermalLevel)
            var lastThermalLevel = thermalPacing.effectiveLevel
            val processingStartedAt = android.os.SystemClock.elapsedRealtime()
            artifact = processor.process(
                input = input,
                scale = scale,
                tileEdge = selectedTileEdge,
                overlap = asset.tileOverlap,
                inference = OnnxBitmapTileInference(session, asset.tensorSpec),
                resumeConfig = resumeConfig,
                onProgress = { progress ->
                    val percent = progress.percent.coerceIn(0, 100)
                    if (progress.completedTiles > 0 && measuredTiles == 0) {
                        AppOperationLog.record(applicationContext, "Retomada do upscale por checkpoints", "workId=$id completedTiles=${progress.completedTiles} totalTiles=${progress.totalTiles}")
                    }
                    if (percent >= lastLoggedPercent + 10 || percent == 100) {
                        lastLoggedPercent = percent
                        val count = measuredTiles.coerceAtLeast(1)
                        AppOperationLog.record(
                            applicationContext,
                            "Progresso e desempenho do upscale",
                            "percent=$percent tiles=${progress.completedTiles}/${progress.totalTiles} avgReadMs=${readTotalNanos / count / 1_000_000} avgInferenceMs=${inferenceTotalNanos / count / 1_000_000} avgCropMs=${cropTotalNanos / count / 1_000_000} avgWriteMs=${writeTotalNanos / count / 1_000_000}"
                        )
                    }
                    val remainingTiles = (progress.totalTiles - progress.completedTiles).coerceAtLeast(0)
                    val elapsedMs = (android.os.SystemClock.elapsedRealtime() - processingStartedAt).coerceAtLeast(0L)
                    val etaSeconds = if (measuredTiles > 0) {
                        ((elapsedMs.toDouble() / measuredTiles) * remainingTiles / 1000.0)
                            .toLong().coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    } else {
                        -1
                    }
                    val status = if (remainingTiles > 0 && progress.completedTiles > 0 && etaSeconds >= 0) {
                        "Processando imagem • faltam ~${formatEta(etaSeconds)}"
                    } else if (remainingTiles > 0 && progress.completedTiles > 0) {
                        "Retomando processamento • ${progress.completedTiles}/${progress.totalTiles} blocos prontos"
                    } else {
                        "Finalizando imagem…"
                    }
                    setProgressAsync(workDataOf(
                        KEY_PERCENT to percent,
                        KEY_STATUS to status,
                        KEY_COMPLETED_TILES to progress.completedTiles,
                        KEY_TOTAL_TILES to progress.totalTiles,
                        KEY_ETA_SECONDS to etaSeconds
                    ))
                    setForegroundAsync(createForegroundInfo(percent, "$status ($percent%)"))
                },
                onBeforeTile = { completedTiles, totalTiles ->
                    activityManager?.getMemoryInfo(liveMemory)
                    val memoryPressure = memoryPacing.observe(liveMemory.availMem, liveMemory.lowMemory)
                    if (memoryPressure != lastMemoryPressure) {
                        AppOperationLog.record(
                            applicationContext,
                            "Pressão de memória durante upscale",
                            "from=$lastMemoryPressure to=$memoryPressure availableRamBytes=${liveMemory.availMem} lowMemory=${liveMemory.lowMemory} completedTiles=$completedTiles totalTiles=$totalTiles"
                        )
                        lastMemoryPressure = memoryPressure
                    }
                    val memoryDelayMs = memoryPacing.delayBeforeNextTileMs()
                    if (memoryDelayMs > 0L) {
                        setProgressAsync(workDataOf(
                            KEY_PERCENT to (completedTiles * 100 / totalTiles.coerceAtLeast(1)),
                            KEY_STATUS to "Protegendo memória disponível • $memoryPressure"
                        ))
                        val memoryWaitStartedAt = android.os.SystemClock.elapsedRealtime()
                        try {
                            delay(memoryDelayMs)
                        } finally {
                            memoryWaitMs += (android.os.SystemClock.elapsedRealtime() - memoryWaitStartedAt).coerceAtLeast(0L)
                        }
                    }
                    val sampledThermal = ThermalStatusInspector.current(applicationContext)
                    val currentThermal = thermalPacing.observe(sampledThermal)
                    if (currentThermal != lastThermalLevel) {
                        AppOperationLog.record(
                            applicationContext,
                            "Estado térmico efetivo durante upscale",
                            "from=$lastThermalLevel to=$currentThermal sampled=$sampledThermal completedTiles=$completedTiles totalTiles=$totalTiles"
                        )
                        lastThermalLevel = currentThermal
                    }
                    val coolingDelayMs = thermalPacing.delayBeforeNextTileMs()
                    if (coolingDelayMs > 0L) {
                        setProgressAsync(workDataOf(
                            KEY_PERCENT to (completedTiles * 100 / totalTiles.coerceAtLeast(1)),
                            KEY_STATUS to "Ajustando ritmo por temperatura do aparelho"
                        ))
                        val coolingStartedAt = android.os.SystemClock.elapsedRealtime()
                        try {
                            delay(coolingDelayMs)
                        } finally {
                            thermalWaitMs += (android.os.SystemClock.elapsedRealtime() - coolingStartedAt).coerceAtLeast(0L)
                        }
                    }
                },
                onTileTiming = { timing: TileTiming ->
                    measuredTiles++
                    readTotalNanos += timing.readNanos
                    inferenceTotalNanos += timing.inferenceNanos
                    cropTotalNanos += timing.cropNanos
                    writeTotalNanos += timing.writeNanos
                }
            )

            val totalProcessingMs = (android.os.SystemClock.elapsedRealtime() - processingStartedAt).coerceAtLeast(0L)
            val tilesPerSecond = if (totalProcessingMs > 0L) {
                measuredTiles * 1000.0 / totalProcessingMs
            } else {
                0.0
            }
            val timingDivisor = measuredTiles.coerceAtLeast(1)
            AppOperationLog.record(
                applicationContext,
                "Resumo final de desempenho do upscale",
                "tiles=$measuredTiles elapsedMs=$totalProcessingMs thermalWaitMs=$thermalWaitMs memoryWaitMs=$memoryWaitMs activeProcessingMs=${(totalProcessingMs - thermalWaitMs - memoryWaitMs).coerceAtLeast(0L)} finalMemoryPressure=$lastMemoryPressure throughputTilesPerSecond=${"%.3f".format(java.util.Locale.US, tilesPerSecond)} avgReadMs=${readTotalNanos / timingDivisor / 1_000_000} avgInferenceMs=${inferenceTotalNanos / timingDivisor / 1_000_000} avgCropMs=${cropTotalNanos / timingDivisor / 1_000_000} avgWriteMs=${writeTotalNanos / timingDivisor / 1_000_000} thermalLevelAtEnd=$lastThermalLevel output=${artifact!!.width}x${artifact!!.height}"
            )

            stage = "exportação PNG"
            AppOperationLog.record(applicationContext, "Upscale concluído; iniciando exportação PNG", "${artifact!!.width}x${artifact!!.height}")
            var lastExportPercent = -1
            setProgress(workDataOf(
                KEY_PERCENT to 90,
                KEY_STATUS to "Exportando PNG • 0%"
            ))
            setForeground(createForegroundInfo(90, "Exportando imagem PNG…"))
            processor.exportPng(artifact!!, output) { completedRows, totalRows ->
                val exportPercent = (completedRows * 100 / totalRows.coerceAtLeast(1)).coerceIn(0, 100)
                if (exportPercent != lastExportPercent) {
                    lastExportPercent = exportPercent
                    val overallPercent = 90 + exportPercent / 10
                    val status = "Exportando PNG • $exportPercent%"
                    setProgressAsync(workDataOf(
                        KEY_PERCENT to overallPercent,
                        KEY_STATUS to status
                    ))
                    if (exportPercent == 100 || exportPercent % 5 == 0) {
                        setForegroundAsync(createForegroundInfo(overallPercent, status))
                    }
                }
            }.getOrThrow()
            exportCompleted = true
            AppOperationLog.record(applicationContext, "Exportação PNG concluída", "output=${artifact!!.width}x${artifact!!.height} uriAuthority=${output.authority ?: "unknown"}")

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
            wasCancelled = true
            AppOperationLog.record(applicationContext, "Trabalho cancelado", "workId=$id stage=$stage attempt=$runAttemptCount", cancelled)
            throw cancelled
        } catch (error: Exception) {
            AppOperationLog.record(applicationContext, "Falha no trabalho de upscale", "workId=$id stage=$stage attempt=$runAttemptCount", error)
            if (stage == "exportação PNG" && runAttemptCount < MAX_EXPORT_RETRIES) {
                shouldRetryExport = true
                AppOperationLog.record(
                    applicationContext,
                    "Nova tentativa de exportação agendada",
                    "workId=$id attempt=$runAttemptCount checkpointsPreserved=true"
                )
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_ERROR to (error.message ?: "Falha no processamento da foto.")))
            }
        } finally {
            runCatching { session?.close() }.onFailure {
                AppOperationLog.record(applicationContext, "Falha ao fechar sessão ONNX", "workId=$id stage=$stage", it)
            }
            if (!wasCancelled && !shouldRetryExport) {
                runCatching { artifact?.close() }.onFailure {
                    AppOperationLog.record(applicationContext, "Falha ao remover artefato temporário", "workId=$id", it)
                }
                runCatching { resumeDirectory.deleteRecursively() }.onFailure {
                    AppOperationLog.record(applicationContext, "Falha ao limpar dados de retomada", "workId=$id", it)
                }
            } else {
                val reason = if (shouldRetryExport) "falha temporária de exportação" else "cancelamento/interrupção"
                AppOperationLog.record(applicationContext, "Checkpoint preservado", "workId=$id reason=$reason directory=${resumeDirectory.name}")
            }
            if (!exportCompleted && !shouldRetryExport) {
                // ACTION_CREATE_DOCUMENT providers are not required to support delete().
                // Opening with mode "w" truncates a partially written document where supported.
                runCatching {
                    applicationContext.contentResolver.openOutputStream(output, "w")
                        ?.use { it.flush() }
                        ?: throw IOException("O provedor não permitiu limpar o conteúdo parcial.")
                }.onSuccess {
                    AppOperationLog.record(
                        applicationContext,
                        "Conteúdo parcial do destino limpo",
                        "workId=$id outputAuthority=${output.authority ?: "unknown"}; documento mantido vazio porque delete() pode não ser suportado"
                    )
                }.onFailure { error ->
                    AppOperationLog.record(
                        applicationContext,
                        "Não foi possível limpar o destino parcial",
                        "workId=$id outputAuthority=${output.authority ?: "unknown"}",
                        error
                    )
                }
            }
            AppOperationLog.record(applicationContext, "Finalização do worker", "workId=$id stage=$stage exportCompleted=$exportCompleted")
        }
    }

    /**
     * Hashes the actual source bytes so a changed image can never inherit old tile checkpoints
     * merely because its URI, size and modification time happen to match.
     */
    private suspend fun sourceFingerprint(uri: Uri): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(uri.toString().toByteArray(Charsets.UTF_8))
        val input = applicationContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Não foi possível ler a imagem para validar sua identidade.")
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun formatEta(totalSeconds: Int): String {
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "${minutes}min ${seconds}s" else "${seconds}s"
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
        return when {
            Build.VERSION.SDK_INT >= 35 -> ForegroundInfo(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ForegroundInfo(
                NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            else -> ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_INPUT_URI = "photo_input_uri"
        const val KEY_OUTPUT_URI = "photo_output_uri"
        const val KEY_SCALE = "photo_scale"
        const val KEY_MODEL_ID = "photo_model_id"
        const val KEY_PERCENT = "progress_percent"
        const val KEY_STATUS = "progress_status"
        const val KEY_COMPLETED_TILES = "completed_tiles"
        const val KEY_TOTAL_TILES = "total_tiles"
        const val KEY_ETA_SECONDS = "eta_seconds"
        const val KEY_DOWNLOADED = "model_downloaded_bytes"
        const val KEY_OUTPUT_WIDTH = "output_width"
        const val KEY_OUTPUT_HEIGHT = "output_height"
        const val KEY_ERROR = "error_message"
        const val CHANNEL_ID = "photo_ai_processing"
        const val NOTIFICATION_ID = 4201
        const val DEFAULT_SCALE = 4
        private const val MAX_EXPORT_RETRIES = 2
        private const val MIN_AVAILABLE_RAM_BYTES = 1536L * 1024L * 1024L
    }
}
