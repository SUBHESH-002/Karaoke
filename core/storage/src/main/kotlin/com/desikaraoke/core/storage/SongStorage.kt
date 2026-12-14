package com.desikaraoke.core.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.desikaraoke.core.common.KaraokeLyricsDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SongStorage(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    val songsRoot: File
        get() = File(context.filesDir, "songs").apply { mkdirs() }

    val recordingsRoot: File
        get() = File(context.filesDir, "recordings").apply { mkdirs() }

    val lexiconDir: File
        get() = File(context.filesDir, "lexicon").apply { mkdirs() }

    fun songDir(songId: String): File = File(songsRoot, songId).apply { mkdirs() }

    fun originalFile(songId: String, extension: String): File {
        val cleanExt = extension.lowercase().trimStart('.').ifBlank { "bin" }
        return File(songDir(songId), "original.$cleanExt")
    }

    fun extractedWavFile(songId: String): File = File(songDir(songId), "extracted.wav")

    fun vocalsWavFile(songId: String): File = File(songDir(songId), "vocals.wav")

    fun instrumentalWavFile(songId: String): File = File(songDir(songId), "instrumental.wav")

    fun karaokeJsonFile(songId: String): File = File(songDir(songId), "karaoke.json")

    fun lyricsLrcFile(songId: String): File = File(songDir(songId), "lyrics.lrc")

    fun recordingsDir(songId: String): File = File(recordingsRoot, songId).apply { mkdirs() }

    fun newRecordingFile(songId: String): File {
        val ts = System.currentTimeMillis()
        return File(recordingsDir(songId), "performance_$ts.wav")
    }

    fun bhojpuriVocabularyFile(): File = File(lexiconDir, "bhojpuri_vocab.json")

    suspend fun copyUriToSongOriginal(
        songId: String,
        sourceUri: Uri,
        fallbackExtension: String,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(sourceUri)
        val ext = displayName?.substringAfterLast('.', "")
            ?.takeIf { it.isNotBlank() && it.length <= 6 }
            ?: fallbackExtension
        val dest = originalFile(songId, ext)
        val totalBytes = resolveFileSize(sourceUri)

        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            dest.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    if (totalBytes > 0) {
                        onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        } ?: error("Unable to open selected file URI: $sourceUri")

        onProgress(1f)
        dest
    }

    fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull() ?: uri.lastPathSegment
    }

    fun resolveFileSize(uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0) cursor.getLong(idx) else -1L
                    } else -1L
                } ?: -1L
        }.getOrDefault(-1L)
    }

    suspend fun saveKaraokeDocument(document: KaraokeLyricsDocument): File = withContext(Dispatchers.IO) {
        val file = karaokeJsonFile(document.songId)
        file.writeText(json.encodeToString(document), Charsets.UTF_8)
        file
    }

    suspend fun loadKaraokeDocument(songId: String): KaraokeLyricsDocument? = withContext(Dispatchers.IO) {
        val file = karaokeJsonFile(songId)
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<KaraokeLyricsDocument>(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    suspend fun exportFileToUri(sourceFile: File, destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (!sourceFile.exists()) return@withContext false
        runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

    suspend fun exportTextToUri(content: String, destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

    suspend fun deleteSongFiles(songId: String) = withContext(Dispatchers.IO) {
        File(songsRoot, songId).deleteRecursively()
        File(recordingsRoot, songId).deleteRecursively()
    }
}
