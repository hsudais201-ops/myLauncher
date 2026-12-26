package dev.mclauncher.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.mclauncher.versions.Instance

/** Browses one instance's game folder. */
@Composable
fun FilesDialog(instance: Instance, vm: LauncherViewModel, close: () -> Unit) {
    var path by remember { mutableStateOf("") }
    var version by remember { mutableStateOf(0) } // bumped to reload the list
    var folder by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var doomed by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf("") }
    val files = remember(path, version) { vm.browser(instance).list(path) }
    fun child(name: String) = if (path.isEmpty()) name else "$path/$name"
    fun attempt(action: () -> Unit) {
        message = try {
            action()
            ""
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
        version++
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attempt { vm.importFile(instance, path, uri) }
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) attempt { vm.exportFile(instance, exporting, uri) }
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Text("${instance.name}/$path", style = MaterialTheme.typography.titleMedium)
                Row {
                    TextButton({ path = path.substringBeforeLast('/', "") }, enabled = path.isNotEmpty()) {
                        Text(stringResource(R.string.up))
                    }
                    TextButton({ importer.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.import_file_short)) }
                    TextButton(close) { Text(stringResource(R.string.close)) }
                }
                Row {
                    OutlinedTextField(folder, { folder = it }, label = { Text(stringResource(R.string.new_folder)) },
                        modifier = Modifier.weight(1f))
                    TextButton({ attempt { vm.browser(instance).newFolder(path, folder); folder = "" } }) {
                        Text(stringResource(R.string.create))
                    }
                }
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                LazyColumn {
                    items(files, key = { it.name }) { file ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(if (file.isDirectory) "${file.name}/" else file.name,
                                Modifier.weight(1f)
                                    .clickable(enabled = file.isDirectory) { path = child(file.name) }
                                    .padding(vertical = 12.dp))
                            if (file.isFile) {
                                TextButton({ exporting = child(file.name); exporter.launch(file.name) }) {
                                    Text(stringResource(R.string.save))
                                }
                            }
                            TextButton({ doomed = child(file.name) }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        }
    }
    doomed?.let { target ->
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text(stringResource(R.string.delete_question, target.substringAfterLast('/'))) },
            text = { Text(stringResource(R.string.cannot_undo)) },
            confirmButton = {
                TextButton({ attempt { vm.browser(instance).delete(target) }; doomed = null }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ doomed = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
