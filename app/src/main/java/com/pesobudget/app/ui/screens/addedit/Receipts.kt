package com.pesobudget.app.ui.screens.addedit

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.pesobudget.app.ui.components.LocalAppContainer
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.SectionHeader
import java.io.File

@Composable
fun Receipts(
    attachments: List<AttachmentForm>,
    onPick: (List<android.net.Uri>) -> Unit,
    prepareCamera: () -> File,
    onCameraResult: (Boolean) -> Unit,
    onRemove: (AttachmentForm) -> Unit,
) {
    val context = LocalContext.current
    val store = LocalAppContainer.current.attachments
    val showMessage = LocalShowMessage.current
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }

    val gallery = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris -> onPick(uris) }
    // The system camera app takes the photo, so no camera permission is needed.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) {
        onCameraResult(it)
    }

    SectionHeader("Receipts")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                val file = prepareCamera()
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                try {
                    camera.launch(uri)
                } catch (_: ActivityNotFoundException) {
                    onCameraResult(false)
                    showMessage("No camera app is available.")
                }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = null)
            Text("Camera", Modifier.padding(start = 8.dp))
        }
        OutlinedButton(
            onClick = {
                gallery.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null)
            Text("Gallery", Modifier.padding(start = 8.dp))
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        attachments.forEachIndexed { index, attachment ->
            val thumbnail = store.thumbnailFile(attachment.localPath)
            Box(Modifier.size(112.dp)) {
                AsyncImage(
                    model = if (thumbnail.exists()) thumbnail else store.file(attachment.localPath),
                    contentDescription = "Receipt ${index + 1}, view full screen",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.DarkGray)
                        .clickable { viewing = attachment.localPath },
                )
                FilledTonalIconButton(
                    onClick = { onRemove(attachment) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .padding(8.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove receipt ${index + 1}")
                }
            }
        }
    }
    viewing?.let { path -> ReceiptViewer(store.file(path), onClose = { viewing = null }) }
}

/** Full-screen receipt with pinch to zoom. */
@Composable
private fun ReceiptViewer(file: File, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                },
        ) {
            AsyncImage(
                model = file,
                contentDescription = "Receipt",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
            FilledTonalIconButton(
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Close receipt")
            }
        }
    }
}
