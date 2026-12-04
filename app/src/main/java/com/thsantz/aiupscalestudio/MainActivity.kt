package com.thsantz.aiupscalestudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("AI Upscale Studio", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Restaure e amplie fotos e vídeos com ferramentas de IA.",
            style = MaterialTheme.typography.bodyLarge
        )
        StudioModuleCard("Photo AI", "Upscale, nitidez, redução de ruído e restauração de fotos.")
        StudioModuleCard("Video AI", "Melhoria por quadros, desentrelaçamento e restauração.")
        StudioModuleCard("Face Lab", "Ferramentas de recuperação facial.")
        StudioModuleCard("AI Model Hub", "Gerencie modelos baixados e atualizações.")
        Text(
            "Prévia da interface — os motores de IA serão integrados e validados por etapas.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun StudioModuleCard(title: String, description: String) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
