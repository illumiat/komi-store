package zed.rainxch.core.presentation.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private const val INITIAL_JPEG_QUALITY = 85
private const val MIN_JPEG_QUALITY = 45
private const val JPEG_QUALITY_STEP = 15

@Composable
actual fun rememberImageAttachmentPicker(onPick: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnPick = rememberUpdatedState(onPick)
    val launcher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
            onResult = { uri ->
                if (uri != null) {
                    scope.launch {
                        val payload = withContext(Dispatchers.IO) { readAttachmentFromUri(context, uri) }
                        if (payload != null) {
                            currentOnPick.value(payload.first, payload.second, payload.third)
                        }
                    }
                }
            },
        )
    return remember(launcher) {
        { launcher.launch("image/*") }
    }
}

private fun readAttachmentFromUri(
    context: Context,
    uri: Uri,
): Triple<String, String, ByteArray>? {
    val resolver = context.contentResolver
    val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
    val mimeType = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "image/png"
    val fileName = queryDisplayName(context, uri) ?: "attachment.${extensionForMime(mimeType)}"
    return when {
        rawBytes == null -> {
            null
        }

        rawBytes.size <= MAX_IMAGE_ATTACHMENT_BYTES -> {
            Triple(fileName, mimeType, rawBytes)
        }

        else -> {
            compressImageBytes(rawBytes)?.let { compressed ->
                Triple(fileName.substringBeforeLast('.') + ".jpg", "image/jpeg", compressed)
            }
        }
    }
}

private fun compressImageBytes(rawBytes: ByteArray): ByteArray? {
    val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
    var compressed: ByteArray? = null
    if (bitmap != null) {
        var quality = INITIAL_JPEG_QUALITY
        while (quality >= MIN_JPEG_QUALITY && compressed == null) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val candidate = out.toByteArray()
            if (candidate.size <= MAX_IMAGE_ATTACHMENT_BYTES) {
                compressed = candidate
            }
            quality -= JPEG_QUALITY_STEP
        }
    }
    return compressed
}

private fun queryDisplayName(
    context: Context,
    uri: Uri,
): String? =
    context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
            } else {
                null
            }
        }

private fun extensionForMime(mimeType: String): String =
    when {
        mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
        mimeType.contains("webp") -> "webp"
        mimeType.contains("gif") -> "gif"
        else -> "png"
    }
