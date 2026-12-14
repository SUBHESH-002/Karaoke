package com.desikaraoke.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.desikaraoke.app.ui.LyricsEditorUiState
import com.desikaraoke.app.ui.theme.StageColors
import com.desikaraoke.app.ui.theme.formatTimeMs
import com.desikaraoke.core.ai.LexiconSuggestion
import com.desikaraoke.core.ai.LrcCodec
import com.desikaraoke.core.common.KaraokeLanguage

@Composable
fun LyricsEditorScreen(
    state: LyricsEditorUiState,
    onBack: () -> Unit,
    onLanguageChange: (KaraokeLanguage) -> Unit,
    onUpdateLine: (Int, String) -> Unit,
    onShiftStart: (Int, Double) -> Unit,
    onAddLine: () -> Unit,
    onRemoveLine: (Int) -> Unit,
    onApplySuggestion: (LexiconSuggestion) -> Unit,
    onPasteAndAlign: (String) -> Unit,
    onStartTapSync: () -> Unit,
    onTapNextLine: () -> Unit,
    onStopTapSync: () -> Unit,
    onImportLrc: (String) -> Unit,
    onExportLrc: (android.net.Uri, Boolean) -> Unit,
    onExportTxt: (android.net.Uri) -> Unit,
    onSave: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var pasteText by remember { mutableStateOf("") }

    val importLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!content.isNullOrBlank()) onImportLrc(content)
        }
    }

    val exportEnhancedLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { onExportLrc(it, true) } }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { onExportTxt(it) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StageColors.Background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Lyrics Editor · ${state.song?.title ?: ""}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Button(
                onClick = onSave,
                colors = ButtonDefaults.buttonColors(containerColor = StageColors.MintTeal)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = StageColors.Background, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save", color = StageColors.Background)
            }
        }

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            KaraokeLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = lang == state.language,
                    onClick = { onLanguageChange(lang) },
                    label = { Text(lang.displayName) }
                )
            }
        }

        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Edit & Sync") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Paste Lyrics") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Tap-to-Sync") })
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AssistChip(onClick = onAddLine, label = { Text("+ Line") })
                            AssistChip(
                                onClick = { importLrcLauncher.launch(arrayOf("text/*", "*/*")) },
                                label = { Text("Import LRC") }
                            )
                            AssistChip(
                                onClick = { exportEnhancedLrcLauncher.launch("${state.song?.title ?: "lyrics"}.lrc") },
                                label = { Text("Export LRC") }
                            )
                            AssistChip(
                                onClick = { exportTxtLauncher.launch("${state.song?.title ?: "lyrics"}.txt") },
                                label = { Text("Export TXT") }
                            )
                        }
                    }

                    if (state.suggestions.isNotEmpty()) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = StageColors.SurfaceVariant)) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Bhojpuri Dialect Suggestions (tap to apply)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = StageColors.SaffronGold
                                    )
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        state.suggestions.forEach { sug ->
                                            AssistChip(
                                                onClick = { onApplySuggestion(sug) },
                                                label = { Text("${sug.originalWord} → ${sug.suggestedWord}") }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(state.lines, key = { idx, line -> "${line.id}_$idx" }) { idx, line ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${idx + 1} · [${LrcCodec.formatTimestamp(line.startSec)} → ${LrcCodec.formatTimestamp(line.endSec)}]",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StageColors.SaffronGold
                                    )
                                    Row {
                                        AssistChip(onClick = { onShiftStart(idx, -0.25) }, label = { Text("-0.25s") })
                                        Spacer(Modifier.width(4.dp))
                                        AssistChip(onClick = { onShiftStart(idx, 0.25) }, label = { Text("+0.25s") })
                                        IconButton(onClick = { onRemoveLine(idx) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = StageColors.TextSecondary)
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = line.text,
                                    onValueChange = { onUpdateLine(idx, it) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Paste Hindi, Bhojpuri, or Hinglish lyrics below (one line per verse) and automatically align them to the vocal track's singing regions.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StageColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        label = { Text("Paste song lyrics here") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                    Button(
                        onClick = {
                            if (pasteText.isNotBlank()) {
                                onPasteAndAlign(pasteText)
                                selectedTab = 0
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = StageColors.SaffronGold)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = StageColors.Background)
                        Spacer(Modifier.width(6.dp))
                        Text("Align Lyrics to Vocal Audio", color = StageColors.Background)
                    }
                }
            }

            2 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        "Tap-to-Sync Mode",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Playback Position: ${formatTimeMs(state.playback.positionMs)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = StageColors.SaffronGold
                    )

                    val currentLine = state.lines.getOrNull(state.tapSyncIndex)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = StageColors.Surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Line ${state.tapSyncIndex + 1} / ${state.lines.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = StageColors.TextSecondary
                            )
                            Text(
                                text = currentLine?.text ?: "All lines synced!",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!state.isTapSyncActive) {
                        Button(
                            onClick = onStartTapSync,
                            enabled = state.lines.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Start Playback & Tap Sync")
                        }
                    } else {
                        Button(
                            onClick = onTapNextLine,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = StageColors.MagentaStage)
                        ) {
                            Icon(Icons.Default.TouchApp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("TAP WHEN LINE STARTS", style = MaterialTheme.typography.titleMedium)
                        }
                        OutlinedButton(onClick = onStopTapSync, modifier = Modifier.fillMaxWidth()) {
                            Text("Stop Sync")
                        }
                    }
                }
            }
        }
    }
}
