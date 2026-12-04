package com.thsantz.aiupscalestudio

import android.app.ActivityManager
import android.content.Intent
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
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
import com.thsantz.aiupscalestudio.ai.OnnxBitmapTileInference
import com.thsantz.aiupscalestudio.ai.PhotoModelInstaller
import com.thsantz.aiupscalestudio.media.PhotoTileProcessor
import com.thsantz.aiupscalestudio.media.TileProgress
import com.thsantz.aiupscalestudio.media.RgbaPreviewDecoder
import com.thsantz.aiupscalestudio.ai.OnnxModelDownloader
import com.thsantz.aiupscalestudio.ai.PhotoModelCatalog
import com.thsantz.aiupscalestudio.device.DeviceProfileInspector
import com.thsantz.aiupscalestudio.device.ProcessingAdvisor
import com.thsantz.aiupscalestudio.media.ImageInspection
import com.thsantz.aiupscalestudio.media.ImageInspector
import com.thsantz.aiupscalestudio.media.ImageDecoder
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
    val modelAsset = remember { PhotoModelCatalog.realEsrganX4Plus }
    val modelDirectory = remember(context) { File(context.filesDir, "ai_models") }
    val coroutineScope = rememberCoroutineScope()
    var modelInstalled by remember { mutableStateOf(false) }
    var modelDownloading by remember { mutableStateOf(false) }
    var modelValidating by remember { mutableStateOf(false) }
    var modelProgress by remember { mutableStateOf<ModelDownloadProgress?>(null) }
    var modelStatus by remember { mutableStateOf("Verificando modelo…") }
    var photoProcessing by remember { mutableStateOf(false) }
    var photoProgress by remember { mutableStateOf<TileProgress?>(null) }
    var photoStatus by remember { mutableStateOf("Selecione uma foto e instale o modelo para começar.") }
    var selectedMedia by remember { mutableStateOf<Uri?>(null) }
    var selectedMediaType by remember { mutableStateOf<String?>(null) }
    var imageInspection by remember { mutableStateOf<ImageInspection?>(null) }
    var inspectionError by remember { mutableStateOf<String?>(null) }
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var processedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(modelDirectory) {
        modelInstalled = OnnxModelDownloader.isInstalled(modelAsset.remote, modelDirectory)
        modelStatus = if (modelInstalled) "Modelo baixado; SHA-256 conferido" else "Modelo ainda não instalado"
    }

    DisposableEffect(previewBitmap) {
        val bitmap = previewBitmap
        onDispose {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    DisposableEffect(processedPreviewBitmap) {
        val bitmap = processedPreviewBitmap
        onDispose {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    LaunchedEffect(selectedMedia, selectedMediaType) {
        imageInspection = null
        inspectionError = null
        previewBitmap = null
        val uri = selectedMedia
        if (uri != null && selectedMediaType == "Foto") {
            var decodedPreview: Bitmap? = null
            try {
                val result = withContext(Dispatchers.IO) {
                    val inspection = ImageInspector.inspect(context.contentResolver, uri)
                    val preview = ImageDecoder.decodeOrientedPreview(context.contentResolver, uri).bitmap
                    inspection to preview
                }
                imageInspection = result.first
                decodedPreview = result.second
                previewBitmap = decodedPreview
                decodedPreview = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                inspectionError = error.message ?: "Falha ao analisar a imagem."
            } finally {
                decodedPreview?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    fun retainSelection(uri: Uri?, type: String) {
        if (uri == null) return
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

    LaunchedEffect(context) {
        androidx.work.WorkManager.getInstance(context)
            .getWorkInfosByTagFlow(com.thsantz.aiupscalestudio.worker.PhotoUpscaleWork.TAG)
            .collect { infos ->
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
                activePhotoWorkId = com.thsantz.aiupscalestudio.worker.PhotoUpscaleWork.enqueue(context, inputUri, destination, 4)
                photoProcessing = true
                photoProgress = null
                loadedOutputUri = null
                processedPreviewBitmap = null
                photoStatus = "Trabalho salvo. O upscale continuará em segundo plano."
            } catch (error: Exception) {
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
                Text(modelAsset.descriptor.displayName, style = MaterialTheme.typography.titleMedium)
                Text("Super-resolução fotográfica 4x • ONNX FP32 • aproximadamente 67 MB")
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
                            modelStatus = "Baixando modelo…"
                            try {
                                val availableBytes = StatFs(context.filesDir.absolutePath).availableBytes
                                require(availableBytes >= 140L * 1024L * 1024L) {
                                    "É necessário ter pelo menos 140 MB livres para baixar e ativar este modelo com segurança."
                                }
                                OnnxModelDownloader.download(modelAsset.remote, modelDirectory) { progress ->
                                    coroutineScope.launch { modelProgress = progress }
                                }
                                modelInstalled = OnnxModelDownloader.isInstalled(modelAsset.remote, modelDirectory)
                                check(modelInstalled) { "A verificação do modelo não foi concluída." }
                                modelStatus = "Modelo baixado; SHA-256 conferido."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                modelStatus = error.message ?: "Falha ao instalar o modelo."
                            } finally {
                                modelDownloading = false
                            }
                        }
                    }
                ) {
                    Text(if (modelInstalled) "Modelo instalado" else if (modelDownloading) "Baixando…" else "Baixar modelo 4x")
                }
                Button(
                    enabled = modelInstalled && !modelDownloading && !modelValidating && !photoProcessing,
                    onClick = {
                        coroutineScope.launch {
                            modelValidating = true
                            modelStatus = "Carregando o modelo e executando um teste real de 4x…"
                            var session: com.thsantz.aiupscalestudio.ai.OnnxModelSession? = null
                            var inputBitmap: Bitmap? = null
                            var outputBitmap: Bitmap? = null
                            try {
                                val openedSession = PhotoModelInstaller.installAndOpen(
                                    asset = modelAsset,
                                    privateModelsDirectory = modelDirectory
                                )
                                session = openedSession
                                val sourceBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                                inputBitmap = sourceBitmap
                                val pixels = IntArray(16 * 16) { index ->
                                    val x = index % 16
                                    val y = index / 16
                                    Color.rgb(x * 16, y * 16, (x + y) * 8)
                                }
                                sourceBitmap.setPixels(pixels, 0, 16, 0, 0, 16, 16)
                                val resultBitmap = OnnxBitmapTileInference(openedSession, modelAsset.tensorSpec)
                                    .upscale(sourceBitmap, 4)
                                outputBitmap = resultBitmap
                                check(resultBitmap.width == 64 && resultBitmap.height == 64) {
                                    "O modelo retornou dimensões inesperadas."
                                }
                                val backend = openedSession.requestedBackend.name
                                val fallback = openedSession.fallbackReason?.let { " • fallback: $it" } ?: ""
                                modelStatus = "Teste de IA concluído: 16×16 → 64×64 • backend $backend$fallback"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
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
            }
        }

        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Photo AI • Super-resolução 4x", style = MaterialTheme.typography.titleLarge)
                Text("Processamento local em blocos, sem enviar sua foto para servidores.")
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
                            inspection == null || inspection.estimatedFourXOutputBytes > freeBytes - 64L * 1024L * 1024L ->
                                photoStatus = "Espaço temporário insuficiente para gerar a imagem 4x."
                            else -> photoOutputPicker.launch("AI-Upscale-4x.png")
                        }
                    }
                ) {
                    Text("Ampliar foto 4x e salvar PNG")
                }
                if (photoProcessing) {
                    Button(
                        onClick = {
                            photoStatus = "Solicitando cancelamento…"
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
                processedPreviewBitmap?.let { bitmap ->
                    Text("Prévia do resultado 4x", style = MaterialTheme.typography.titleMedium)
                    Image(
                        bitmap = bitmap.asImageBitmap(),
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
