package com.desikaraoke.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import com.desikaraoke.core.media.DeviceAudioTrack
import com.desikaraoke.core.media.DeviceMusicScanner

@Composable
fun HomeScreen(
    deviceTracks: List<DeviceAudioTrack>,
    preparedSongs: List<SongEntity>,
    hasAudioPermission: Boolean,
    isScanningDevice: Boolean,
    importState: ImportUiState,
    selectedLanguage: KaraokeLanguage,
    onSelectLanguage: (KaraokeLanguage) -> Unit,
    onPermissionGranted: () -> Unit,
    onRefreshDeviceMusic: () -> Unit,
    onKaraokeDeviceTrack: (DeviceAudioTrack) -> Unit,
    onImportFile: (android.net.Uri) -> Unit,
    onOpenPrepare: (String) -> Unit,
    onOpenPlayer: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onPermissionGranted()
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(onImportFile)
    }

    val preparedByUri = remember(preparedSongs) {
        preparedSongs.associateBy { it.originalUri }
    }

    val filteredTracks = remember(deviceTracks, query) {
        if (query.isBlank()) deviceTracks else deviceTracks.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(StageColors.SurfaceVariant, StageColors.Surface)
                        )
                    )
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = null,
                                tint = StageColors.SaffronGold,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "DesiKaraoke Stage",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { mediaPicker.launch(arrayOf("audio/*", "video/*")) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import MP4/File", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Text(
                        text = "Tap Karaoke on any song on your phone to remove vocals & extract timestamped lyrics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StageColors.TextSecondary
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

                    if (importState.isImporting) {
                        LinearProgressIndicator(
                            progress = { importState.importProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = StageColors.MintTeal
                        )
                        Text(
                            text = importState.statusMessage ?: "Loading...",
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Device Music (${deviceTracks.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (hasAudioPermission) {
                    IconButton(onClick = onRefreshDeviceMusic) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan device music")
                    }
                }
            }
        }

        if (!hasAudioPermission) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = StageColors.SaffronGold,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            "Allow Music Library Access",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Grant audio access to automatically display every song stored on your phone with a one-tap Karaoke button.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StageColors.TextSecondary
                        )
                        Button(
                            onClick = { audioPermLauncher.launch(DeviceMusicScanner.requiredAudioPermission()) },
                            colors = ButtonDefaults.buttonColors(containerColor = StageColors.SaffronGold)
                        ) {
                            Text("Show My Device Songs", color = StageColors.Background)
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search songs on your phone...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (isScanningDevice) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = StageColors.SaffronGold)
                }
            } else if (filteredTracks.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = StageColors.TextSecondary)
                            Text("No local audio files found", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Use 'Import MP4/File' above to pick any MP3, M4A, WAV, or MP4.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StageColors.TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(filteredTracks, key = { it.mediaStoreId }) { track ->
                    val existing = preparedByUri[track.contentUri.toString()]
                    val status = existing?.let { ProcessingStatus.fromString(it.processingStatus) }
                    val isReady = status == ProcessingStatus.KARAOKE_READY
                    val isWorking = status in setOf(
                        ProcessingStatus.EXTRACTING_AUDIO,
                        ProcessingStatus.SEPARATING,
                        ProcessingStatus.TRANSCRIBING,
                        ProcessingStatus.ALIGNING
                    )

                    Card(
                        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StageColors.SurfaceVariant,
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = if (isReady) StageColors.MintTeal else StageColors.SaffronGold
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} · ${formatTimeMs(track.durationMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StageColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (existing != null) {
                                    Text(
                                        text = existing.stageMessage ?: status?.label.orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isReady) StageColors.MintTeal else StageColors.SaffronGold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    when {
                                        isReady && existing != null -> onOpenPlayer(existing.id)
                                        isWorking && existing != null -> onOpenPrepare(existing.id)
                                        else -> onKaraokeDeviceTrack(track)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isReady) StageColors.MintTeal else StageColors.MagentaStage
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isReady) Icons.Default.Mic else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = if (isReady) StageColors.Background else StageColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = when {
                                        isReady -> "Sing"
                                        isWorking -> "Progress"
                                        else -> "Karaoke"
                                    },
                                    color = if (isReady) StageColors.Background else StageColors.TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    songs: List<SongEntity>,
    onOpenPlayer: (String) -> Unit,
    onOpenPrepare: (String) -> Unit,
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
            text = "My Karaoke Songs (${songs.size})",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search prepared karaoke songs...") },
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
                    onPrepare = {
                        onPrepareSong(song)
                        onOpenPrepare(song.id)
                    },
                    onViewProgress = { onOpenPrepare(song.id) },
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
    onViewProgress: () -> Unit,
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
                Text(
                    text = song.stageMessage ?: "Preparing...",
                    style = MaterialTheme.typography.bodySmall,
                    color = StageColors.SaffronGold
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

                if (inProgress) {
                    AssistChip(onClick = onViewProgress, label = { Text("Progress") })
                    if (onCancel != null) {
                        AssistChip(
                            onClick = onCancel,
                            label = { Text("Cancel") },
                            leadingIcon = { Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                } else if (status != ProcessingStatus.KARAOKE_READY) {
                    AssistChip(
                        onClick = onPrepare,
                        label = { Text(if (status == ProcessingStatus.FAILED) "Retry Karaoke" else "Karaoke AI") },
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
