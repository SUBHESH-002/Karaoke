package com.desikaraoke.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.desikaraoke.app.ui.theme.StageColors
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.ProcessingStatus
import com.desikaraoke.core.database.SongEntity
import kotlin.math.roundToInt

@Composable
fun PrepareKaraokeScreen(
    song: SongEntity?,
    onBack: () -> Unit,
    onStartSinging: () -> Unit,
    onEditLyrics: () -> Unit,
    onRetry: (SongEntity) -> Unit,
    onCancel: (String) -> Unit
) {
    val status = ProcessingStatus.fromString(song?.processingStatus)
    val isReady = status == ProcessingStatus.KARAOKE_READY
    val isFailed = status == ProcessingStatus.FAILED || status == ProcessingStatus.CANCELLED
    val sepPct = ((song?.separationProgress ?: 0f).coerceIn(0f, 1f) * 100).roundToInt()
    val transPct = ((song?.transcriptionProgress ?: 0f).coerceIn(0f, 1f) * 100).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Column {
                Text(
                    text = "Preparing Karaoke Stage",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = song?.title ?: "Loading track...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StageColors.SaffronGold
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = StageColors.SurfaceVariant),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Language: ${KaraokeLanguage.fromCode(song?.language).displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = StageColors.MintTeal
                )
                Text(
                    text = song?.stageMessage ?: status.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StageColors.TextPrimary
                )
                if (!song?.errorMessage.isNullOrBlank()) {
                    Text(
                        text = song?.errorMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = StageColors.ErrorRed
                    )
                }
            }
        }

        // Step 1 Progress Bar: Vocal & Instrumental Separation
        StageProgressCard(
            stepNumber = "1",
            title = "Vocal & Instrumental Separation",
            subtitle = "Removes vocals to create your singing instrumental track",
            progress = song?.separationProgress ?: 0f,
            percentText = "$sepPct%",
            icon = Icons.Default.GraphicEq,
            accentColor = StageColors.SaffronGold
        )

        // Step 2 Progress Bar: Speech-to-Text Lyrics Extraction
        StageProgressCard(
            stepNumber = "2",
            title = "Lyrics Extraction (Speech-to-Text)",
            subtitle = "Generates timestamped lyrics from vocals",
            progress = song?.transcriptionProgress ?: 0f,
            percentText = "$transPct%",
            icon = Icons.Default.Subtitles,
            accentColor = StageColors.MagentaStage
        )

        Spacer(Modifier.weight(1f))

        if (isReady) {
            Button(
                onClick = onStartSinging,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StageColors.MintTeal)
            ) {
                Icon(Icons.Default.Mic, contentDescription = null, tint = StageColors.Background)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Start Singing (StarMaker Stage)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StageColors.Background
                )
            }
            OutlinedButton(
                onClick = onEditLyrics,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Edit, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Review / Edit Lyrics First")
            }
        } else if (isFailed && song != null) {
            Button(
                onClick = { onRetry(song) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = StageColors.SaffronGold)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = StageColors.Background)
                Spacer(Modifier.width(8.dp))
                Text("Retry Karaoke Preparation", color = StageColors.Background)
            }
        } else if (song != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onCancel(song.id) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                OutlinedButton(
                    onClick = onStartSinging,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play Original")
                }
            }
        }
    }
}

@Composable
private fun StageProgressCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    progress: Float,
    percentText: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accentColor: androidx.compose.ui.graphics.Color
) {
    val clamped = progress.coerceIn(0f, 1f)
    val done = clamped >= 0.99f

    Card(
        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (done) Icons.Default.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (done) StageColors.MintTeal else accentColor,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Step $stepNumber · $title",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = StageColors.TextSecondary
                        )
                    }
                }
                Text(
                    text = percentText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (done) StageColors.MintTeal else accentColor
                )
            }
            LinearProgressIndicator(
                progress = { clamped },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = if (done) StageColors.MintTeal else accentColor,
                trackColor = StageColors.SurfaceVariant
            )
        }
    }
}
