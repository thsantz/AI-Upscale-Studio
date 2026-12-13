package com.thsantz.aiupscalestudio

import android.app.ActivityManager
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.StatFs
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.thsantz.aiupscalestudio.ai.ModelDownloadProgress
import com.thsantz.aiupscalestudio.diagnostics.AppOperationLog
import com.thsantz.aiupscalestudio.ai.OnnxBitmapTileInference
import com.thsantz.aiupscalestudio.ai.PhotoModelInstaller
import com.thsantz.aiupscalestudio.core.AccelerationPreference
import com.thsantz.aiupscalestudio.media.PhotoTileProcessor
import com.thsantz.aiupscalestudio.media.TileProgress
import com.thsantz.aiupscalestudio.media.RgbaPreviewDecoder
import com.thsantz.aiupscalestudio.ai.OnnxModelDownloader
import com.thsantz.aiupscalestudio.ai.PhotoModelCatalog
import com.thsantz.aiupscalestudio.device.DeviceProfileInspector
import com.thsantz.aiupscalestudio.device.DeviceAccelerationPolicy
import com.thsantz.aiupscalestudio.device.ProcessingAdvisor
import com.thsantz.aiupscalestudio.media.ImageInspection
import com.thsantz.aiupscalestudio.media.ImageInspector
import com.thsantz.aiupscalestudio.media.ImageDecoder
import com.thsantz.aiupscalestudio.media.VideoInspection
import com.thsantz.aiupscalestudio.media.VideoFrameDecoder
import com.thsantz.aiupscalestudio.media.VideoInspector
import com.thsantz.aiupscalestudio.media.VideoDecoderInspector
import com.thsantz.aiupscalestudio.media.VideoDecoderCapability
import com.thsantz.aiupscalestudio.media.VideoEncoderInspector
import com.thsantz.aiupscalestudio.media.VideoEncoderCapability
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StudioHome()
                }
            }
        }
    }
}

