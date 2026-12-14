package com.desikaraoke.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.desikaraoke.app.ui.SettingsUiState
import com.desikaraoke.app.ui.theme.StageColors
import com.desikaraoke.core.ai.CatalogModelSpec
import com.desikaraoke.core.ai.SeparationBackend
import com.desikaraoke.core.ai.SttBackend

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onSetSeparationBackend: (SeparationBackend) -> Unit,
    onSetSttBackend: (SttBackend) -> Unit,
    onSetAutoDownload: (Boolean) -> Unit,
    onSaveApiKeys: (String, String, String) -> Unit,
    onDownloadModel: (CatalogModelSpec) -> Unit,
    onDeleteModel: (CatalogModelSpec) -> Unit,
    onSelectWhisperModel: (CatalogModelSpec) -> Unit,
    onAddVocabWord: (String) -> Unit,
    onRemoveVocabWord: (String) -> Unit
) {
    var newWord by remember { mutableStateOf("") }
    var groqKey by remember { mutableStateOf("") }
    var openAiKey by remember { mutableStateOf("") }
    var geminiKey by remember { mutableStateOf("") }

    LaunchedEffect(state.aiConfig) {
        state.aiConfig?.let {
            groqKey = it.groqApiKey
            openAiKey = it.openAiApiKey
            geminiKey = it.geminiApiKey
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "AI Engines, API Keys & Lexicon",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        state.hardwareProfile?.let { profile ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.SurfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "Device RAM Profile: ${profile.totalRamMb} MB",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StageColors.SaffronGold
                        )
                        Text(
                            "Local AI runs via chunked streaming (< 2 GB RAM).\nRecommended: ${profile.recommendedSeparationId} + ${profile.recommendedTranscriptionId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = StageColors.TextSecondary
                        )
                    }
                }
            }
        }

        // Engine & API Key Mode Card
        state.aiConfig?.let { cfg ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = StageColors.SaffronGold)
                            Spacer(Modifier.width(8.dp))
                            Text("Vocal Separation & STT Engine", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }

                        Text("Vocal Separation", style = MaterialTheme.typography.labelMedium, color = StageColors.SaffronGold)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SeparationBackend.entries.forEach { b ->
                                FilterChip(
                                    selected = cfg.separationBackend == b,
                                    onClick = { onSetSeparationBackend(b) },
                                    label = { Text(b.label) }
                                )
                            }
                        }

                        Text("Lyrics Speech-to-Text", style = MaterialTheme.typography.labelMedium, color = StageColors.MagentaStage)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SttBackend.entries.forEach { b ->
                                FilterChip(
                                    selected = cfg.sttBackend == b,
                                    onClick = { onSetSttBackend(b) },
                                    label = { Text(b.label) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-download local AI models on Karaoke tap", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Switch(checked = cfg.autoDownloadOnKaraoke, onCheckedChange = onSetAutoDownload)
                        }

                        if (cfg.sttBackend != SttBackend.ON_DEVICE_WHISPER) {
                            OutlinedTextField(
                                value = groqKey,
                                onValueChange = { groqKey = it },
                                label = { Text("Groq API Key (whisper-large-v3)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = openAiKey,
                                onValueChange = { openAiKey = it },
                                label = { Text("OpenAI API Key (whisper-1)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = geminiKey,
                                onValueChange = { geminiKey = it },
                                label = { Text("Gemini API Key (gemini-2.5-flash)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onSaveApiKeys(groqKey, openAiKey, geminiKey) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Save, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Save API Keys Locally")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("On-Device Offline AI Models", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        items(state.specs, key = { it.id }) { spec ->
            val downloaded = spec.id in state.downloadedIds
            val progress = state.downloadProgress[spec.id]
            val sizeMb = spec.sizeBytes / (1024L * 1024L)

            Card(
                colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(spec.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${spec.category.uppercase()} · ~${sizeMb} MB · Min RAM ${spec.minRamMb / 1024} GB",
                                style = MaterialTheme.typography.bodySmall,
                                color = StageColors.TextSecondary
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (downloaded) StageColors.MintTeal.copy(alpha = 0.2f) else StageColors.SurfaceVariant
                        ) {
                            Text(
                                text = if (downloaded) "Installed" else "Not Downloaded",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (downloaded) StageColors.MintTeal else StageColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(spec.description, style = MaterialTheme.typography.bodySmall, color = StageColors.TextSecondary)
                    Text("License: ${spec.license}", style = MaterialTheme.typography.labelSmall, color = StageColors.TextSecondary)

                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = StageColors.SaffronGold
                        )
                    } else if (downloaded) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (spec.category == "transcription") {
                                val isActive = spec.id == state.selectedWhisperModelId
                                if (isActive) {
                                    AssistChip(onClick = {}, label = { Text("Active ASR") })
                                } else {
                                    Button(onClick = { onSelectWhisperModel(spec) }) {
                                        Text("Use Active")
                                    }
                                }
                            }
                            OutlinedButton(onClick = { onDeleteModel(spec) }) {
                                Icon(Icons.Default.Delete, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Remove")
                            }
                        }
                    } else {
                        Button(onClick = { onDownloadModel(spec) }) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Download (~${sizeMb} MB)")
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Bhojpuri & Regional Vocabulary Aid",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Used as Whisper prompt seeds and non-destructive correction suggestions in the Lyrics Editor.",
                style = MaterialTheme.typography.bodySmall,
                color = StageColors.TextSecondary
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newWord,
                    onValueChange = { newWord = it },
                    placeholder = { Text("Add Bhojpuri word (e.g. सजनवा)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    onAddVocabWord(newWord)
                    newWord = ""
                }) {
                    Icon(Icons.Default.Add, contentDescription = "Add")
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.vocabulary.vocabulary.forEach { word ->
                    AssistChip(
                        onClick = { onRemoveVocabWord(word) },
                        label = { Text(word) },
                        trailingIcon = {
                            Icon(Icons.Default.Close, contentDescription = "Remove", modifier = Modifier.padding(start = 2.dp))
                        }
                    )
                }
            }
        }
    }
}
