package zed.rainxch.core.presentation.utils

import androidx.compose.runtime.Composable

const val MAX_IMAGE_ATTACHMENT_BYTES: Int = 5 * 1024 * 1024

@Composable
expect fun rememberImageAttachmentPicker(onPick: (fileName: String, mimeType: String, bytes: ByteArray) -> Unit): () -> Unit
