package dev.byteghst.tally

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Top-bar share action. [prepare] runs on tap and snapshots the data; null means there is nothing to share.
 */
@Composable
fun ShareCardButton(description: String, prepare: () -> ShareJob?) {
    var job by remember { mutableStateOf<ShareJob?>(null) }
    IconButton(onClick = {
        val j = prepare()
        if (j == null) Store.toast.show("Nothing to share yet") else job = j
    }) {
        Icon(Icons.Filled.Share, contentDescription = description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    job?.let { ShareCardDialog(it) { job = null } }
}

/** Renders the card in the background, previews it, then shares it or saves it to Pictures/Tally. */
@Composable
fun ShareCardDialog(job: ShareJob, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var bmp by remember(job) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(job) { mutableStateOf(false) }
    var busy by remember(job) { mutableStateOf(false) }
    val img = remember(bmp) { bmp?.asImageBitmap() }

    LaunchedEffect(job) {
        val b = withContext(Dispatchers.Default) { runCatching { job.render(ctx) }.getOrNull() }
        if (b == null) failed = true else bmp = b
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(job.title) },
        text = {
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(ShareCards.W.toFloat() / ShareCards.H.toFloat())
                    .clip(RoundedCornerShape(Radius.m))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                val i = img
                when {
                    i != null -> Image(i, contentDescription = "Card preview", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    failed -> Text("Could not draw the card.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> LoadingLogo(40.dp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = bmp != null && !busy,
                onClick = {
                    val b = bmp ?: return@TextButton
                    busy = true
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) { ShareCards.cacheUri(ctx, b, job.tag) }
                        busy = false
                        if (uri == null) Store.toast.show("Could not prepare the image") else shareImage(ctx, uri)
                    }
                }
            ) { Text("Share") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = onClose) { Text("Close") }
                TextButton(
                    enabled = bmp != null && !busy,
                    onClick = {
                        val b = bmp ?: return@TextButton
                        busy = true
                        scope.launch {
                            val uri = withContext(Dispatchers.IO) { ShareCards.saveToPictures(ctx, b, job.tag) }
                            busy = false
                            Store.toast.show(if (uri == null) "Could not save the image" else "Saved to Pictures/Tally")
                        }
                    }
                ) { Text("Save") }
            }
        }
    )
}

private fun shareImage(ctx: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("Tally card", uri)
    val chooser = Intent.createChooser(send, "Share card").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        Store.toast.show("Nothing to share with")
    }
}