@Composable
private fun StudioHome() {
    val context = LocalContext.current
    val device = remember(context) { DeviceProfileInspector.inspect(context) }
    val recommendation = remember(device) { ProcessingAdvisor.recommend(device) }
    var selectedModelId by remember { mutableStateOf(PhotoModelCatalog.defaultPhotoModel.descriptor.id) }
    val modelAsset = remember(selectedModelId) { PhotoModelCatalog.findById(selectedModelId) }
    val modelDirectory = remember(context) { File(context.filesDir, "ai_models") }
    val coroutineScope = rememberCoroutineScope()
    var modelInstalled by remember { mutableStateOf(false) }
    var modelDownloading by remember { mutableStateOf(false) }
    var modelValidating by remember { mutableStateOf(false) }
    var modelProgress by remember { mutableStateOf<ModelDownloadProgress?>(null) }
    var modelStatus by remember { mutableStateOf("Verificando modelo…") }
    var benchmarkAcceleration by remember { mutableStateOf(AccelerationPreference.AUTOMATIC) }
    var benchmarkHistory by remember {
        mutableStateOf(AppOperationLog.snapshot(context).lineSequence().filter { it.contains("Benchmark ONNX concluído") }.toList().takeLast(3).joinToString("\n"))
    }
    var photoProcessing by remember { mutableStateOf(false) }
    var selectedScale by remember { mutableStateOf(4) }
    var photoProgress by remember { mutableStateOf<TileProgress?>(null) }
    var photoStatus by remember { mutableStateOf("Selecione uma foto e instale o modelo para começar.") }
    var selectedMedia by remember { mutableStateOf<Uri?>(null) }
    var selectedMediaType by remember { mutableStateOf<String?>(null) }
    var imageInspection by remember { mutableStateOf<ImageInspection?>(null) }
    var videoInspection by remember { mutableStateOf<VideoInspection?>(null) }
    var videoDecoders by remember { mutableStateOf<List<VideoDecoderCapability>>(emptyList()) }
    var h264Encoders by remember { mutableStateOf<List<VideoEncoderCapability>>(emptyList()) }
    var codecInspectionStatus by remember { mutableStateOf("Aguardando análise do vídeo.") }
    var videoDecodeTestRunning by remember { mutableStateOf(false) }
    var videoDecodeStatus by remember { mutableStateOf("Teste de decodificação ainda não executado.") }
    var videoFramePreview by remember { mutableStateOf<Bitmap?>(null) }
    var inspectionError by remember { mutableStateOf<String?>(null) }
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var processedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(modelDirectory, modelAsset.remote.id) {
        modelInstalled = false
        modelStatus = "Verificando modelo…"
        modelInstalled = OnnxModelDownloader.isInstalled(modelAsset.remote, modelDirectory)
        modelStatus = if (modelInstalled) "Modelo baixado; SHA-256 conferido" else "Modelo ainda não instalado"
        AppOperationLog.record(context, "Verificação inicial do modelo", "installed=$modelInstalled model=${modelAsset.descriptor.id}")
    }

    DisposableEffect(previewBitmap) {
        val bitmap = previewBitmap
        onDispose {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    DisposableEffect(videoFramePreview) {
        val bitmap = videoFramePreview
        onDispose { bitmap?.let { if (!it.isRecycled) it.recycle() } }
    }

    DisposableEffect(processedPreviewBitmap) {
        val bitmap = processedPreviewBitmap
        onDispose {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    LaunchedEffect(selectedMedia, selectedMediaType) {
        imageInspection = null
        videoInspection = null
        videoDecoders = emptyList()
        h264Encoders = emptyList()
        codecInspectionStatus = "Aguardando análise do vídeo."
        inspectionError = null
        previewBitmap = null
        videoFramePreview = null
        videoDecodeStatus = "Teste de decodificação ainda não executado."
        val uri = selectedMedia
        if (uri != null && selectedMediaType == "Vídeo") {
            try {
                val info = withContext(Dispatchers.IO) { VideoInspector.inspect(context, uri) }
                videoInspection = info
                AppOperationLog.record(context, "Análise do vídeo concluída", "dimensions=${info.width}x${info.height} durationMs=${info.durationMs} mime=${info.mimeType} bitrate=${info.bitrate}")
                if (!info.isValid) inspectionError = "Não foi possível confirmar um fluxo de vídeo válido."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppOperationLog.record(context, "Falha na análise do vídeo", error = error)
                inspectionError = error.message ?: "Falha ao analisar o vídeo."
            }
        } else if (uri != null && selectedMediaType == "Foto") {
            var decodedPreview: Bitmap? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    val inspection = ImageInspector.inspect(context.contentResolver, uri)
                    val preview = ImageDecoder.decodeOrientedPreview(context.contentResolver, uri).bitmap
                    inspection to preview
                }
                imageInspection = result.first
                AppOperationLog.record(context, "Análise da imagem concluída", "dimensions=${result.first.width}x${result.first.height} mime=${result.first.mimeType} bytes=${result.first.fileSizeBytes}")
                decodedPreview = result.second
                previewBitmap = decodedPreview
                decodedPreview = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppOperationLog.record(context, "Falha na análise da imagem", error = error)
                inspectionError = error.message ?: "Falha ao analisar a imagem."
            } finally {
                decodedPreview?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    LaunchedEffect(videoInspection) {
        val info = videoInspection
        if (info != null && info.isValid) {
            codecInspectionStatus = "Consultando codecs disponíveis…"
            try {
                val results = withContext(Dispatchers.IO) {
                    val decoders = info.mimeType?.let(VideoDecoderInspector::findDecoders).orEmpty()
                    val encoders = VideoEncoderInspector.findH264Encoders()
                    decoders to encoders
                }
                videoDecoders = results.first
                h264Encoders = results.second
                codecInspectionStatus = "Consulta de codecs concluída."
                AppOperationLog.record(context, "Capacidades de codecs consultadas", "source=${info.mimeType}; decoders=${results.first.size}; hardwareDecoders=${results.first.count { it.isHardwareAccelerated }}; h264Encoders=${results.second.size}; hardwareEncoders=${results.second.count { it.isHardwareAccelerated }}")
            } catch (error: Exception) {
                codecInspectionStatus = "Não foi possível consultar codecs: ${error.message ?: "erro desconhecido"}"
                AppOperationLog.record(context, "Falha ao consultar codecs de vídeo", error = error)
            }
        }
    }
    fun retainSelection(uri: Uri?, type: String) {
        if (uri == null) return
        AppOperationLog.record(context, "Arquivo selecionado", "type=$type authority=${uri.authority ?: "unknown"}")
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some document providers grant temporary access only.
        }
        imageInspection = null
        inspectionError = null
        previewBitmap = null
        processedPreviewBitmap = null
        selectedMedia = uri
        selectedMediaType = type
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> retainSelection(uri, "Foto")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> retainSelection(uri, "Vídeo")
    }
    var workInfos by remember { mutableStateOf<List<androidx.work.WorkInfo>>(emptyList()) }
    var activePhotoWorkId by remember { mutableStateOf<java.util.UUID?>(null) }

    var reportedWorkStates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(context) {
        AppOperationLog.record(context, "Tela principal iniciada", "manufacturer=${device.manufacturer} model=${device.model} sdk=${device.sdkInt}")
        androidx.work.WorkManager.getInstance(context)
            .getWorkInfosByTagFlow(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWork.TAG)
            .collect { infos ->
                infos.forEach { info ->
                    val previous = reportedWorkStates[info.id.toString()]
                    if (previous != info.state.name) {
                        AppOperationLog.record(context, "Estado do trabalho alterado", "workId=${info.id} state=${info.state} attempt=${info.runAttemptCount}")
                    }
                }
                reportedWorkStates = infos.associate { it.id.toString() to it.state.name }
                workInfos = infos
                val active = infos.firstOrNull {
                    it.state == androidx.work.WorkInfo.State.RUNNING ||
                        it.state == androidx.work.WorkInfo.State.ENQUEUED ||
                        it.state == androidx.work.WorkInfo.State.BLOCKED
                }
                activePhotoWorkId = active?.id
                photoProcessing = active != null
                val visible = active ?: infos.firstOrNull()
                if (visible != null) {
                    val percent = visible.progress.getInt(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_PERCENT, 0)
                    val completed = visible.progress.getInt(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_COMPLETED_TILES, 0)
                    val total = visible.progress.getInt(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_TOTAL_TILES, 0)
                    photoProgress = if (total > 0) TileProgress(completed, total, percent) else null
                    photoStatus = when (visible.state) {
                        androidx.work.WorkInfo.State.SUCCEEDED -> {
                            val width = visible.outputData.getInt(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_OUTPUT_WIDTH, 0)
                            val height = visible.outputData.getInt(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_OUTPUT_HEIGHT, 0)
                            if (width > 0 && height > 0) "Concluído: $width × $height • PNG salvo." else "Processamento concluído."
                        }
                        androidx.work.WorkInfo.State.FAILED -> visible.outputData.getString(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_ERROR) ?: "Falha no processamento."
                        androidx.work.WorkInfo.State.CANCELLED -> "Processamento cancelado."
                        androidx.work.WorkInfo.State.RUNNING -> visible.progress.getString(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_STATUS) ?: "Processando em segundo plano…"
                        androidx.work.WorkInfo.State.ENQUEUED, androidx.work.WorkInfo.State.BLOCKED -> "Trabalho salvo; aguardando execução."
                    }
                }
            }
    }

    var loadedOutputUri by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(workInfos) {
        val completed = workInfos.firstOrNull { it.state == androidx.work.WorkInfo.State.SUCCEEDED }
        val output = completed?.outputData?.getString(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWorker.KEY_OUTPUT_URI)
        if (output != null && output != loadedOutputUri) {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    ImageDecoder.decodeOrientedPreview(context.contentResolver, Uri.parse(output), maxDimension = 1024).bitmap
                }
                processedPreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
                processedPreviewBitmap = bitmap
                loadedOutputUri = output
            } catch (error: Exception) {
                photoStatus = "PNG salvo; não foi possível carregar a prévia: ${error.message ?: "erro desconhecido"}"
            }
        }
    }
    val photoOutputPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { destination ->
        val inputUri = selectedMedia
        if (destination != null && inputUri != null && selectedMediaType == "Foto") {
            try {
                AppOperationLog.record(context, "Solicitando trabalho de upscale", "scale=${selectedScale} inputAuthority=${inputUri.authority ?: "unknown"} outputAuthority=${destination.authority ?: "unknown"}")
                activePhotoWorkId = com.thsantz.aiupscalestudio.worker.PhotoUpscaleWork.enqueue(context, inputUri, destination, selectedScale, modelAsset.descriptor.id)
                AppOperationLog.record(context, "Trabalho de upscale enfileirado", "workId=$activePhotoWorkId")
                photoProcessing = true
                photoProgress = null
                loadedOutputUri = null
                processedPreviewBitmap = null
                photoStatus = "Trabalho salvo. O upscale continuará em segundo plano."
            } catch (error: Exception) {
                AppOperationLog.record(context, "Falha ao enfileirar upscale", error = error)
                photoStatus = error.message ?: "Não foi possível iniciar o trabalho."
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("AI Upscale Studio", style = MaterialTheme.typography.headlineMedium)
        Text("Restaure e amplie fotos e vídeos com ferramentas de IA.", style = MaterialTheme.typography.bodyLarge)

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Começar", style = MaterialTheme.typography.titleLarge)
                Button(enabled = !photoProcessing && !modelDownloading && !modelValidating, onClick = { photoPicker.launch(arrayOf("image/*")) }) { Text("Selecionar foto") }
                Button(enabled = !photoProcessing && !modelDownloading && !modelValidating, onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Selecionar vídeo") }
                if (selectedMedia != null) {
                    Text("Arquivo selecionado: $selectedMediaType")
                    Text(selectedMedia.toString(), style = MaterialTheme.typography.bodySmall)
                    Text(if (selectedMediaType == "Foto") "Foto selecionada. Instale o Real-ESRGAN para processar em 4x." else "Vídeo selecionado. O motor de vídeo ainda está em desenvolvimento.", style = MaterialTheme.typography.bodySmall)
                    if (selectedMediaType == "Vídeo") {
                        val info = videoInspection
                        if (info != null) {
                            Text("Análise do vídeo", style = MaterialTheme.typography.titleMedium)
                            Text("Resolução: ${info.width} × ${info.height}${if (info.isPortrait) " • vertical" else " • horizontal"}")
                            Text("Duração: ${info.durationSeconds.toInt()} s")
                            Text("Codec de vídeo: ${info.videoCodec ?: info.mimeType ?: "não identificado"}")
                            Text("Bitrate: ${info.bitrate?.let { formatBytes(it / 8) + "/s" } ?: "não informado"}")
                            Text("Áudio: ${when (info.hasAudio) { true -> info.audioCodec ?: "detectado"; false -> "não detectado"; null -> "não informado pelo sistema" }}")
                            Text("Taxa de quadros: ${info.frameRate?.let { "${String.format("%.2f", it)} FPS" } ?: "não informada"}")
                            Text("Metadados de cor: ${info.colorStandard?.let { "padrão $it" } ?: "padrão não informado"} • ${info.colorTransfer?.let { "transferência $it" } ?: "transferência não informada"} • ${info.colorRange?.let { "faixa $it" } ?: "faixa não informada"}")
                            Text("Saída estimada em 4×: ${runCatching { val size = info.outputDimensions(); "${size.first} × ${size.second}" }.getOrElse { "indisponível" }}")
                            Text("Plano inicial 2×: ${runCatching { val plan = com.thsantz.aiupscalestudio.media.VideoProcessingPlan.create(info, scale = 2); "${plan.outputWidth} × ${plan.outputHeight} • ${String.format("%.1f", plan.frameRate)} FPS • bitrate ${formatBytes(plan.outputBitrate.toLong() / 8)}/s" }.getOrElse { it.message ?: "não disponível" }}")
                            Text("Memória bruta estimada por quadro: ${runCatching { val plan = com.thsantz.aiupscalestudio.media.VideoProcessingPlan.create(info, scale = 2); "entrada ${formatBytes(plan.estimatedDecodedFrameBytes)} • saída ${formatBytes(plan.estimatedOutputFrameBytes)}" }.getOrElse { "não calculada" }}")
                            Text("Compatibilidade de codecs", style = MaterialTheme.typography.titleMedium)
                            Text(codecInspectionStatus, style = MaterialTheme.typography.bodySmall)
                            val compatibleDecoder = videoDecoders.firstOrNull { it.supports(info.width, info.height, info.frameRate?.toDouble() ?: 30.0) }
                            Text("Decodificador de entrada: " + (compatibleDecoder?.let {
                                "${it.codecName} • ${if (it.isHardwareAccelerated) "hardware" else if (it.isSoftwareOnly) "software" else "aceleração não classificada"}"
                            } ?: if (videoDecoders.isEmpty()) "não identificado" else "nenhum listado confirmou as dimensões/FPS"))
                            val planned = runCatching { com.thsantz.aiupscalestudio.media.VideoProcessingPlan.create(info, scale = 2) }.getOrNull()
                            val compatibleEncoder = planned?.let { plan -> h264Encoders.firstOrNull { it.supports(plan.outputWidth, plan.outputHeight, plan.frameRate) } }
                            Text("Codificador H.264 para saída 2×: " + (compatibleEncoder?.let {
                                "${it.codecName} • ${if (it.isHardwareAccelerated) "hardware" else if (it.isSoftwareOnly) "software" else "aceleração não classificada"}"
                            } ?: if (h264Encoders.isEmpty()) "não encontrado" else "nenhum listado confirmou dimensões/FPS"))
                            Text("A compatibilidade é uma pré-verificação; o Android ainda precisa aceitar a configuração real do codec.", style = MaterialTheme.typography.bodySmall)
                            Button(
                                enabled = !videoDecodeTestRunning && info.isValid,
                                onClick = {
                                    val sourceUri = selectedMedia
                                    val sourceInfo = videoInspection
                                    if (sourceUri != null && sourceInfo != null) {
                                        coroutineScope.launch {
                                            videoDecodeTestRunning = true
                                            videoDecodeStatus = "Decodificando até 3 quadros…"
                                            videoFramePreview = null
                                            var retainedBitmap: Bitmap? = null
                                            var firstPtsUs: Long? = null
                                            try {
                                                val count = withContext(Dispatchers.IO) {
                                                    VideoFrameDecoder.decode(
                                                        context = context,
                                                        uri = sourceUri,
                                                        inspection = sourceInfo,
                                                        maxFrames = 3
                                                    ) { frame ->
                                                        if (retainedBitmap == null) {
                                                            retainedBitmap = frame.bitmap
                                                            firstPtsUs = frame.presentationTimeUs
                                                        } else {
                                                            frame.bitmap.recycle()
                                                        }
                                                    }
                                                }
                                                videoFramePreview = retainedBitmap
                                                retainedBitmap = null
                                                videoDecodeStatus = "Decodificação real aprovada: $count quadro(s) • primeiro PTS $firstPtsUs µs • rotação ${sourceInfo.rotationDegrees}°."
                                                AppOperationLog.record(context, "Teste de decodificação de vídeo concluído", "frames=$count firstPtsUs=$firstPtsUs mime=${sourceInfo.mimeType} rotation=${sourceInfo.rotationDegrees}")
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (error: Exception) {
                                                videoDecodeStatus = "Falha na decodificação: " + (error.message ?: "erro desconhecido")
                                                AppOperationLog.record(context, "Falha no teste de decodificação de vídeo", error = error)
                                            } finally {
                                                retainedBitmap?.let { if (!it.isRecycled) it.recycle() }
                                                videoDecodeTestRunning = false
                                            }
                                        }
                                    }
                                }
                            ) {
                                Text(if (videoDecodeTestRunning) "Testando decodificação…" else "Testar decodificação (3 quadros)")
                            }
                            if (videoDecodeTestRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(videoDecodeStatus, style = MaterialTheme.typography.bodySmall)
                            videoFramePreview?.takeIf { !it.isRecycled }?.let { frame ->
                                Image(
                                    bitmap = frame.asImageBitmap(),
                                    contentDescription = "Primeiro quadro decodificado do vídeo",
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                            Text("Este teste valida a decodificação no aparelho. O upscale por IA, a codificação e a exportação do vídeo ainda estão em desenvolvimento.", style = MaterialTheme.typography.bodySmall)
                        } else if (inspectionError != null) {
                            Text("Não foi possível analisar: $inspectionError", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("Lendo metadados do vídeo…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (selectedMediaType == "Foto") {
                        when {
                            imageInspection != null -> {
                                val info = imageInspection!!
                                Text("Análise da imagem", style = MaterialTheme.typography.titleMedium)
                                Text("${info.displayName ?: "Imagem"} • ${info.width} × ${info.height} (${String.format("%.2f", info.megapixels)} MP)")
                                Text("Formato: ${info.mimeType ?: "não informado"}")
                                Text("Orientação EXIF: ${info.rotationDegrees}°${if (info.isMirrored) " • espelhada" else ""}${if (info.rotationDegrees == 0 && !info.isMirrored) " (normal)" else " (correção necessária na renderização)"}")
                                Text("Arquivo: ${info.fileSizeBytes?.let { formatBytes(it) } ?: "tamanho desconhecido"}")
                                Text("Memória estimada para decodificar: ${formatBytes(info.estimatedDecodedBytes)}")
                                Text("Pixels estimados para saída 4x: ${formatBytes(info.estimatedFourXOutputBytes)}")
                                previewBitmap?.let { bitmap ->
                                    Image(
                                        bitmap = bitmap.asImageBitmap(),
                                        contentDescription = "Prévia com orientação EXIF corrigida",
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                                info.warnings.forEach { Text("Atenção: $it", style = MaterialTheme.typography.bodySmall) }
                            }
                            inspectionError != null -> Text("Não foi possível analisar: $inspectionError", style = MaterialTheme.typography.bodySmall)
                            else -> Text("Analisando dimensões e metadados…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("Nenhum arquivo selecionado.")
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI Model Hub", style = MaterialTheme.typography.titleLarge)
                Text("Modelo para fotografias", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !modelDownloading && !modelValidating && !photoProcessing,
                        onClick = {
                            selectedModelId = PhotoModelCatalog.realEsrGeneralX4V3.descriptor.id
                            modelInstalled = false
                            modelProgress = null
                            modelStatus = "Verificando modelo…"
                        }
                    ) { Text(if (selectedModelId == PhotoModelCatalog.realEsrGeneralX4V3.descriptor.id) "✓ General rápido" else "General rápido") }
                    Button(
                        enabled = !modelDownloading && !modelValidating && !photoProcessing,
                        onClick = {
                            selectedModelId = PhotoModelCatalog.realEsrganX4Plus.descriptor.id
                            modelInstalled = false
                            modelProgress = null
                            modelStatus = "Verificando modelo…"
                        }
                    ) { Text(if (selectedModelId == PhotoModelCatalog.realEsrganX4Plus.descriptor.id) "✓ x4plus referência" else "x4plus referência") }
                }
                Text(
                    if (selectedModelId == PhotoModelCatalog.realEsrGeneralX4V3.descriptor.id)
                        "Perfil equilibrado: modelo compacto para fotos do dia a dia; compare rostos e texturas antes de adotá-lo como resultado definitivo."
                    else
                        "Perfil de maior custo: mantém o Real-ESRGAN x4plus como referência para comparação visual.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(modelAsset.descriptor.displayName, style = MaterialTheme.typography.titleMedium)
                Text("Super-resolução fotográfica 4x • ONNX FP32 • ${formatBytes(modelAsset.descriptor.downloadSizeBytes)}")
                Text("RAM recomendada: pelo menos ${formatBytes(modelAsset.minimumRecommendedRamBytes)} • blocos de ${modelAsset.recommendedTileEdge}px")
                Text("Licença: ${modelAsset.descriptor.licenseName}")
                Text("O modelo é baixado para o armazenamento privado do app e verificado por SHA-256 antes de ser ativado.")
                Text(modelStatus, style = MaterialTheme.typography.bodySmall)
                if (modelDownloading) {
                    modelProgress?.fraction?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
                    modelProgress?.let { progress ->
                        Text("${formatBytes(progress.downloadedBytes)} de ${progress.totalBytes?.let(::formatBytes) ?: "tamanho desconhecido"}")
                    }
                }
                Button(
                    enabled = !modelDownloading && !modelInstalled,
                    onClick = {
                        coroutineScope.launch {
                            modelDownloading = true
                            modelProgress = null
                            AppOperationLog.record(context, "Download do modelo iniciado", "model=${modelAsset.descriptor.id}")
                            modelStatus = "Baixando modelo…"
                            try {
                                val availableBytes = StatFs(context.filesDir.absolutePath).availableBytes
                                val requiredFreeBytes = maxOf(modelAsset.descriptor.downloadSizeBytes * 3L, 24L * 1024L * 1024L)
                                require(availableBytes >= requiredFreeBytes) {
                                    "Espaço livre insuficiente para baixar e validar este modelo com segurança."
                                }
                                OnnxModelDownloader.download(modelAsset.remote, modelDirectory) { progress ->
                                    coroutineScope.launch { modelProgress = progress }
                                }
                                modelInstalled = OnnxModelDownloader.isInstalled(modelAsset.remote, modelDirectory)
                                check(modelInstalled) { "A verificação do modelo não foi concluída." }
                                modelStatus = "Modelo baixado; SHA-256 conferido."
                                AppOperationLog.record(context, "Download e SHA-256 do modelo concluídos", "model=${modelAsset.descriptor.id} installed=$modelInstalled")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppOperationLog.record(context, "Falha no download/validação do modelo", error = error)
                                modelStatus = error.message ?: "Falha ao instalar o modelo."
                            } finally {
                                modelDownloading = false
                            }
                        }
                    }
                ) {
                    Text(if (modelInstalled) "Modelo instalado" else if (modelDownloading) "Baixando…" else "Baixar modelo")
                }
                Text("Backend do teste de desempenho", style = MaterialTheme.typography.titleMedium)
                Text("Automático usa XNNPACK; NNAPI tenta aceleração do sistema e pode recorrer à CPU. CPU força execução na CPU.", style = MaterialTheme.typography.bodySmall)
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !modelValidating, onClick = { benchmarkAcceleration = AccelerationPreference.AUTOMATIC }) { Text(if (benchmarkAcceleration == AccelerationPreference.AUTOMATIC) "✓ Auto" else "Auto") }
                    Button(enabled = !modelValidating, onClick = { benchmarkAcceleration = AccelerationPreference.GPU_PREFERRED }) { Text(if (benchmarkAcceleration == AccelerationPreference.GPU_PREFERRED) "✓ NNAPI" else "NNAPI") }
                    Button(enabled = !modelValidating, onClick = { benchmarkAcceleration = AccelerationPreference.CPU_ONLY }) { Text(if (benchmarkAcceleration == AccelerationPreference.CPU_ONLY) "✓ CPU" else "CPU") }
                }
                Button(
                    enabled = modelInstalled && !modelDownloading && !modelValidating && !photoProcessing,
                    onClick = {
                        coroutineScope.launch {
                            modelValidating = true
                            AppOperationLog.record(context, "Teste ONNX iniciado", "model=${modelAsset.descriptor.id} requested_backend=$benchmarkAcceleration")
                            modelStatus = "Carregando o modelo e executando um teste real de 4x…"
                            var session: com.thsantz.aiupscalestudio.ai.OnnxModelSession? = null
                            var inputBitmap: Bitmap? = null
                            var outputBitmap: Bitmap? = null
                            try {
                                val benchmarkStartedNs = android.os.SystemClock.elapsedRealtimeNanos()
                                val sessionStartedNs = benchmarkStartedNs
                                val benchmarkMemory = ActivityManager.MemoryInfo()
                                context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(benchmarkMemory)
                                val openedSession = PhotoModelInstaller.installAndOpen(
                                    asset = modelAsset,
                                    privateModelsDirectory = modelDirectory,
                                    acceleration = benchmarkAcceleration,
                                    availableMemoryBytes = benchmarkMemory.availMem,
                                    availableMemoryBytesProvider = {
                                        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(benchmarkMemory)
                                        benchmarkMemory.availMem
                                    }
                                )
                                val sessionReadyNs = android.os.SystemClock.elapsedRealtimeNanos()
                                session = openedSession
                                // Benchmark one model-sized tile: this is closer to real photo work
                                // than a tiny smoke tensor, while remaining bounded in memory.
                                val benchmarkEdge = modelAsset.recommendedTileEdge
                                val sourceBitmap = Bitmap.createBitmap(benchmarkEdge, benchmarkEdge, Bitmap.Config.ARGB_8888)
                                inputBitmap = sourceBitmap
                                val pixels = IntArray(benchmarkEdge * benchmarkEdge) { index ->
                                    val x = index % benchmarkEdge
                                    val y = index / benchmarkEdge
                                    Color.rgb((x * 2).coerceAtMost(255), (y * 2).coerceAtMost(255), (x + y).coerceAtMost(255))
                                }
                                sourceBitmap.setPixels(pixels, 0, benchmarkEdge, 0, 0, benchmarkEdge, benchmarkEdge)
                                val inference = OnnxBitmapTileInference(openedSession, modelAsset.tensorSpec)
                                val warmupStartedNs = android.os.SystemClock.elapsedRealtimeNanos()
                                outputBitmap = inference.upscale(sourceBitmap, 4)
                                val warmupFinishedNs = android.os.SystemClock.elapsedRealtimeNanos()
                                val expectedOutputEdge = Math.multiplyExact(benchmarkEdge, modelAsset.tensorSpec.scaleFactor)
                                check(outputBitmap?.width == expectedOutputEdge && outputBitmap?.height == expectedOutputEdge) {
                                    "O modelo retornou dimensões inesperadas no aquecimento."
                                }
                                outputBitmap?.recycle()
                                outputBitmap = null

                                val measuredRunsMs = mutableListOf<Long>()
                                repeat(3) {
                                    val inferenceStartedNs = android.os.SystemClock.elapsedRealtimeNanos()
                                    val measuredOutput = inference.upscale(sourceBitmap, 4)
                                    val inferenceFinishedNs = android.os.SystemClock.elapsedRealtimeNanos()
                                    outputBitmap = measuredOutput
                                    check(measuredOutput.width == expectedOutputEdge && measuredOutput.height == expectedOutputEdge) {
                                        "O modelo retornou dimensões inesperadas no benchmark."
                                    }
                                    measuredRunsMs += (inferenceFinishedNs - inferenceStartedNs) / 1_000_000L
                                    measuredOutput.recycle()
                                    outputBitmap = null
                                }
                                val backend = openedSession.requestedBackend.name
                                val fallback = openedSession.fallbackReason?.let { " • fallback: $it" } ?: ""
                                val modelOpenMs = (sessionReadyNs - sessionStartedNs) / 1_000_000L
                                val warmupMs = (warmupFinishedNs - warmupStartedNs) / 1_000_000L
                                val medianInferenceMs = measuredRunsMs.sorted()[1]
                                val averageInferenceMs = measuredRunsMs.average().toLong()
                                val outputPixels = expectedOutputEdge.toLong() * expectedOutputEdge.toLong()
                                val medianThroughputMpxPerSecond = if (medianInferenceMs > 0L) {
                                    outputPixels.toDouble() / medianInferenceMs.toDouble() / 1_000.0
                                } else 0.0
                                val totalSmokeMs = (android.os.SystemClock.elapsedRealtimeNanos() - benchmarkStartedNs) / 1_000_000L
                                modelStatus = "IA aprovada: ${benchmarkEdge}×${benchmarkEdge} → ${expectedOutputEdge}×${expectedOutputEdge} • $backend • mediana ${medianInferenceMs} ms$fallback"
                                AppOperationLog.record(
                                    context,
                                    "Benchmark ONNX concluído",
                                    "input=${benchmarkEdge}x$benchmarkEdge output=${expectedOutputEdge}x$expectedOutputEdge warmup_ms=$warmupMs runs_ms=${measuredRunsMs.joinToString(",")} median_ms=$medianInferenceMs average_ms=$averageInferenceMs output_megapixels_per_second=${String.format("%.3f", medianThroughputMpxPerSecond)} requested_backend=$benchmarkAcceleration backend=$backend threads=${openedSession.intraOpThreads} available_memory_bytes=${benchmarkMemory.availMem} session_open_ms=$modelOpenMs total_benchmark_ms=$totalSmokeMs fallback=${openedSession.fallbackReason ?: "none"}; synthetic model-sized tile benchmark, not a full-photo timing"
                                )
                                benchmarkHistory = AppOperationLog.snapshot(context).lineSequence()
                                    .filter { it.contains("Benchmark ONNX concluído") }
                                    .toList().takeLast(3)
                                    .joinToString("\n")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppOperationLog.record(context, "Falha no teste ONNX", error = error)
                                modelStatus = "Falha no teste ONNX: ${error.message ?: "erro desconhecido"}"
                            } finally {
                                outputBitmap?.let { if (!it.isRecycled) it.recycle() }
                                inputBitmap?.let { if (!it.isRecycled) it.recycle() }
                                runCatching { session?.close() }
                                modelValidating = false
                            }
                        }
                    }
                ) {
                    Text(if (modelValidating) "Testando IA…" else "Testar IA neste aparelho")
                }
                if (modelValidating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (benchmarkHistory.isNotBlank()) {
                    Text("Últimos testes neste aparelho", style = MaterialTheme.typography.titleMedium)
                    Text(benchmarkHistory, style = MaterialTheme.typography.bodySmall)
                    Text("Compare testes feitos em condições térmicas e de bateria semelhantes. O resultado mede um tile sintético do modelo, não uma foto inteira.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Photo AI • Super-resolução", style = MaterialTheme.typography.titleLarge)
                Text("Processamento local em blocos, sem enviar sua foto para servidores.")
                Text("Fator de ampliação", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (2..5).forEach { factor ->
                        Button(
                            enabled = !photoProcessing,
                            onClick = { selectedScale = factor }
                        ) { Text(if (selectedScale == factor) "✓ ${factor}x" else "${factor}x") }
                    }
                }
                val sourceInfo = imageInspection
                if (sourceInfo != null) {
                    val outputWidth = sourceInfo.width.toLong() * selectedScale
                    val outputHeight = sourceInfo.height.toLong() * selectedScale
                    Text("Saída estimada: ${outputWidth} × ${outputHeight} px")
                    Text(
                        if (selectedScale == 4) "IA nativa 4x."
                        else "O modelo faz a restauração em 4x e ajusta o tamanho final para ${selectedScale}x por reamostragem."
                    , style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    enabled = selectedMediaType == "Foto" && selectedMedia != null &&
                        imageInspection != null && modelInstalled && !modelDownloading &&
                        !modelValidating && !photoProcessing,
                    onClick = {
                        val inspection = imageInspection
                        val memoryInfo = ActivityManager.MemoryInfo()
                        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memoryInfo)
                        val freeBytes = StatFs(context.cacheDir.absolutePath).availableBytes
                        when {
                            device.totalRamBytes < modelAsset.minimumRecommendedRamBytes ->
                                photoStatus = "Este aparelho não atende à recomendação mínima de RAM total do modelo."
                            memoryInfo.availMem < 1536L * 1024L * 1024L ->
                                photoStatus = "Libere pelo menos 1,5 GB de RAM antes de iniciar."
                            inspection == null || (inspection.estimatedFourXOutputBytes * selectedScale.toLong() * selectedScale.toLong() / 16L) > freeBytes - 64L * 1024L * 1024L ->
                                photoStatus = "Espaço temporário insuficiente para gerar a imagem ${selectedScale}x."
                            else -> photoOutputPicker.launch("AI-Upscale-${selectedScale}x.png")
                        }
                    }
                ) {
                    Text("Ampliar foto ${selectedScale}x e salvar PNG")
                }
                if (photoProcessing) {
                    Button(
                        onClick = {
                            photoStatus = "Solicitando cancelamento…"
                            AppOperationLog.record(context, "Cancelamento solicitado", "workId=$activePhotoWorkId")
                            activePhotoWorkId?.let { androidx.work.WorkManager.getInstance(context).cancelWorkById(it) }
                        }
                    ) {
                        Text("Cancelar processamento")
                    }
                    val percent = photoProgress?.percent
                    if (percent == null) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(
                            progress = { percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("${photoProgress?.completedTiles ?: 0} de ${photoProgress?.totalTiles ?: 0} blocos • $percent%")
                    }
                }
                Text(photoStatus, style = MaterialTheme.typography.bodySmall)
                if (workInfos.isNotEmpty()) {
                    Text("Histórico de trabalhos", style = MaterialTheme.typography.titleMedium)
                    workInfos.take(5).forEach { info ->
                        val label = when (info.state) {
                            androidx.work.WorkInfo.State.SUCCEEDED -> "Concluído"
                            androidx.work.WorkInfo.State.FAILED -> "Falhou"
                            androidx.work.WorkInfo.State.CANCELLED -> "Cancelado"
                            androidx.work.WorkInfo.State.RUNNING -> "Em andamento"
                            androidx.work.WorkInfo.State.ENQUEUED -> "Na fila"
                            androidx.work.WorkInfo.State.BLOCKED -> "Aguardando"
                        }
                        Text("$label • ${info.id.toString().take(8)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                val originalPreview = previewBitmap
                val enhancedPreview = processedPreviewBitmap
                if (originalPreview != null && enhancedPreview != null &&
                    !originalPreview.isRecycled && !enhancedPreview.isRecycled
                ) {
                    BeforeAfterComparison(original = originalPreview, enhanced = enhancedPreview)
                } else if (enhancedPreview != null && !enhancedPreview.isRecycled) {
                    Text("Prévia do resultado 4x", style = MaterialTheme.typography.titleMedium)
                    Image(
                        bitmap = enhancedPreview.asImageBitmap(),
                        contentDescription = "Prévia reduzida da imagem ampliada por IA",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text("A prévia é reduzida para economizar memória. O PNG salvo mantém a resolução completa.")
                }
            }
        }

        StudioModuleCard("Photo AI", "Upscale, nitidez, redução de ruído e restauração.")
        StudioModuleCard("Video AI", "Melhoria por quadros, desentrelaçamento e restauração.")
        StudioModuleCard("Face Lab", "Ferramentas de recuperação facial.")
        StudioModuleCard("AI Model Hub", "Gerencie modelos baixados e atualizações.")

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Relatório completo da operação", style = MaterialTheme.typography.titleLarge)
                Text("Copia o diagnóstico do aparelho, estado do modelo, histórico dos trabalhos, progresso e erros com stack trace. O relatório não inclui o conteúdo das fotos nem o caminho privado completo dos arquivos.")
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val memoryInfo = ActivityManager.MemoryInfo()
                        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memoryInfo)
                        val storage = StatFs(context.filesDir.absolutePath)
                        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                        val report = buildString {
                            appendLine("AI UPSCALE STUDIO — RELATÓRIO COMPLETO DA OPERAÇÃO")
                            appendLine("Gerado em: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", java.util.Locale.US).format(java.util.Date())}")
                            appendLine("Versão: ${packageInfo.versionName} (${packageInfo.versionCode})")
                            appendLine("Pacote: ${context.packageName}")
                            appendLine()
                            appendLine("=== APARELHO / SISTEMA ===")
                            appendLine("Fabricante: ${device.manufacturer}")
                            appendLine("Modelo: ${device.model}")
                            appendLine("Android: ${device.androidRelease} (API ${device.sdkInt})")
                            appendLine("Build fingerprint: ${android.os.Build.FINGERPRINT}")
                            appendLine("Security patch: ${android.os.Build.VERSION.SECURITY_PATCH}")
                            appendLine("ABIs do sistema: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                            appendLine("RAM total: ${formatBytes(device.totalRamBytes)}")
                            appendLine("RAM disponível agora: ${formatBytes(memoryInfo.availMem)}")
                            appendLine("Armazenamento livre no app: ${formatBytes(storage.availableBytes)}")
                            appendLine("ABIs: ${device.supportedAbis.joinToString()}")
                            appendLine("Vulkan detectado: ${device.hasVulkanFeature}")
                            appendLine("Perfil: ${recommendation.profileName}; escala recomendada até ${recommendation.maxRecommendedScale}x; tile ${recommendation.preferredTileEdge}px")
                            appendLine()
                            appendLine("=== MODELO IA ===")
                            appendLine("Modelo: ${modelAsset.descriptor.displayName}")
                            appendLine("ID: ${modelAsset.descriptor.id}")
                            appendLine("Instalado e SHA-256 conferido: $modelInstalled")
                            appendLine("Status atual: $modelStatus")
                            appendLine("Download ativo: $modelDownloading; validação ativa: $modelValidating")
                            appendLine("Progresso download: ${modelProgress?.let { "${formatBytes(it.downloadedBytes)} / ${it.totalBytes?.let(::formatBytes) ?: "desconhecido"}" } ?: "não disponível"}")
                            appendLine()
                            appendLine("=== MÍDIA SELECIONADA ===")
                            appendLine("Tipo: ${selectedMediaType ?: "nenhum"}")
                            appendLine("URI: ${selectedMedia?.let { "content://${it.authority ?: "unknown"}/[redigido]" } ?: "nenhuma"}")
                            appendLine("Análise: ${imageInspection?.let { "${it.width}x${it.height}; mime=${it.mimeType}; bytes=${it.fileSizeBytes}; megapixels=${it.megapixels}" } ?: inspectionError ?: "não disponível"}")
                            appendLine()
                            appendLine("=== OPERAÇÃO DE FOTO ===")
                            appendLine("Em execução: $photoProcessing")
                            appendLine("Status: $photoStatus")
                            appendLine("Progresso: ${photoProgress?.let { "${it.percent}% (${it.completedTiles}/${it.totalTiles} tiles)" } ?: "não disponível"}")
                            appendLine("Work ID ativo: ${activePhotoWorkId ?: "nenhum"}")
                            appendLine()
                            appendLine("=== HISTÓRICO WORKMANAGER ===")
                            if (workInfos.isEmpty()) appendLine("Nenhum trabalho registrado.")
                            workInfos.forEach { info ->
                                appendLine("ID=${info.id}; state=${info.state}; attempt=${info.runAttemptCount}; tags=${info.tags.joinToString()}")
                                appendLine("  progress=${info.progress.keyValueMap}")
                                appendLine("  output=${info.outputData.keyValueMap}")
                            }
                            appendLine()
                            appendLine("=== LOG PERSISTENTE DE EVENTOS / ERROS ===")
                            appendLine(AppOperationLog.snapshot(context).ifBlank { "Nenhum evento registrado." })
                            appendLine()
                            appendLine("=== FIM DO RELATÓRIO ===")
                        }
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard.setPrimaryClip(ClipData.newPlainText("AI Upscale Studio — relatório", report))
                        AppOperationLog.record(context, "Relatório completo copiado para a área de transferência", "characters=${report.length}")
                        Toast.makeText(context, "Relatório completo copiado. Pode colar aqui na conversa.", Toast.LENGTH_LONG).show()
                    }
                ) { Text("Copiar relatório completo da operação") }
            }
        }

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Diagnóstico do aparelho", style = MaterialTheme.typography.titleLarge)
                Text("${device.manufacturer} ${device.model}")
                Text("Android ${device.androidRelease} (API ${device.sdkInt})")
                Text("RAM total: ${"%.1f".format(device.ramGiB)} GB")
                Text("RAM disponível: ${"%.1f".format(device.availableRamGiB)} GB")
                Text("Armazenamento livre: ${"%.1f".format(device.availableStorageGiB)} GB")
                Text("Arquiteturas: ${device.supportedAbis.joinToString()}")
                Text("Recurso Vulkan detectado: ${if (device.hasVulkanFeature) "Sim" else "Não"}")
                Text("Perfil recomendado: ${recommendation.profileName}", style = MaterialTheme.typography.titleMedium)
                Text("Escala inicial recomendada: até ${recommendation.maxRecommendedScale}x")
                Text("Tile sugerido: ${recommendation.preferredTileEdge}px")
                recommendation.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                Text("A detecção de Vulkan não garante suporte de cada modelo; o backend será validado individualmente.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("O upscale fotográfico 4x usa inferência ONNX local e exporta PNG. O motor de vídeo ainda está em desenvolvimento.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BeforeAfterComparison(original: Bitmap, enhanced: Bitmap) {
    var reveal by remember(original, enhanced) { mutableStateOf(0.5f) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Compare antes e depois", style = MaterialTheme.typography.titleMedium)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
        ) {
            Image(
                bitmap = enhanced.asImageBitmap(),
                contentDescription = "Resultado ampliado por IA",
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                contentScale = ContentScale.Fit
            )
            Image(
                bitmap = original.asImageBitmap(),
                contentDescription = "Imagem original",
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .drawWithContent {
                        clipRect(right = size.width * reveal) {
                            this@drawWithContent.drawContent()
                        }
                    },
                contentScale = ContentScale.Fit
            )
        }
        Slider(
            value = reveal,
            onValueChange = { reveal = it.coerceIn(0f, 1f) },
            valueRange = 0f..1f
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("Original", style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.weight(1f))
            Text("IA 4×", style = MaterialTheme.typography.labelMedium)
        }
        Text(
            "Arraste o controle para revelar o resultado. A comparação usa prévias reduzidas; o PNG exportado mantém a resolução completa.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun StudioModuleCard(title: String, description: String) {
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do { value /= 1024.0; unit++ } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format("%.1f %s", value, units[unit])
}
