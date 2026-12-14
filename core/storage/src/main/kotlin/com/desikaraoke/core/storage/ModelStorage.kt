package com.desikaraoke.core.storage

import android.content.Context
import java.io.File

class ModelStorage(private val context: Context) {

    val modelsRoot: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun separationDir(): File = File(modelsRoot, "separation").apply { mkdirs() }

    fun transcriptionDir(): File = File(modelsRoot, "transcription").apply { mkdirs() }

    fun alignmentDir(): File = File(modelsRoot, "alignment").apply { mkdirs() }

    fun modelFile(category: String, filename: String): File {
        val dir = when (category) {
            "separation" -> separationDir()
            "transcription" -> transcriptionDir()
            "alignment" -> alignmentDir()
            else -> modelsRoot
        }
        return File(dir, filename)
    }

    fun isModelPresent(category: String, filename: String): Boolean {
        val file = modelFile(category, filename)
        return file.exists() && file.length() > 1024L
    }

    fun deleteModel(category: String, filename: String): Boolean {
        val file = modelFile(category, filename)
        return if (file.exists()) file.delete() else false
    }

    fun totalDownloadedBytes(): Long {
        return modelsRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
