package com.desikaraoke.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
    var showMixer by remember { mutableStateOf(false) }
    var pendingRecExport by remember { mutableStateOf<RecordingSessionEntity?>(null) }

    // Keep screen awake while singing on the StarMaker stage
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // StarMaker Top Header + Live Voice Score Pill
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
                            text = song?.title ?: playback.loadedTitle.ifBlank { "StarMaker Stage" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (playback.hasSeparateStems) "Instrumental Ready · Karaoke Mode" else "Single-Track Playback",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (playback.hasSeparateStems) StageColors.MintTeal else StageColors.TextSecondary
                        )
                    }
                }

                if (state.mic.isRecording) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (state.isVoiceRecognized) StageColors.MintTeal.copy(alpha = 0.25f) else StageColors.SurfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = null,
                                tint = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${state.singingScore} pts",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.TextPrimary
                            )
                        }
                    }
                } else {
                    IconButton(onClick = onOpenEditor) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Lyrics", tint = StageColors.SaffronGold)
                    }
                }
            }
        }

        // StarMaker Multi-Line Lyrics Stage (Previous + Word-Sweep Active + Upcoming)
        item {
            val activeBrush = Brush.verticalGradient(
                colors = if (state.isVoiceRecognized) {
                    listOf(Color(0xFF281948), Color(0xFF13262F))
                } else {
                    listOf(Color(0xFF1C1635), StageColors.Surface)
                }
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(activeBrush)
                    .padding(horizontal = 20.dp, vertical = 26.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    state.prevLine?.let { prev ->
                        Text(
                            text = prev.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = StageColors.MintTeal.copy(alpha = 0.55f),
                            textAlign = TextAlign.Center
                        )
                    }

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
                                    val sungColor = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.SaffronGold

                                    if (isCurrent) {
                                        val chars = word.text.length.coerceAtLeast(1)
                                        val litChars = (chars * active.wordProgress).roundToInt().coerceIn(0, chars)
                                        val annotated = buildAnnotatedString {
                                            withStyle(SpanStyle(color = sungColor, fontWeight = FontWeight.ExtraBold)) {
                                                append(word.text.substring(0, litChars))
                                            }
                                            withStyle(SpanStyle(color = StageColors.TextPrimary, fontWeight = FontWeight.Bold)) {
                                                append(word.text.substring(litChars))
                                            }
                                            append(" ")
                                        }
                                        Text(
                                            text = annotated,
                                            style = MaterialTheme.typography.headlineSmall
                                        )
                                    } else {
                                        Text(
                                            text = "${word.text} ",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSung) sungColor else StageColors.TextPrimary
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = activeLine.text,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.SaffronGold,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        Text(
                            text = if (state.lyricsDoc?.lines.isNullOrEmpty()) {
                                "No lyrics extracted yet.\nTap the Edit icon to paste or sync lyrics."
                            } else {
                                "♪ Instrumental ♪"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = StageColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    state.upcomingLines.forEachIndexed { idx, next ->
                        Text(
                            text = next.text,
                            style = if (idx == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            color = StageColors.TextSecondary.copy(alpha = if (idx == 0) 0.9f else 0.55f),
                            textAlign = TextAlign.Center
                        )
                    }

                    if (state.mic.isRecording) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (state.isVoiceRecognized) "Voice recognized — keep singing!" else "Listening to microphone...",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.TextSecondary
                            )
                            LinearProgressIndicator(
                                progress = { state.mic.micLevel },
                                modifier = Modifier.fillMaxWidth(),
                                color = if (state.isVoiceRecognized) StageColors.MintTeal else StageColors.MagentaStage
                            )
                        }
                    }
                }
            }
        }

        // StarMaker Transport & Action Dock
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { onSeek((playback.positionMs - 5000L).coerceAtLeast(0L)) }) {
                            Icon(Icons.Default.Replay5, contentDescription = "Back 5s", modifier = Modifier.size(30.dp))
                        }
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
                        IconButton(onClick = { onSeek(playback.positionMs + 5000L) }) {
                            Icon(Icons.Default.Forward5, contentDescription = "Forward 5s", modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = { showMixer = !showMixer }) {
                            Icon(
                                Icons.Default.Tune,
                                contentDescription = "Mixer",
                                tint = if (showMixer) StageColors.MintTeal else StageColors.TextPrimary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (playback.hasSeparateStems) {
                            AssistChip(
                                onClick = { onOriginalVocalEnabled(!playback.originalVocalEnabled) },
                                label = {
                                    Text(if (playback.originalVocalEnabled) "Original Vocal: ON" else "Solo Instrumental")
                                }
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
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (state.mic.isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    state.isMixingRecording -> "Saving Mix..."
                                    state.mic.isRecording -> "Stop (${formatTimeMs(state.mic.elapsedMs)})"
                                    else -> "Sing with Mic"
                                }
                            )
                        }
                    }
                }
            }
        }

        // Collapsible Audio & Mic Studio Mixer
        item {
            AnimatedVisibility(visible = showMixer) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                    shape = RoundedCornerShape(18.dp)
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
                            Text("Studio Mixer & Key", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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

                        Text("Instrumental Volume: ${(playback.instrumentalVolume * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = playback.instrumentalVolume, onValueChange = onInstrumentalVolume, valueRange = 0f..1f)

                        if (playback.hasSeparateStems && playback.originalVocalEnabled) {
                            Text("Guide Vocal Blend: ${(playback.originalVocalVolume * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                            Slider(value = playback.originalVocalVolume, onValueChange = onOriginalVocalVolume, valueRange = 0f..1f)
                        }

                        Text("Mic Gain: ${(state.mic.micGain * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(value = state.mic.micGain, onValueChange = onMicGain, valueRange = 0.2f..2.0f)

                        Text("Key / Pitch: ${playback.pitchSemitones.roundToInt()} semitones", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = playback.pitchSemitones,
                            onValueChange = { onPitchSemitones(it.roundToInt().toFloat()) },
                            valueRange = -6f..6f,
                            steps = 11
                        )

                        Text("Tempo: ${String.format("%.2fx", playback.speed)}", style = MaterialTheme.typography.bodySmall)
                        Slider(value = playback.speed, onValueChange = onSpeed, valueRange = 0.75f..1.25f)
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
