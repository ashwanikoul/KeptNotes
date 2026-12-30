package com.keptnotes.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.keptnotes.app.data.remote.NoteImageCache
import com.keptnotes.app.domain.model.NoteImage

@Composable
fun NotePhotoThumbnail(
    image: NoteImage,
    imageCache: NoteImageCache,
    modifier: Modifier = Modifier,
    maxDimension: Int = 720,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(image.id, image.dataUrl, image.localPath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(image.id, image.dataUrl, image.localPath) { mutableStateOf(true) }

    LaunchedEffect(image.id, image.dataUrl, image.localPath) {
        loading = true
        bitmap = imageCache.loadBitmap(image, maxDimension = maxDimension)
        loading = false
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        when {
            bmp != null -> {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = image.name.ifBlank { "Attached photo" },
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = "Photo unavailable offline",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
fun FullScreenPhotoDialog(
    image: NoteImage,
    imageCache: NoteImageCache,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            NotePhotoThumbnail(
                image = image,
                imageCache = imageCache,
                maxDimension = 1920,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close",
                    tint = Color.White,
                )
            }
        }
    }
}
