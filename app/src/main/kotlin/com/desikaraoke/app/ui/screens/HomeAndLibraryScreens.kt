package com.desikaraoke.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.desikaraoke.app.ui.ImportUiState
import com.desikaraoke.app.ui.theme.StageColors
import com.desikaraoke.app.ui.theme.formatTimeMs
import com.desikaraoke.core.common.KaraokeLanguage
import com.desikaraoke.core.common.ProcessingStatus
import com.desikaraoke.core.database.SongEntity

@Composable
fun HomeScreen(
    songs: List<SongEntity>,
    importState: ImportUiState,
    selectedLanguage: KaraokeLanguage,
    onSelectLanguage: (KaraokeLanguage) -> Unit,
    onImportFile: (android.net.Uri, Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onPrepareSong: (SongEntity) -> Unit
) {
    var autoRunAi by remember { mutableStateOf(true) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { onImportFile(it, autoRunAi) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                StageColors.SurfaceVariant,
                                StageColors.Surface
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            tint = StageColors.SaffronGold,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "DesiKaraoke AI",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = StageColors.TextPrimary
                        )
                    }
                    Text(
                        text = "Your music. Your language. Your stage.\n100% offline Hindi & Bhojpuri karaoke studio.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StageColors.TextSecondary
                    )

                    Text(
                        text = "Target Lyrics Language",
                        style = MaterialTheme.typography.labelMedium,
                        color = StageColors.SaffronGold
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KaraokeLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = lang == selectedLanguage,
                                onClick = { onSelectLanguage(lang) },
                                label = { Text(lang.displayName) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                autoRunAi = true
                                mediaPicker.launch(arrayOf("audio/*", "video/*"))
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = StageColors.SaffronGold)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Import & AI Prep", color = StageColors.Background)
                        }

                        OutlinedButton(
                            onClick = {
                                autoRunAi = false
                                mediaPicker.launch(arrayOf("audio/*", "video/*"))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Import Only")
                        }
                    }

                    if (importState.isImporting) {
                        LinearProgressIndicator(
                            progress = { importState.importProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = StageColors.MintTeal
                        )
                        Text(
                            text = importState.statusMessage ?: "Importing...",
                            style = MaterialTheme.typography.bodySmall,
                            color = StageColors.MintTeal
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                QuickNavCard(
                    title = "My Library",
                    subtitle = "${songs.size} songs",
                    icon = Icons.Default.LibraryMusic,
                    onClick = onOpenLibrary,
                    modifier = Modifier.weight(1f)
                )
                QuickNavCard(
                    title = "Models & Lexicon",
                    subtitle = "MDX-Net · Whisper · Bhojpuri",
                    icon = Icons.Default.Settings,
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Text(
                text = "Recent Songs",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = StageColors.TextPrimary
            )
        }

        if (songs.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = StageColors.TextSecondary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            "No songs yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = StageColors.TextPrimary
                        )
                        Text(
                            "Pick any local MP3, WAV, M4A, MP4, or MKV file to extract audio, remove vocals, and sing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StageColors.TextSecondary
                        )
                    }
                }
            }
        } else {
            items(songs.take(6), key = { it.id }) { song ->
                SongCard(
                    song = song,
                    onPlay = { onOpenPlayer(song.id) },
                    onPrepare = { onPrepareSong(song) },
                    onEditLyrics = { onOpenEditor(song.id) },
                    onCancel = null,
                    onExport = null,
                    onDelete = null
                )
            }
        }
    }
}

@Composable
private fun QuickNavCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = StageColors.SaffronGold)
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StageColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun LibraryScreen(
    songs: List<SongEntity>,
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onPrepareSong: (SongEntity) -> Unit,
    onCancelPrep: (String) -> Unit,
    onDeleteSong: (String) -> Unit,
    onExportInstrumental: (SongEntity, android.net.Uri) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var pendingExportSong by remember { mutableStateOf<SongEntity?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val song = pendingExportSong
        if (uri != null && song != null) {
            onExportInstrumental(song, uri)
        }
        pendingExportSong = null
    }

    val filtered = remember(songs, query) {
        if (query.isBlank()) songs else songs.filter {
            it.title.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Song Library (${songs.size})",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search imported songs...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.id }) { song ->
                SongCard(
                    song = song,
                    onPlay = { onOpenPlayer(song.id) },
                    onPrepare = { onPrepareSong(song) },
                    onEditLyrics = { onOpenEditor(song.id) },
                    onCancel = { onCancelPrep(song.id) },
                    onExport = {
                        pendingExportSong = song
                        exportLauncher.launch("${song.title}_instrumental.wav")
                    },
                    onDelete = { onDeleteSong(song.id) }
                )
            }
        }
    }
}

@Composable
fun SongCard(
    song: SongEntity,
    onPlay: () -> Unit,
    onPrepare: () -> Unit,
    onEditLyrics: () -> Unit,
    onCancel: (() -> Unit)?,
    onExport: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val status = ProcessingStatus.fromString(song.processingStatus)
    val inProgress = status in setOf(
        ProcessingStatus.EXTRACTING_AUDIO,
        ProcessingStatus.SEPARATING,
        ProcessingStatus.TRANSCRIBING,
        ProcessingStatus.ALIGNING
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
        shape = RoundedCornerShape(18.dp),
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
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${song.fileType.uppercase()} · ${formatTimeMs(song.durationMs)} · ${KaraokeLanguage.fromCode(song.language).displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StageColors.TextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when (status) {
                        ProcessingStatus.KARAOKE_READY -> StageColors.MintTeal.copy(alpha = 0.18f)
                        ProcessingStatus.FAILED -> StageColors.ErrorRed.copy(alpha = 0.2f)
                        else -> StageColors.SaffronGold.copy(alpha = 0.18f)
                    }
                ) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (status) {
                            ProcessingStatus.KARAOKE_READY -> StageColors.MintTeal
                            ProcessingStatus.FAILED -> StageColors.ErrorRed
                            else -> StageColors.SaffronGold
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (inProgress) {
                LinearProgressIndicator(
                    progress = { song.processingProgress.coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = StageColors.MagentaStage
                )
            }

            if (!song.errorMessage.isNullOrBlank()) {
                Text(
                    text = song.errorMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = StageColors.ErrorRed
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPlay,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (status == ProcessingStatus.KARAOKE_READY) "Sing" else "Play")
                }

                if (inProgress && onCancel != null) {
                    AssistChip(
                        onClick = onCancel,
                        label = { Text("Cancel") },
                        leadingIcon = { Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                } else if (status != ProcessingStatus.KARAOKE_READY) {
                    AssistChip(
                        onClick = onPrepare,
                        label = { Text(if (status == ProcessingStatus.FAILED) "Retry AI" else "Run AI Prep") },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }

                AssistChip(
                    onClick = onEditLyrics,
                    label = { Text("Lyrics") },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )

                if (onExport != null && (song.instrumentalPath != null || song.extractedAudioPath != null)) {
                    AssistChip(
                        onClick = onExport,
                        label = { Text("Export WAV") },
                        leadingIcon = { Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }

                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StageColors.TextSecondary)
                    }
                }
            }
        }
    }
}
