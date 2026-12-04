package com.thsantz.aiupscalestudio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.thsantz.aiupscalestudio.device.DeviceProfileInspector
import com.thsantz.aiupscalestudio.device.ProcessingAdvisor
import com.thsantz.aiupscalestudio.media.ImageInspection
import com.thsantz.aiupscalestudio.media.ImageInspector
import com.thsantz.aiupscalestudio.media.ImageDecoder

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
    var selectedMedia by remember { mutableStateOf<Uri?>(null) }
    var selectedMediaType by remember { mutableStateOf<String?>(null) }
    var imageInspection by remember { mutableStateOf<ImageInspection?>(null) }
    var inspectionError by remember { mutableStateOf<String?>(null) }
    var previewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    LaunchedEffect(selectedMedia, selectedMediaType) {
        imageInspection = null
        inspectionError = null
        previewBitmap?.let { if (!it.isRecycled) it.recycle() }
        previewBitmap = null
        val uri = selectedMedia
        if (uri != null && selectedMediaType == "Foto") {
            try {
                imageInspection = ImageInspector.inspect(context.contentResolver, uri)
                previewBitmap = ImageDecoder.decodeOrientedPreview(context.contentResolver, uri).bitmap
            } catch (error: Exception) {
                inspectionError = error.message ?: "Falha ao analisar a imagem."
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
        selectedMedia = uri
        selectedMediaType = type
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> retainSelection(uri, "Foto")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> retainSelection(uri, "Vídeo")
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
                Button(onClick = { photoPicker.launch(arrayOf("image/*")) }) { Text("Selecionar foto") }
                Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("Selecionar vídeo") }
                if (selectedMedia != null) {
                    Text("Arquivo selecionado: $selectedMediaType")
                    Text(selectedMedia.toString(), style = MaterialTheme.typography.bodySmall)
                    Text("A seleção está pronta. O processamento será habilitado quando o motor correspondente estiver integrado.", style = MaterialTheme.typography.bodySmall)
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

        StudioModuleCard("Photo AI", "Upscale, nitidez, redução de ruído e restauração de fotos.")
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
        Text("Base técnica em desenvolvimento. Os motores de IA ainda não estão integrados.", style = MaterialTheme.typography.bodySmall)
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
