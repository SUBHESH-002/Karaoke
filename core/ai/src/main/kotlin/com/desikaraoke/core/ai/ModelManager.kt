package com.desikaraoke.core.ai

import android.app.ActivityManager
import android.content.Context
import com.desikaraoke.core.database.ModelDao
import com.desikaraoke.core.database.ModelMetadataEntity
import com.desikaraoke.core.storage.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

@Serializable
data class CatalogModelSpec(
    val id: String,
    val name: String,
    val category: String,
    val tier: String,
    val format: String,
    val filename: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val minRamMb: Int,
    val license: String,
    val description: String
)

@Serializable
private data class CatalogFile(
    val schemaVersion: Int,
    val updatedAt: String,
    val models: List<CatalogModelSpec>
)

data class DeviceHardwareProfile(
    val totalRamMb: Long,
    val recommendedSeparationId: String,
    val recommendedTranscriptionId: String
)

/**
 * Manages AI model discovery, device-RAM capability checks, on-demand downloads, and deletion.
 */
class ModelManager(
    private val context: Context,
    private val modelStorage: ModelStorage,
    private val modelDao: ModelDao
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("desikaraoke_prefs", Context.MODE_PRIVATE)

    fun observeModels(): Flow<List<ModelMetadataEntity>> = modelDao.observeAll()

    fun getSelectedWhisperModelId(): String {
        return prefs.getString("selected_whisper_model", null)
            ?: getDeviceProfile().recommendedTranscriptionId
    }

    fun setSelectedWhisperModelId(modelId: String) {
        prefs.edit().putString("selected_whisper_model", modelId).apply()
    }

    fun getDeviceProfile(): DeviceHardwareProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val totalRamMb = info.totalMem / (1024L * 1024L)
        val recSep = "uvr-mdxnet-karaoke-2"
        val recTrans = when {
            totalRamMb >= 6000 -> "whisper-small-q5"
            totalRamMb >= 3800 -> "whisper-base-q5"
            else -> "whisper-tiny-q5"
        }
        return DeviceHardwareProfile(
            totalRamMb = totalRamMb,
            recommendedSeparationId = recSep,
            recommendedTranscriptionId = recTrans
        )
    }

    fun loadCatalogSpecs(): List<CatalogModelSpec> {
        val raw = runCatching {
            context.assets.open("catalog.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return defaultCatalogSpecs()

        return runCatching {
            json.decodeFromString<CatalogFile>(raw).models
        }.getOrElse { defaultCatalogSpecs() }
    }

    suspend fun syncCatalogToDb() = withContext(Dispatchers.IO) {
        val specs = loadCatalogSpecs()
        val entities = specs.map { spec ->
            val localFile = modelStorage.modelFile(spec.category, spec.filename)
            val downloaded = modelStorage.isModelPresent(spec.category, spec.filename)
            ModelMetadataEntity(
                id = spec.id,
                name = spec.name,
                category = spec.category,
                tier = spec.tier,
                filename = spec.filename,
                localPath = if (downloaded) localFile.absolutePath else null,
                sizeBytes = spec.sizeBytes,
                isDownloaded = downloaded,
                license = spec.license,
                updatedAt = System.currentTimeMillis()
            )
        }
        modelDao.upsertAll(entities)
    }

    suspend fun downloadModel(
        spec: CatalogModelSpec,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = modelStorage.modelFile(spec.category, spec.filename)
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, "${spec.filename}.part")

            val conn = (URL(spec.downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }

            try {
                val code = conn.responseCode
                require(code in 200..299) { "HTTP $code downloading ${spec.name}" }
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: spec.sizeBytes

                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                check(tmp.renameTo(dest)) { "Failed to finalize ${dest.name}" }
                syncCatalogToDb()
                onProgress(1f)
                dest
            } finally {
                conn.disconnect()
                if (tmp.exists()) tmp.delete()
            }
        }
    }

    suspend fun deleteModel(spec: CatalogModelSpec) = withContext(Dispatchers.IO) {
        modelStorage.deleteModel(spec.category, spec.filename)
        syncCatalogToDb()
    }

    private fun defaultCatalogSpecs(): List<CatalogModelSpec> = listOf(
        CatalogModelSpec(
            id = "uvr-mdxnet-karaoke-2",
            name = "UVR MDX-Net Karaoke 2",
            category = "separation",
            tier = "fast",
            format = "onnx",
            filename = "UVR_MDXNET_KARA_2.onnx",
            downloadUrl = "https://huggingface.co/Politrees/UVR_resources/resolve/main/models/MDXNet/UVR_MDXNET_KARA_2.onnx",
            sizeBytes = 55_400_000L,
            minRamMb = 3072,
            license = "MIT (verify upstream TRvlvr/UVR attribution)",
            description = "Compact MDX-Net ONNX model tuned for vocal/instrumental karaoke separation."
        ),
        CatalogModelSpec(
            id = "whisper-tiny-q5",
            name = "Whisper Tiny Multilingual (Q5_1)",
            category = "transcription",
            tier = "lightweight",
            format = "ggml",
            filename = "ggml-tiny-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny-q5_1.bin",
            sizeBytes = 32_200_000L,
            minRamMb = 2048,
            license = "MIT",
            description = "Fastest multilingual Whisper checkpoint (~31 MB)."
        ),
        CatalogModelSpec(
            id = "whisper-base-q5",
            name = "Whisper Base Multilingual (Q5_1)",
            category = "transcription",
            tier = "balanced",
            format = "ggml",
            filename = "ggml-base-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
            sizeBytes = 59_700_000L,
            minRamMb = 4096,
            license = "MIT",
            description = "Balanced multilingual Whisper checkpoint (~57 MB)."
        )
    )
}
