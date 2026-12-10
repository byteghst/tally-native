package dev.byteghst.tally

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Top-bar action for every analysis screen: opens the monthly report dialog. */
@Composable
fun ReportButton(kind: ReportKind) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        DownloadGlyph(tint, Modifier.size(24.dp).semantics { contentDescription = "Download monthly report" })
    }
    if (open) ReportDialog(kind) { open = false }
}

/** Core icons have no download glyph, so draw one. */
@Composable
private fun DownloadGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val sw = s * 0.09f
        val st = Stroke(width = sw, cap = StrokeCap.Round)
        val cx = s / 2f
        drawLine(tint, Offset(cx, s * 0.14f), Offset(cx, s * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx - s * 0.2f, s * 0.43f), Offset(cx, s * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx + s * 0.2f, s * 0.43f), Offset(cx, s * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(s * 0.2f, s * 0.84f), Offset(s * 0.8f, s * 0.84f), strokeWidth = st.width, cap = StrokeCap.Round)
    }
}

private class SavedReport(val label: String, val uri: Uri)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportDialog(initial: ReportKind, onClose: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val inp = remember { Report.input() }
    val months = remember { Report.months(inp) }
    var kind by remember { mutableStateOf(initial) }
    var month by remember { mutableStateOf<YearMonth?>(null) }
    var version by remember { mutableStateOf(2) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<List<SavedReport>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }

    // Default to the newest month that has something to report; follows the kind switch.
    val chosen: YearMonth? = month?.takeIf { Report.available(inp, kind, it) } ?: months.firstOrNull { Report.available(inp, kind, it) }
    val fmt = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Monthly report") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                if (saved.isNotEmpty()) {
                    Text("Saved to Downloads/Tally", style = MaterialTheme.typography.bodyMedium)
                    saved.forEach { s ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.label, style = MaterialTheme.typography.titleSmall)
                            Row {
                                TextButton(onClick = { openPdf(ctx, s.uri) }) { Text("Open") }
                                TextButton(onClick = { sharePdf(ctx, s.uri) }) { Text("Share") }
                            }
                        }
                    }
                } else {
                    if (initial != ReportKind.Full) {
                        ConnectedGroup(listOf(initial.label, "Everything"), if (kind == ReportKind.Full) 1 else 0, {
                            kind = if (it == 1) ReportKind.Full else initial
                        })
                    }
                    Text("Month", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        months.forEach { ym ->
                            FilterChip(
                                selected = ym == chosen,
                                onClick = { month = ym },
                                enabled = Report.available(inp, kind, ym),
                                label = { Text(ym.format(fmt)) }
                            )
                        }
                    }
                    Text("Version", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ConnectedGroup(listOf("Colorful", "B&W print", "Both"), version, { version = it })
                    if (chosen == null) {
                        Text("Nothing to report yet. Record exam results or tick prayers first.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (failed) {
                        Text("Could not create the PDF. Please try again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (busy) LoadingLogo(32.dp)
                }
            }
        },
        confirmButton = {
            if (saved.isNotEmpty()) {
                TextButton(onClick = onClose) { Text("Done") }
            } else {
                TextButton(
                    enabled = !busy && chosen != null,
                    onClick = {
                        val ym = chosen
                        val k = kind
                        val wantsColor = version == 0 || version == 2
                        val wantsBw = version == 1 || version == 2
                        busy = ym != null
                        failed = false
                        if (ym != null) scope.launch {
                            val out = withContext(Dispatchers.Default) {
                                runCatching {
                                    val list = ArrayList<SavedReport>()
                                    if (wantsColor) Report.build(ctx, inp, k, ym, false)?.let { list.add(SavedReport("Colorful", it)) }
                                    if (wantsBw) Report.build(ctx, inp, k, ym, true)?.let { list.add(SavedReport("B&W print", it)) }
                                    list.toList()
                                }.getOrNull()
                            }
                            busy = false
                            if (out.isNullOrEmpty()) {
                                failed = true
                            } else {
                                saved = out
                                Store.toast.show("Report saved to Downloads/Tally")
                            }
                        }
                    }
                ) { Text(if (busy) "Creating..." else "Create PDF") }
            }
        },
        dismissButton = {
            if (saved.isEmpty()) TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") }
        }
    )
}

private fun openPdf(ctx: Context, uri: Uri) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(i)
    } catch (_: ActivityNotFoundException) {
        Store.toast.show("No PDF viewer installed")
    }
}

private fun sharePdf(ctx: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(send, "Share report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        Store.toast.show("Nothing to share with")
    }
}
