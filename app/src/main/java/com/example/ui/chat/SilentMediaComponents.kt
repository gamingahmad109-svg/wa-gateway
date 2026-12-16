package com.example.ui.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.ui.theme.AgentSilentIndigo
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

object SilentMediaUriHelper {

    fun isMediaReadable(context: Context, pathOrUri: String): Boolean {
        if (pathOrUri.isBlank()) return false
        if (!pathOrUri.startsWith("content://")) {
            val file = File(pathOrUri)
            return file.exists() && file.length() > 0L
        }
        return try {
            val uri = Uri.parse(pathOrUri)
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length != 0L }
                ?: context.contentResolver.openInputStream(uri)?.use { true }
                ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun resolveDisplayName(context: Context, pathOrUri: String, fallback: String = "media"): String {
        if (pathOrUri.isBlank()) return fallback
        if (!pathOrUri.startsWith("content://")) {
            return File(pathOrUri).name.ifBlank { fallback }
        }
        try {
            val uri = Uri.parse(pathOrUri)
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        } catch (_: Exception) {
        }
        return Uri.parse(pathOrUri).lastPathSegment?.substringAfterLast('/')?.ifBlank { fallback } ?: fallback
    }

    fun loadPreviewBitmap(context: Context, pathOrUri: String, maxDim: Int = 1440): Bitmap? {
        if (pathOrUri.isBlank()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (pathOrUri.startsWith("content://")) {
                val uri = Uri.parse(pathOrUri)
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
            } else {
                BitmapFactory.decodeFile(pathOrUri, bounds)
            }
            var sampleSize = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sampleSize > maxDim && maxSide > 0) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            if (pathOrUri.startsWith("content://")) {
                val uri = Uri.parse(pathOrUri)
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            } else {
                BitmapFactory.decodeFile(pathOrUri, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun openExternal(context: Context, pathOrUri: String, mimeType: String): Boolean {
        if (pathOrUri.isBlank()) return false
        return try {
            val uri = if (pathOrUri.startsWith("content://")) {
                Uri.parse(pathOrUri)
            } else {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(pathOrUri)
                )
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.substringBefore(';').trim().ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Buka media dengan..."))
            true
        } catch (_: Exception) {
            false
        }
    }
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms.coerceAtLeast(0)) / 1000
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.getDefault(), "%d:%02d", mins, secs)
}

@Composable
fun InAppAudioPlayer(
    pathOrUri: String,
    mimeType: String,
    title: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPrepared by remember(pathOrUri) { mutableStateOf(false) }
    var isPlaying by remember(pathOrUri) { mutableStateOf(false) }
    var durationMs by remember(pathOrUri) { mutableIntStateOf(0) }
    var positionMs by remember(pathOrUri) { mutableIntStateOf(0) }
    var playbackError by remember(pathOrUri) { mutableStateOf<String?>(null) }

    val mediaPlayer = remember(pathOrUri) {
        MediaPlayer()
    }

    DisposableEffect(pathOrUri) {
        var released = false
        try {
            if (pathOrUri.startsWith("content://")) {
                mediaPlayer.setDataSource(context, Uri.parse(pathOrUri))
            } else {
                mediaPlayer.setDataSource(pathOrUri)
            }
            mediaPlayer.setOnPreparedListener { mp ->
                if (!released) {
                    isPrepared = true
                    durationMs = mp.duration.coerceAtLeast(0)
                }
            }
            mediaPlayer.setOnCompletionListener {
                if (!released) {
                    isPlaying = false
                    positionMs = 0
                    runCatching { it.seekTo(0) }
                }
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                if (!released) {
                    isPlaying = false
                    playbackError = "Format audio tidak didukung pemutar internal."
                }
                true
            }
            mediaPlayer.prepareAsync()
        } catch (e: Exception) {
            playbackError = e.message ?: "Gagal memuat audio."
        }

        onDispose {
            released = true
            runCatching {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            }
        }
    }

    LaunchedEffect(isPlaying, isPrepared) {
        while (isPlaying && isPrepared) {
            positionMs = runCatching { mediaPlayer.currentPosition }.getOrDefault(positionMs)
            delay(250L)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (isPrepared && playbackError == null) AgentSilentIndigo
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .clickable(enabled = isPrepared && playbackError == null) {
                            runCatching {
                                if (mediaPlayer.isPlaying) {
                                    mediaPlayer.pause()
                                    isPlaying = false
                                } else {
                                    mediaPlayer.start()
                                    isPlaying = true
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Jeda audio" else "Putar audio",
                        tint = if (isPrepared && playbackError == null) Color.White
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = AgentSilentIndigo,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = title.ifBlank { "Audio / Voice Note" },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (playbackError == null && durationMs > 0) {
                        var sliderPos by remember(positionMs, durationMs) {
                            mutableFloatStateOf(positionMs.toFloat().coerceIn(0f, durationMs.toFloat()))
                        }
                        Slider(
                            value = sliderPos,
                            onValueChange = { newValue ->
                                sliderPos = newValue
                                positionMs = newValue.toInt()
                            },
                            onValueChangeFinished = {
                                if (isPrepared) {
                                    runCatching { mediaPlayer.seekTo(sliderPos.toInt()) }
                                }
                            },
                            valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = AgentSilentIndigo,
                                activeTrackColor = AgentSilentIndigo
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = playbackError
                        ?: if (!isPrepared) "Memuat audio..."
                        else "${formatDurationMs(positionMs)} / ${formatDurationMs(durationMs)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (playbackError != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )

                TextButton(
                    onClick = { SilentMediaUriHelper.openExternal(context, pathOrUri, mimeType) },
                    modifier = Modifier.height(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Buka", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                }
            }
        }
    }
}

@Composable
fun InAppVideoPlayerDialog(
    pathOrUri: String,
    title: String,
    mimeType: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    DisposableEffect(pathOrUri) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    Dialog(
        onDismissRequest = {
            runCatching { videoViewRef?.stopPlayback() }
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color.Black,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title.ifBlank { "Pemutar Video" },
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { SilentMediaUriHelper.openExternal(context, pathOrUri, mimeType) }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Buka di app eksternal",
                                tint = Color.White
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching { videoViewRef?.stopPlayback() }
                                onDismiss()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup pemutar video",
                                tint = Color.White
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                if (pathOrUri.startsWith("content://")) {
                                    setVideoURI(Uri.parse(pathOrUri))
                                } else {
                                    setVideoPath(pathOrUri)
                                }
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                                videoViewRef = this
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
            }
        }
    }
}

@Composable
fun InAppImageViewerDialog(
    bitmap: Bitmap,
    pathOrUri: String,
    caption: String,
    mimeType: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color.Black,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = caption.ifBlank { "Pratinjau Foto" },
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { SilentMediaUriHelper.openExternal(context, pathOrUri, mimeType) }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Buka di app eksternal",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Tutup foto",
                                tint = Color.White
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = caption.ifBlank { "Foto" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
