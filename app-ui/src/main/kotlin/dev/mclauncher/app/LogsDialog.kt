package dev.mclauncher.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.mclauncher.download.Http
import dev.mclauncher.launch.CrashAnalyzer
import dev.mclauncher.launch.LaunchFiles
import dev.mclauncher.launch.Logs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Keeps the clipboard under Android's limit for a single transfer. */
private const val COPY_CHARS = 100_000

private const val MAX_UPLOAD_LINES = 25_000 // mclo.gs's limit

/** Returns the address of the uploaded log. [text] must already be redacted. */
private suspend fun uploadLog(text: String): String {
    val response = Http.request("https://api.mclo.gs/1/log", JSONObject().put("content", text).toString())
    val answer = JSONObject(response.body)
    if (!answer.optBoolean("success")) throw java.io.IOException(answer.optString("error", "HTTP ${response.code}"))
    return answer.getString("url")
}

@Composable
fun LogsDialog(close: () -> Unit) {
    val context = LocalContext.current
    var reload by remember { mutableStateOf(0) }
    val sources = remember(reload) {
        Logs.find(LaunchFiles(context).dir, File(context.filesDir, "instances"))
    }
    var chosen by remember { mutableStateOf("") }
    val source = sources.firstOrNull { it.file.path == chosen } ?: sources.firstOrNull()
    var lines by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(source?.file?.path, reload) {
        lines = withContext(Dispatchers.IO) {
            val own = LaunchFiles(context)
            val about = if (source?.file == own.log) Logs.read(own.device) else emptyList()
            about + source?.let { Logs.read(it.file) }.orEmpty()
        }
    }
    var query by remember { mutableStateOf("") }
    var problemsOnly by remember { mutableStateOf(false) }
    val shown = remember(lines, query, problemsOnly) {
        lines.filter {
            (!problemsOnly || CrashAnalyzer.isProblem(it)) && it.contains(query, ignoreCase = true)
        }
    }
    val findings = remember(lines) { CrashAnalyzer.analyze(lines) }
    var askUpload by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var uploaded by remember(source?.file?.path) { mutableStateOf("") } // the link, or what went wrong
    val scope = rememberCoroutineScope()
    val linkCopied = stringResource(R.string.link_copied)
    val failed = stringResource(R.string.error_message)

    // Nothing leaves the phone unless the player confirms this.
    if (askUpload) {
        AlertDialog(
            onDismissRequest = { askUpload = false },
            title = { Text(stringResource(R.string.share_online)) },
            text = { Text(stringResource(R.string.share_log_warning)) },
            confirmButton = {
                TextButton({
                    askUpload = false
                    uploading = true
                    // The first lines may say which phone this is, so a very long log is cut after them.
                    val kept = if (lines.size <= MAX_UPLOAD_LINES) lines
                    else lines.take(3) + lines.takeLast(MAX_UPLOAD_LINES - 3)
                    val text = kept.joinToString("\n")
                    scope.launch {
                        uploaded = try {
                            val link = uploadLog(text)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("log link", link))
                            linkCopied.format(link)
                        } catch (e: java.io.IOException) {
                            failed.format(e.message)
                        } catch (e: org.json.JSONException) {
                            failed.format(e.message)
                        }
                        uploading = false
                    }
                }) { Text(stringResource(R.string.upload)) }
            },
            dismissButton = { TextButton({ askUpload = false }) { Text(stringResource(R.string.cancel)) } })
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Row {
                    TextButton(close) { Text(stringResource(R.string.close)) }
                    TextButton({ reload++ }) { Text(stringResource(R.string.reload)) }
                    TextButton({
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = shown.joinToString("\n").takeLast(COPY_CHARS)
                        clipboard.setPrimaryClip(ClipData.newPlainText("log", text))
                    }, enabled = shown.isNotEmpty()) { Text(stringResource(R.string.copy)) }
                    TextButton({ askUpload = true }, enabled = lines.isNotEmpty() && !uploading) {
                        Text(stringResource(R.string.share_online))
                    }
                }
                if (uploaded.isNotEmpty()) Text(uploaded)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sources.forEach {
                        FilterChip(it.file == source?.file, { chosen = it.file.path }, { Text(it.label) })
                    }
                }
                OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.search)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                FilterChip(problemsOnly, { problemsOnly = !problemsOnly }, { Text(stringResource(R.string.problems_only)) })
                LazyColumn(Modifier.weight(1f)) {
                    items(findings) { finding ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(finding.title, style = MaterialTheme.typography.titleMedium)
                                Text(finding.advice)
                                Text(finding.line, fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (shown.isEmpty()) item { Text(stringResource(R.string.nothing_to_show)) }
                    items(shown) {
                        Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
