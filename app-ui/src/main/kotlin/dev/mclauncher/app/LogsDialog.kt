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
import dev.mclauncher.launch.CrashAnalyzer
import dev.mclauncher.launch.LaunchFiles
import dev.mclauncher.launch.Logs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps the clipboard under Android's limit for a single transfer. */
private const val COPY_CHARS = 100_000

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
        lines = withContext(Dispatchers.IO) { source?.let { Logs.read(it.file) }.orEmpty() }
    }
    var query by remember { mutableStateOf("") }
    var problemsOnly by remember { mutableStateOf(false) }
    val shown = remember(lines, query, problemsOnly) {
        lines.filter {
            (!problemsOnly || CrashAnalyzer.isProblem(it)) && it.contains(query, ignoreCase = true)
        }
    }
    val findings = remember(lines) { CrashAnalyzer.analyze(lines) }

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
                }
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
