package com.desikaraoke.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.desikaraoke.app.ui.screens.HomeScreen
import com.desikaraoke.app.ui.screens.LibraryScreen
import com.desikaraoke.app.ui.screens.LyricsEditorScreen
import com.desikaraoke.app.ui.screens.PlayerScreen
import com.desikaraoke.app.ui.screens.SettingsScreen
import com.desikaraoke.app.ui.theme.DesiKaraokeTheme
import com.desikaraoke.app.ui.theme.StageColors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DesiKaraokeTheme {
                DesiKaraokeRoot()
            }
        }
    }
}

private object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PLAYER = "player/{songId}"
    const val EDITOR = "editor/{songId}"

    fun player(songId: String) = "player/$songId"
    fun editor(songId: String) = "editor/$songId"
}

@Composable
fun DesiKaraokeRoot() {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val libraryVm: LibraryViewModel = hiltViewModel()
    val songs by libraryVm.songs.collectAsState()
    val importState by libraryVm.importState.collectAsState()
    val selectedLang by libraryVm.selectedLanguage.collectAsState()

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    LaunchedEffect(importState.statusMessage, importState.errorMessage) {
        val msg = importState.errorMessage ?: importState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            libraryVm.clearImportMessage()
        }
    }

    val showBottomBar = currentRoute in setOf(Routes.HOME, Routes.LIBRARY, Routes.SETTINGS)

    Scaffold(
        containerColor = StageColors.Background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = StageColors.Surface) {
                    NavigationBarItem(
                        selected = currentRoute == Routes.HOME,
                        onClick = { navController.navigate(Routes.HOME) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.LIBRARY,
                        onClick = { navController.navigate(Routes.LIBRARY) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.LibraryMusic, contentDescription = "Library") },
                        label = { Text("Library") }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Models") },
                        label = { Text("Models") }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding)
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    songs = songs,
                    importState = importState,
                    selectedLanguage = selectedLang,
                    onSelectLanguage = libraryVm::setLanguage,
                    onImportFile = libraryVm::importMedia,
                    onOpenLibrary = { navController.navigate(Routes.LIBRARY) },
                    onOpenPlayer = { id -> navController.navigate(Routes.player(id)) },
                    onOpenEditor = { id -> navController.navigate(Routes.editor(id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onPrepareSong = { song -> libraryVm.prepareSong(song) }
                )
            }

            composable(Routes.LIBRARY) {
                LibraryScreen(
                    songs = songs,
                    onOpenPlayer = { id -> navController.navigate(Routes.player(id)) },
                    onOpenEditor = { id -> navController.navigate(Routes.editor(id)) },
                    onPrepareSong = { song -> libraryVm.prepareSong(song) },
                    onCancelPrep = libraryVm::cancelPreparation,
                    onDeleteSong = libraryVm::deleteSong,
                    onExportInstrumental = { song, uri ->
                        libraryVm.exportInstrumental(song, uri) { ok ->
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (ok) "Exported WAV successfully" else "Export failed"
                                )
                            }
                        }
                    }
                )
            }

            composable(Routes.SETTINGS) {
                val settingsVm: SettingsViewModel = hiltViewModel()
                val settingsState by settingsVm.uiState.collectAsState()

                LaunchedEffect(settingsState.message) {
                    settingsState.message?.let {
                        snackbarHostState.showSnackbar(it)
                        settingsVm.clearMessage()
                    }
                }

                SettingsScreen(
                    state = settingsState,
                    onDownloadModel = settingsVm::downloadModel,
                    onDeleteModel = settingsVm::deleteModel,
                    onSelectWhisperModel = settingsVm::selectWhisperModel,
                    onAddVocabWord = settingsVm::addVocabularyWord,
                    onRemoveVocabWord = settingsVm::removeVocabularyWord
                )
            }

            composable(
                route = Routes.PLAYER,
                arguments = listOf(navArgument("songId") { type = NavType.StringType })
            ) { entry ->
                val songId = entry.arguments?.getString("songId") ?: return@composable
                val playerVm: PlayerViewModel = hiltViewModel()
                val playerState by playerVm.uiState.collectAsState()

                LaunchedEffect(songId) {
                    playerVm.loadSong(songId)
                }

                LaunchedEffect(playerState.lastRecordingMessage) {
                    playerState.lastRecordingMessage?.let {
                        snackbarHostState.showSnackbar(it)
                        playerVm.clearMessage()
                    }
                }

                PlayerScreen(
                    state = playerState,
                    onBack = { navController.popBackStack() },
                    onOpenEditor = { navController.navigate(Routes.editor(songId)) },
                    onTogglePlayPause = playerVm::togglePlayPause,
                    onSeek = playerVm::seekTo,
                    onInstrumentalVolume = playerVm::setInstrumentalVolume,
                    onOriginalVocalEnabled = playerVm::setOriginalVocalEnabled,
                    onOriginalVocalVolume = playerVm::setOriginalVocalVolume,
                    onPitchSemitones = playerVm::setPitchSemitones,
                    onSpeed = playerVm::setSpeed,
                    onMicMonitoring = playerVm::setMicMonitoring,
                    onMicGain = playerVm::setMicGain,
                    onToggleRecording = playerVm::toggleRecording,
                    onPlayRecording = playerVm::playRecording,
                    onExportRecording = { rec, uri ->
                        playerVm.exportRecording(rec, uri) { ok ->
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (ok) "Exported recording" else "Export failed"
                                )
                            }
                        }
                    }
                )
            }

            composable(
                route = Routes.EDITOR,
                arguments = listOf(navArgument("songId") { type = NavType.StringType })
            ) { entry ->
                val songId = entry.arguments?.getString("songId") ?: return@composable
                val editorVm: LyricsEditorViewModel = hiltViewModel()
                val editorState by editorVm.uiState.collectAsState()

                LaunchedEffect(songId) {
                    editorVm.load(songId)
                }

                LaunchedEffect(editorState.statusMessage) {
                    editorState.statusMessage?.let {
                        snackbarHostState.showSnackbar(it)
                        editorVm.clearMessage()
                    }
                }

                LyricsEditorScreen(
                    state = editorState,
                    onBack = { navController.popBackStack() },
                    onLanguageChange = editorVm::setLanguage,
                    onUpdateLine = editorVm::updateLineText,
                    onShiftStart = editorVm::shiftLineStart,
                    onAddLine = { editorVm.addLine() },
                    onRemoveLine = editorVm::removeLine,
                    onApplySuggestion = editorVm::applySuggestion,
                    onPasteAndAlign = editorVm::pasteAndAutoAlign,
                    onStartTapSync = editorVm::startTapSync,
                    onTapNextLine = editorVm::tapSyncNextLine,
                    onStopTapSync = editorVm::stopTapSync,
                    onImportLrc = editorVm::importLrcContent,
                    onExportLrc = { uri, enhanced ->
                        editorVm.exportLrc(uri, enhanced) { ok ->
                            scope.launch {
                                snackbarHostState.showSnackbar(if (ok) "Exported LRC" else "Export failed")
                            }
                        }
                    },
                    onExportTxt = { uri ->
                        editorVm.exportTxt(uri) { ok ->
                            scope.launch {
                                snackbarHostState.showSnackbar(if (ok) "Exported TXT" else "Export failed")
                            }
                        }
                    },
                    onSave = editorVm::save
                )
            }
        }
    }
}
