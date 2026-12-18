package com.example.wagateway

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class DownloadLocationMode(val label: String) {
    PUBLIC_DOWNLOADS("Folder Downloads/WAGateway"),
    CUSTOM_SAF_FOLDER("Folder Kustom Pilihan"),
    APP_INTERNAL("Penyimpanan Privat Aplikasi")
}

data class SilentMediaDownloadConfig(
    val mode: DownloadLocationMode = DownloadLocationMode.PUBLIC_DOWNLOADS,
    val customTreeUri: String = "",
    val customFolderLabel: String = "",
    val autoDownloadSmallMedia: Boolean = true
) {
    fun describeTarget(): String = when (mode) {
        DownloadLocationMode.CUSTOM_SAF_FOLDER ->
            customFolderLabel.ifBlank { customTreeUri }.ifBlank { "Folder Kustom" }
        DownloadLocationMode.PUBLIC_DOWNLOADS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "Downloads / WAGateway"
            } else {
                "Android/data/.../Download/WAGateway"
            }
        DownloadLocationMode.APP_INTERNAL ->
            "Privat Aplikasi (files/silent_media)"
    }
}

/**
 * Abstraction for persisting & checking downloaded/outgoing Silent Inbox media files.
 * Allows [SilentInboxRepository] to support SAF folders, public MediaStore Downloads,
 * and private app directories while remaining testable on JVM.
 */
