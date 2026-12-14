package com.desikaraoke.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.desikaraoke.app.ui.PlayerUiState
import com.desikaraoke.app.ui.theme.StageColors
import com.desikaraoke.app.ui.theme.formatTimeMs
import com.desikaraoke.core.database.RecordingSessionEntity
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    onBack: () -> Unit,
    onOpenEditor: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onInstrumentalVolume: (Float) -> Unit,
    onOriginalVocalEnabled: (Boolean) -> Unit,
    onOriginalVocalVolume: (Float) -> Unit,
    onPitchSemitones: (Float) -> Unit,
    onSpeed: (Float) -> Unit,
    onMicMonitoring: (Boolean) -> Unit,
    onMicGain: (Float) -> Unit,
    onToggleRecording: () -> Unit,
    onPlayRecording: (RecordingSessionEntity) -> Unit,
    onExportRecording: (RecordingSessionEntity, android.net.Uri) -> Unit
) {
    val context = LocalContext.current
    var pendingRecExport by remember { mutableStateOf<RecordingSessionEntity?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleRecording()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val rec = pendingRecExport
        if (uri != null && rec != null) {
            onExportRecording(rec, uri)
        }
        pendingRecExport = null
    }

    val song = state.song
    val playback = state.playback
    val active = state.activePosition

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text(
                            text = song?.title ?: playback.loadedTitle.ifBlank { "Karaoke Stage" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (playback.hasSeparateStems) "Dual-Stem Karaoke Mode" else "Single-Track Mode",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (playback.hasSeparateStems) StageColors.MintTeal else StageColors.TextSecondary
                        )
                    }
                }
                AssistChip(
                    onClick = onOpenEditor,
                    label = { Text("Edit Lyrics") },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }

        // Synchronized Karaoke Stage Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF1B1633), StageColors.Surface)
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 28.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    val activeLine = active.line
                    if (activeLine != null) {
                        if (activeLine.words.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.Center,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                activeLine.words.forEachIndexed { idx, word ->
                                    val isSung = idx < active.wordIndex
                                    val isCurrent = idx == active.wordIndex
                                    val color = when {
                                        isCurrent -> StageColors.SaffronGold
                                        isSung -> StageColors.MintTeal
                                        else -> StageColors.TextPrimary
                                    }
                                    Text(
                                        text = "${word.text} ",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        color = color
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = activeLine.text,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = StageColors.SaffronGold,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Text(
                            text = if (state.lyricsDoc?.lines.isNullOrEmpty()) {
                                "No lyrics loaded yet.\nTap 'Edit Lyrics' to paste or align."
                            } else {
                                "♪ Instrumental ♪"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = StageColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    active.nextLine?.let { next ->
                        Text(
                            text = "Next: ${next.text}",
                            style = MaterialTheme.typography.bodyLarge,
                            color = StageColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Transport & Seek Bar
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val dur = playback.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = playback.positionMs.toFloat().coerceIn(0f, dur.toFloat()),
                        onValueChange = { onSeek(it.toLong()) },
                        valueRange = 0f..dur.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = StageColors.SaffronGold,
                            activeTrackColor = StageColors.SaffronGold
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatTimeMs(playback.positionMs), style = MaterialTheme.typography.bodySmall)
                        Text(formatTimeMs(playback.durationMs), style = MaterialTheme.typography.bodySmall)
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { onSeek((playback.positionMs - 5000L).coerceAtLeast(0L)) }) {
                            Icon(Icons.Default.Replay5, contentDescription = "Back 5s", modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.width(16.dp))
                        Surface(
                            shape = CircleShape,
                            color = StageColors.SaffronGold,
                            modifier = Modifier.size(60.dp)
                        ) {
                            IconButton(onClick = onTogglePlayPause) {
                                Icon(
                                    imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = StageColors.Background,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        IconButton(onClick = { onSeek(playback.positionMs + 5000L) }) {
                            Icon(Icons.Default.Forward5, contentDescription = "Forward 5s", modifier = Modifier.size(32.dp))
                        }
                    }
                }
            }
        }

        // Stem Mix, Pitch & Speed Controls
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Audio & Key Controls", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    Text("Instrumental Volume: ${(playback.instrumentalVolume * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = playback.instrumentalVolume,
                        onValueChange = onInstrumentalVolume,
                        valueRange = 0f..1f
                    )

                    if (playback.hasSeparateStems) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Guide / Original Vocals", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = playback.originalVocalEnabled,
                                onCheckedChange = onOriginalVocalEnabled
                            )
                        }
                        if (playback.originalVocalEnabled) {
                            Slider(
                                value = playback.originalVocalVolume,
                                onValueChange = onOriginalVocalVolume,
                                valueRange = 0f..1f
                            )
                        }
                    }

                    Text("Key / Pitch: ${playback.pitchSemitones.roundToInt()} semitones", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = playback.pitchSemitones,
                        onValueChange = { onPitchSemitones(it.roundToInt().toFloat()) },
                        valueRange = -6f..6f,
                        steps = 11
                    )

                    Text("Tempo: ${String.format("%.2fx", playback.speed)}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = playback.speed,
                        onValueChange = onSpeed,
                        valueRange = 0.75f..1.25f
                    )
                }
            }
        }

        // Microphone Studio & Recording
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Mic, contentDescription = null, tint = StageColors.MagentaStage)
                            Spacer(Modifier.width(8.dp))
                            Text("Live Microphone & Recording", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Icon(
                            Icons.Default.Headphones,
                            contentDescription = null,
                            tint = if (state.mic.headphonesConnected) StageColors.MintTeal else StageColors.TextSecondary
                        )
                    }

                    if (state.mic.feedbackWarning) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(StageColors.ErrorRed.copy(alpha = 0.16f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = StageColors.ErrorRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Connect wired headphones for live monitoring to prevent speaker feedback.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StageColors.ErrorRed
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Headphone Live Monitor", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.mic.monitoringEnabled,
                            onCheckedChange = onMicMonitoring
                        )
                    }

                    Text("Mic Gain: ${(state.mic.micGain * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = state.mic.micGain,
                        onValueChange = onMicGain,
                        valueRange = 0.2f..2.0f
                    )

                    if (state.mic.isRecording) {
                        Text("Mic Input Level", style = MaterialTheme.typography.labelSmall)
                        LinearProgressIndicator(
                            progress = { state.mic.micLevel },
                            modifier = Modifier.fillMaxWidth(),
                            color = StageColors.MagentaStage
                        )
                    }

                    Button(
                        onClick = {
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                onToggleRecording()
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = !state.isMixingRecording,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.mic.isRecording) StageColors.ErrorRed else StageColors.MagentaStage
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            if (state.mic.isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                state.isMixingRecording -> "Mixing Performance WAV..."
                                state.mic.isRecording -> "Stop & Save Mix (${formatTimeMs(state.mic.elapsedMs)})"
                                else -> "Sing & Record Performance"
                            }
                        )
                    }
                }
            }
        }

        if (state.recordings.isNotEmpty()) {
            item {
                Text("Saved Recordings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(state.recordings, key = { it.id }) { rec ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.title, style = MaterialTheme.typography.titleSmall)
                            Text(formatTimeMs(rec.durationMs), style = MaterialTheme.typography.bodySmall, color = StageColors.TextSecondary)
                        }
                        IconButton(onClick = { onPlayRecording(rec) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play recording", tint = StageColors.SaffronGold)
                        }
                        IconButton(onClick = {
                            pendingRecExport = rec
                            exportLauncher.launch("${rec.title}.wav")
                        }) {
                            Icon(Icons.Default.Download, contentDescription = "Export recording", tint = StageColors.MintTeal)
                        }
                    }
                }
            }
        }
    }
}
