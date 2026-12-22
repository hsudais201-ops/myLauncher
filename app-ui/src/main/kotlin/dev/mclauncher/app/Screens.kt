package dev.mclauncher.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mclauncher.download.Mirror
import dev.mclauncher.mods.Loader
import dev.mclauncher.versions.Instance

private val pad = Arrangement.spacedBy(8.dp)

@Composable
fun InstancesScreen(state: LauncherState, vm: LauncherViewModel) {
    var editing by remember { mutableStateOf<Instance?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        if (state.instances.isEmpty()) item { Text("No instances yet. Create one in the Install tab.") }
        items(state.instances, key = { it.name }) { instance ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(instance.name, style = MaterialTheme.typography.titleMedium)
                    Text("${instance.versionId}, ${instance.ramMb} MB")
                    Row {
                        TextButton({ vm.preview(instance) }) { Text("Command") }
                        TextButton({ vm.repair(instance) }) { Text("Repair") }
                        TextButton({ editing = instance }) { Text("Edit") }
                    }
                }
            }
        }
    }
    editing?.let { EditDialog(it, vm) { editing = null } }
    if (state.preview.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = vm::closePreview,
            confirmButton = { TextButton(vm::closePreview) { Text("Close") } },
            title = { Text("Launch command") },
            text = { Text(state.preview, Modifier.verticalScroll(rememberScrollState())) },
        )
    }
}

@Composable
private fun EditDialog(instance: Instance, vm: LauncherViewModel, close: () -> Unit) {
    var name by remember { mutableStateOf(instance.name) }
    var ram by remember { mutableStateOf(instance.ramMb.toFloat()) }
    var jvmArgs by remember { mutableStateOf(instance.jvmArgs) }
    val maxRam = maxOf(1024, vm.deviceRamMb * 3 / 4).toFloat()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Edit instance") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = pad) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") })
                Text("RAM: ${ram.toInt()} MB of ${vm.deviceRamMb} MB")
                Slider(ram, { ram = it }, valueRange = 512f..maxRam)
                if (ram > vm.deviceRamMb / 2) {
                    Text("Over half of device memory: Android may kill the game.",
                        color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(jvmArgs, { jvmArgs = it }, label = { Text("JVM arguments") })
                Row {
                    TextButton({ vm.duplicate(instance, "$name copy"); close() }) { Text("Duplicate") }
                    TextButton({ vm.delete(instance); close() }) { Text("Delete") }
                }
            }
        },
        confirmButton = {
            TextButton({
                // Rename and save are separate tasks, so only one of them runs per tap.
                if (name != instance.name) vm.rename(instance, name)
                else vm.save(instance.copy(ramMb = ram.toInt(), jvmArgs = jvmArgs))
                close()
            }) { Text(if (name != instance.name) "Rename" else "Save") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
fun InstallScreen(state: LauncherState, vm: LauncherViewModel) {
    var name by rememberSaveable { mutableStateOf("My instance") }
    var loaderName by rememberSaveable { mutableStateOf("") }
    var snapshots by rememberSaveable { mutableStateOf(false) }
    var old by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importPack(it)
    }
    val shown = state.versions.filter {
        it.type == "release" || (snapshots && it.type == "snapshot") || (old && it.type.startsWith("old_"))
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        item {
            Column(verticalArrangement = pad) {
                OutlinedTextField(name, { name = it }, label = { Text("Instance name") },
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = pad) {
                    FilterChip(loaderName == "", { loaderName = "" }, { Text("Vanilla") })
                    Loader.values().forEach { loader ->
                        FilterChip(loaderName == loader.name, { loaderName = loader.name }, { Text(loader.id) })
                    }
                }
                Row(horizontalArrangement = pad) {
                    FilterChip(snapshots, { snapshots = !snapshots }, { Text("Snapshots") })
                    FilterChip(old, { old = !old }, { Text("Old") })
                }
                Row(horizontalArrangement = pad) {
                    Button(vm::loadVersions, enabled = !state.busy) { Text("Load versions") }
                    OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("Import .mrpack") }
                }
                if (shown.isNotEmpty()) Text("Tap a version to download it.")
            }
        }
        items(shown, key = { it.id }) { version ->
            Text("${version.id}  (${version.type})", Modifier.fillMaxWidth()
                .clickable(enabled = !state.busy) {
                    vm.createInstance(name, version.id, Loader.values().firstOrNull { it.name == loaderName })
                }
                .padding(vertical = 10.dp))
        }
    }
}

@Composable
fun ModsScreen(state: LauncherState, vm: LauncherViewModel) {
    var selected by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val instance = state.instances.firstOrNull { it.name == selected }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        item {
            Column(verticalArrangement = pad) {
                Text("Install into:")
                state.instances.forEach {
                    FilterChip(selected == it.name, { selected = it.name }, { Text(it.name) })
                }
                OutlinedTextField(query, { query = it }, label = { Text("Search Modrinth") },
                    modifier = Modifier.fillMaxWidth())
                Button({ instance?.let { vm.searchMods(it, query) } },
                    enabled = instance != null && !state.busy) { Text("Search") }
            }
        }
        items(state.projects, key = { it.id }) { project ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(project.title, style = MaterialTheme.typography.titleMedium)
                    Text(project.description)
                    TextButton({ instance?.let { vm.installMod(it, project) } },
                        enabled = instance != null && !state.busy) { Text("Install") }
                }
            }
        }
    }
}

@Composable
fun AccountsScreen(state: LauncherState, vm: LauncherViewModel) {
    var offlineName by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = pad) {
        state.accounts.forEachIndexed { index, account ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(account.name, style = MaterialTheme.typography.titleMedium)
                    Text((if (account.microsoft) "Microsoft" else "Offline") + if (index == 0) " (selected)" else "")
                    Row {
                        TextButton({ vm.selectAccount(account) }) { Text("Select") }
                        TextButton({ vm.removeAccount(account) }) { Text("Remove") }
                    }
                }
            }
        }
        OutlinedTextField(state.clientId, vm::setClientId, label = { Text("Azure client ID") },
            modifier = Modifier.fillMaxWidth())
        Button(vm::signIn, enabled = !state.busy) { Text("Sign in with Microsoft") }
        HorizontalDivider()
        OutlinedTextField(offlineName, { offlineName = it }, label = { Text("Offline player name") },
            modifier = Modifier.fillMaxWidth())
        Text("Offline works in single-player and on servers with online-mode=false only.")
        OutlinedButton({ vm.addOffline(offlineName) }) { Text("Add offline account") }
    }
}

@Composable
fun SettingsBar(state: LauncherState, vm: LauncherViewModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.exportLogs(it)
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = pad) {
        FilterChip(state.mirror == Mirror.BMCLAPI,
            { vm.setMirror(if (state.mirror == Mirror.BMCLAPI) Mirror.OFFICIAL else Mirror.BMCLAPI) },
            { Text("BMCLAPI mirror") })
        TextButton({ export.launch("mclauncher-logs.zip") }) { Text("Export logs") }
    }
}
