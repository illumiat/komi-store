package zed.rainxch.core.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

private val SUPPORTED_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")

@Composable
actual fun rememberImageAttachmentPicker(onPick: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnPick = rememberUpdatedState(onPick)
    return remember(scope) {
        {
            scope.launch {
                val picked = withContext(Dispatchers.IO) { openDesktopImageDialog() }
                if (picked != null) {
                    currentOnPick.value(picked.first, picked.second, picked.third)
                }
            }
        }
    }
}

private fun openDesktopImageDialog(): Triple<String, String, ByteArray>? {
    val dialog = FileDialog(null as Frame?, "Select Image", FileDialog.LOAD)
    dialog.setFilenameFilter { _, name ->
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        ext in SUPPORTED_IMAGE_EXTENSIONS
    }
    dialog.isVisible = true
    val file =
        dialog.file
            ?.let { fileName -> dialog.directory?.let { dir -> File(dir, fileName) } }
            ?.takeIf { it.isFile && it.length() <= MAX_IMAGE_ATTACHMENT_BYTES }
    val bytes = file?.let { runCatching { it.readBytes() }.getOrNull() }
    return if (file != null && bytes != null) {
        val mimeType =
            when (file.extension.lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/png"
            }
        Triple(file.name, mimeType, bytes)
    } else {
        null
    }
}