interface SilentMediaStore {
    fun describeLocation(): String
    fun isAvailable(pathOrUri: String): Boolean
    fun directTargetFileIfSupported(fileName: String): File? = null
    suspend fun saveFromTempFile(
        tempFile: File,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String>

    suspend fun saveBytes(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String>

    suspend fun exportToDownloads(
        sourcePathOrUri: String,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String>
}

/** Simple directory-backed store used by pure JVM unit tests and as internal fallback. */
class LocalDirMediaStore(private val mediaDir: File) : SilentMediaStore {
    override fun describeLocation(): String = mediaDir.absolutePath

    override fun isAvailable(pathOrUri: String): Boolean {
        if (pathOrUri.isBlank() || pathOrUri.startsWith("content://")) return false
        val file = File(pathOrUri)
        return file.exists() && file.length() > 0L
    }

    override fun directTargetFileIfSupported(fileName: String): File {
        if (!mediaDir.exists()) mediaDir.mkdirs()
        return File(mediaDir, fileName)
    }

    override suspend fun saveFromTempFile(
        tempFile: File,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!mediaDir.exists()) mediaDir.mkdirs()
            val outFile = File(mediaDir, fileName)
            if (tempFile.absolutePath != outFile.absolutePath) {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
            }
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveBytes(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!mediaDir.exists()) mediaDir.mkdirs()
            val outFile = File(mediaDir, fileName)
            outFile.writeBytes(bytes)
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun exportToDownloads(
        sourcePathOrUri: String,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val src = File(sourcePathOrUri)
            if (!src.exists() || src.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("File sumber tidak ditemukan."))
            }
            val exportDir = File(mediaDir, "exports").apply { mkdirs() }
            val outFile = File(exportDir, fileName)
            FileInputStream(src).use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/**
 * Android media store supporting:
 * 1. Public `Downloads/WAGateway` (MediaStore on API 29+, app external Downloads on API 24-28)
 * 2. Any user-chosen SAF folder via `OpenDocumentTree` (`content://...`)
 * 3. App-private internal storage (`filesDir/silent_media`)
 */
class AndroidSilentMediaStore(context: Context) : SilentMediaStore {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val internalMediaDir = File(appContext.filesDir, "silent_media")

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SilentMediaDownloadConfig> = _config.asStateFlow()

    private fun loadConfig(): SilentMediaDownloadConfig {
        val rawMode = prefs.getString(KEY_MODE, DownloadLocationMode.PUBLIC_DOWNLOADS.name)
        val parsedMode = runCatching { DownloadLocationMode.valueOf(rawMode ?: "") }
            .getOrDefault(DownloadLocationMode.PUBLIC_DOWNLOADS)
        val treeUri = prefs.getString(KEY_TREE_URI, "").orEmpty()
        val label = prefs.getString(KEY_TREE_LABEL, "").orEmpty()
        val effectiveMode = if (parsedMode == DownloadLocationMode.CUSTOM_SAF_FOLDER && treeUri.isBlank()) {
            DownloadLocationMode.PUBLIC_DOWNLOADS
        } else {
            parsedMode
        }
        val autoDl = prefs.getBoolean(KEY_AUTO_DOWNLOAD_SMALL, true)
        return SilentMediaDownloadConfig(
            mode = effectiveMode,
            customTreeUri = treeUri,
            customFolderLabel = label,
            autoDownloadSmallMedia = autoDl
        )
    }

    fun setCustomTreeUri(uri: Uri): Result<SilentMediaDownloadConfig> {
        return try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
            val label = resolveTreeDisplayName(uri)
            prefs.edit()
                .putString(KEY_MODE, DownloadLocationMode.CUSTOM_SAF_FOLDER.name)
                .putString(KEY_TREE_URI, uri.toString())
                .putString(KEY_TREE_LABEL, label)
                .apply()
            val updated = loadConfig()
            _config.value = updated
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun setLocationMode(mode: DownloadLocationMode): SilentMediaDownloadConfig {
        val effective = if (mode == DownloadLocationMode.CUSTOM_SAF_FOLDER && _config.value.customTreeUri.isBlank()) {
            DownloadLocationMode.PUBLIC_DOWNLOADS
        } else {
            mode
        }
        prefs.edit().putString(KEY_MODE, effective.name).apply()
        val updated = loadConfig()
        _config.value = updated
        return updated
    }

    fun resetToDefaultLocation(): SilentMediaDownloadConfig {
        prefs.edit()
            .putString(KEY_MODE, DownloadLocationMode.PUBLIC_DOWNLOADS.name)
            .apply()
        val updated = loadConfig()
        _config.value = updated
        return updated
    }

    fun setAutoDownloadSmallMedia(enabled: Boolean): SilentMediaDownloadConfig {
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD_SMALL, enabled).apply()
        val updated = loadConfig()
        _config.value = updated
        return updated
    }

    override fun describeLocation(): String = _config.value.describeTarget()

    override fun isAvailable(pathOrUri: String): Boolean {
        if (pathOrUri.isBlank()) return false
        if (!pathOrUri.startsWith("content://")) {
            val file = File(pathOrUri)
            return file.exists() && file.length() > 0L
        }
        return try {
            val uri = Uri.parse(pathOrUri)
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length != 0L
            } ?: false
        } catch (_: Exception) {
            try {
                appContext.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { true } ?: false
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun directTargetFileIfSupported(fileName: String): File? {
        return when (_config.value.mode) {
            DownloadLocationMode.APP_INTERNAL -> {
                if (!internalMediaDir.exists()) internalMediaDir.mkdirs()
                File(internalMediaDir, fileName)
            }
            DownloadLocationMode.PUBLIC_DOWNLOADS -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    val dir = File(
                        appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
                        "WAGateway"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    File(dir, fileName)
                } else {
                    null
                }
            }
            DownloadLocationMode.CUSTOM_SAF_FOLDER -> null
        }
    }

    override suspend fun saveFromTempFile(
        tempFile: File,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val current = _config.value
        val effectiveMime = mimeType.substringBefore(';').trim().ifBlank { defaultMimeFor(mediaType) }

        when (current.mode) {
            DownloadLocationMode.CUSTOM_SAF_FOLDER -> {
                val safResult = writeTempFileToSafTree(tempFile, current.customTreeUri, fileName, effectiveMime)
                if (safResult.isSuccess) return@withContext safResult
                return@withContext Result.failure(
                    safResult.exceptionOrNull() ?: IllegalStateException("Gagal menulis ke folder kustom yang dipilih.")
                )
            }
            DownloadLocationMode.PUBLIC_DOWNLOADS -> {
                val pubResult = writeTempFileToPublicDownloads(tempFile, fileName, effectiveMime)
                if (pubResult.isSuccess) return@withContext pubResult
                // Safe fallback to app-private directory if MediaStore rejects OEM write
                return@withContext LocalDirMediaStore(internalMediaDir)
                    .saveFromTempFile(tempFile, fileName, effectiveMime, mediaType)
            }
            DownloadLocationMode.APP_INTERNAL -> {
                return@withContext LocalDirMediaStore(internalMediaDir)
                    .saveFromTempFile(tempFile, fileName, effectiveMime, mediaType)
            }
        }
    }

    override suspend fun saveBytes(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val tempDir = File(appContext.cacheDir, "silent_media_tmp").apply { mkdirs() }
        val tmp = File(tempDir, "tmp_${System.nanoTime()}_$fileName")
        try {
            tmp.writeBytes(bytes)
            saveFromTempFile(tmp, fileName, mimeType, mediaType)
        } finally {
            tmp.delete()
        }
    }

    override suspend fun exportToDownloads(
        sourcePathOrUri: String,
        fileName: String,
        mimeType: String,
        mediaType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (sourcePathOrUri.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Lokasi media kosong."))
        }
        val effectiveMime = mimeType.substringBefore(';').trim().ifBlank { defaultMimeFor(mediaType) }
        val tempDir = File(appContext.cacheDir, "silent_media_export_tmp").apply { mkdirs() }
        val tempFile = File(tempDir, "exp_${System.nanoTime()}_$fileName")
        try {
            if (sourcePathOrUri.startsWith("content://")) {
                val uri = Uri.parse(sourcePathOrUri)
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Gagal membaca file media."))
            } else {
                val src = File(sourcePathOrUri)
                if (!src.exists() || src.length() == 0L) {
                    return@withContext Result.failure(IllegalStateException("File media tidak ditemukan."))
                }
                FileInputStream(src).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
            }

            val current = _config.value
            if (current.mode == DownloadLocationMode.CUSTOM_SAF_FOLDER && current.customTreeUri.isNotBlank()) {
                val safRes = writeTempFileToSafTree(tempFile, current.customTreeUri, fileName, effectiveMime)
                if (safRes.isSuccess) return@withContext safRes
            }
            writeTempFileToPublicDownloads(tempFile, fileName, effectiveMime)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun writeTempFileToSafTree(
        tempFile: File,
        treeUriStr: String,
        fileName: String,
        mimeType: String
    ): Result<String> {
        return try {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = DocumentsContract.createDocument(
                appContext.contentResolver,
                parentDocUri,
                mimeType,
                fileName
            ) ?: return Result.failure(IllegalStateException("Folder kustom tidak mengizinkan pembuatan file."))

            appContext.contentResolver.openOutputStream(createdUri, "w")?.use { output ->
                FileInputStream(tempFile).use { input ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return Result.failure(IllegalStateException("Tidak dapat membuka stream tulis ke folder kustom."))

            Result.success(createdUri.toString())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun writeTempFileToPublicDownloads(
        tempFile: File,
        fileName: String,
        mimeType: String
    ): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: appContext.filesDir,
                "WAGateway"
            )
            return LocalDirMediaStore(dir).saveFromTempFile(tempFile, fileName, mimeType, "")
        }

        return try {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/WAGateway")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return Result.failure(IllegalStateException("Gagal membuat file di Downloads/WAGateway."))

            try {
                resolver.openOutputStream(uri, "w")?.use { output ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: throw IllegalStateException("Gagal membuka output stream MediaStore.")

                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                Result.success(uri.toString())
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                Result.failure(e)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveTreeDisplayName(treeUri: Uri): String {
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            appContext.contentResolver.query(
                docUri,
                arrayOf(OpenableColumns.DISPLAY_NAME, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        .takeIf { it >= 0 } ?: 0
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) {
                        val rootPart = docId.substringBefore(':', "")
                        return if (rootPart.equals("primary", ignoreCase = true)) {
                            val subPath = docId.substringAfter(':', "")
                            if (subPath.isNotBlank()) "Internal/$subPath" else name
                        } else {
                            name
                        }
                    }
                }
            }
            val cleanDocId = docId.substringAfter(':', docId)
            if (cleanDocId.isNotBlank()) return cleanDocId
        } catch (_: Exception) {
        }
        return treeUri.lastPathSegment ?: "Folder Kustom"
    }

    private fun defaultMimeFor(mediaType: String): String = when (mediaType) {
        "image" -> "image/jpeg"
        "sticker" -> "image/webp"
        "audio" -> "audio/ogg"
        "video" -> "video/mp4"
        else -> "application/octet-stream"
    }

    companion object {
        private const val PREFS_NAME = "wa_gateway_silent_media_prefs"
        private const val KEY_MODE = "download_location_mode"
        private const val KEY_TREE_URI = "download_custom_tree_uri"
        private const val KEY_TREE_LABEL = "download_custom_tree_label"
        private const val KEY_AUTO_DOWNLOAD_SMALL = "auto_download_small_media"
    }
}
