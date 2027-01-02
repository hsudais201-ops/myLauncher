package dev.mclauncher.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.mclauncher.versions.serverAddress
import dev.mclauncher.auth.Account
import dev.mclauncher.auth.Cape
import dev.mclauncher.download.Mirror
import dev.mclauncher.mods.ContentType
import dev.mclauncher.mods.Loader
import dev.mclauncher.mods.PackKind
import dev.mclauncher.versions.Instance
import dev.mclauncher.versions.Renderer
import java.io.File

private val pad = Arrangement.spacedBy(8.dp)

@Composable
fun InstancesScreen(state: LauncherState, vm: LauncherViewModel, openTab: (Int) -> Unit) {
    // Runtimes are added on another tab, by another view model.
    LaunchedEffect(Unit) { vm.refresh() }
    var editing by remember { mutableStateOf<Instance?>(null) }
    var browsing by remember { mutableStateOf<Instance?>(null) }
    var controlsFor by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        item { SetupGuide(state, openTab) }
        if (state.gameRunning) item { OutlinedButton(vm::stopGame) { Text(stringResource(R.string.stop_game)) } }
        if (state.instances.isEmpty()) item { Text(stringResource(R.string.no_instances)) }
        items(state.instances, key = { it.name }) { instance ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text((if (instance.favorite) "★ " else "") + instance.name, style = MaterialTheme.typography.titleMedium)
                    Text("${instance.versionId}, ${instance.ramMb} MB")
                    val minutes = vm.playSeconds(instance) / 60
                    if (minutes > 0) {
                        Text(stringResource(R.string.played, minutes / 60, minutes % 60),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        TextButton({ vm.play(instance) }) { Text(stringResource(R.string.play)) }
                        TextButton({ vm.preview(instance) }) { Text(stringResource(R.string.command)) }
                        TextButton({ vm.repair(instance) }) { Text(stringResource(R.string.repair)) }
                        TextButton({ editing = instance }) { Text(stringResource(R.string.edit)) }
                        TextButton({ browsing = instance }) { Text(stringResource(R.string.files)) }
                    }
                    Row {
                        TextButton({ controlsFor = instance.name }) { Text(stringResource(R.string.edit_controls)) }
                        TextButton({ vm.toggleFavorite(instance) }, enabled = !state.busy) {
                            Text(stringResource(if (instance.favorite) R.string.unpin else R.string.pin_to_top))
                        }
                    }
                }
            }
        }
    }
    editing?.let { EditDialog(it, vm) { editing = null } }
    browsing?.let { FilesDialog(it, vm) { browsing = null } }
    controlsFor?.let { ControlsEditor(vm, it) { controlsFor = null } }
    if (state.preview.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = vm::closePreview,
            confirmButton = { TextButton(vm::closePreview) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.launch_command)) },
            text = { Text(state.preview, Modifier.verticalScroll(rememberScrollState())) },
        )
    }
}

@Composable
private fun ConfirmDelete(name: String, dismiss: () -> Unit, delete: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.delete_question, name)) },
        text = { Text(stringResource(R.string.cannot_undo)) },
        confirmButton = { TextButton({ dismiss(); delete() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun EditDialog(instance: Instance, vm: LauncherViewModel, close: () -> Unit) {
    var name by remember { mutableStateOf(instance.name) }
    var ram by remember { mutableStateOf(instance.ramMb.toFloat()) }
    var jvmArgs by remember { mutableStateOf(instance.jvmArgs) }
    var gameArgs by remember { mutableStateOf(instance.gameArgs) }
    var runtime by remember { mutableStateOf(instance.runtime) }
    var renderer by remember { mutableStateOf(instance.renderer) }
    var server by remember { mutableStateOf(instance.server) }
    var servers by remember { mutableStateOf(instance.servers) }
    val packExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) vm.exportPack(instance, it)
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val rendererPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importRenderer(it)
    }
    if (confirmDelete) {
        ConfirmDelete(instance.name, { confirmDelete = false }) { vm.delete(instance); close() }
    }
    val runtimes = vm.uiState.value.runtimes
    val maxRam = maxOf(1024, vm.deviceRamMb * 3 / 4).toFloat()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.edit_instance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = pad) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) })
                Text(stringResource(R.string.ram_amount, ram.toInt(), vm.deviceRamMb))
                Slider(ram, { ram = it }, valueRange = 512f..maxRam)
                if (ram > vm.deviceRamMb / 2) {
                    Text(stringResource(R.string.ram_warning),
                        color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(jvmArgs, { jvmArgs = it }, label = { Text(stringResource(R.string.jvm_arguments)) })
                OutlinedTextField(gameArgs, { gameArgs = it }, label = { Text(stringResource(R.string.game_arguments)) })
                OutlinedTextField(server, { server = it }, label = { Text(stringResource(R.string.join_server)) },
                    singleLine = true,
                    isError = server.isNotBlank() && !serverAddress.matches(server.trim()))
                if (serverAddress.matches(server.trim()) && server.trim() !in servers) {
                    TextButton({ servers = servers + server.trim() }) { Text(stringResource(R.string.save_server)) }
                }
                // Tap a saved server to join it; tap the cross to forget it.
                servers.forEach { saved ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(server.trim() == saved, { server = if (server.trim() == saved) "" else saved },
                            { Text(saved) })
                        TextButton({ servers = servers - saved; if (server.trim() == saved) server = "" }) {
                            Text("✕")
                        }
                    }
                }
                Text(stringResource(R.string.java_runtime))
                (listOf("") + runtimes).forEach {
                    FilterChip(runtime == it, { runtime = it }, { Text(it.ifEmpty { stringResource(R.string.automatic) }) })
                }
                Text(stringResource(R.string.renderer))
                Renderer.values().forEach {
                    FilterChip(renderer == it, { renderer = it }, {
                        Text(when (it) {
                            Renderer.AUTO -> stringResource(R.string.automatic)
                            Renderer.GL4ES -> "GL4ES"
                            Renderer.MOBILEGLUES -> "MobileGlues"
                            Renderer.LTW -> "LTW"
                            Renderer.CUSTOM -> stringResource(R.string.custom_renderer)
                        })
                    })
                }
                Text(stringResource(R.string.renderer_note), style = MaterialTheme.typography.bodySmall)
                if (renderer == Renderer.CUSTOM) {
                    Text(stringResource(R.string.custom_renderer_warning), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton({ rendererPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.choose_renderer_file))
                    }
                }
                Row {
                    TextButton({ vm.duplicate(instance, "$name copy"); close() }) { Text(stringResource(R.string.duplicate)) }
                    TextButton({ confirmDelete = true }) { Text(stringResource(R.string.delete)) }
                }
                TextButton({ packExport.launch("${instance.name}.mrpack") }) {
                    Text(stringResource(R.string.export_modpack))
                }
            }
        },
        confirmButton = {
            TextButton({
                vm.update(instance, instance.copy(name = name, ramMb = ram.toInt(), jvmArgs = jvmArgs,
                    runtime = runtime, renderer = renderer, server = server.trim(), servers = servers, gameArgs = gameArgs))
                close()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A small copy of a screenshot, decoded at reduced size to save memory. */
@Composable
private fun Thumbnail(file: File) {
    val picture = remember(file.path, file.lastModified()) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val options = BitmapFactory.Options().apply { inSampleSize = (bounds.outWidth / 200).coerceAtLeast(1) }
        BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }
    if (picture != null) Image(picture, file.name, Modifier.size(96.dp, 54.dp).padding(end = 8.dp))
}

private fun packKind(type: ContentType) =
    if (type == ContentType.SHADERS) PackKind.SHADER else PackKind.RESOURCE_PACK

@Composable
fun InstallScreen(state: LauncherState, vm: LauncherViewModel) {
    var name by rememberSaveable { mutableStateOf("My instance") }
    var loaderName by rememberSaveable { mutableStateOf("") }
    var snapshots by rememberSaveable { mutableStateOf(false) }
    var old by rememberSaveable { mutableStateOf(false) }
    var packQuery by rememberSaveable { mutableStateOf("") }
    val optiFinePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.installOptiFine(it, name.trim())
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importPack(it)
    }
    val shown = state.versions.filter {
        it.type == "release" || (snapshots && it.type == "snapshot") || (old && it.type.startsWith("old_"))
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        item {
            Column(verticalArrangement = pad) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.instance_name)) },
                    modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = pad) {
                    FilterChip(loaderName == "", { loaderName = "" }, { Text("Vanilla") })
                    Loader.values().forEach { loader ->
                        FilterChip(loaderName == loader.name, { loaderName = loader.name }, { Text(loader.id) })
                    }
                }
                Row(horizontalArrangement = pad) {
                    FilterChip(snapshots, { snapshots = !snapshots }, { Text(stringResource(R.string.snapshots)) })
                    FilterChip(old, { old = !old }, { Text(stringResource(R.string.old_versions)) })
                }
                Row(horizontalArrangement = pad) {
                    Button(vm::loadVersions, enabled = !state.busy) { Text(stringResource(R.string.load_versions)) }
                    OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text(stringResource(R.string.import_modpack)) }
                }
                OutlinedButton({ optiFinePicker.launch(arrayOf("*/*")) }, enabled = !state.busy) {
                    Text(stringResource(R.string.install_optifine))
                }
                Text(stringResource(R.string.optifine_note), style = MaterialTheme.typography.bodySmall)
                RustEditionButton()
                HorizontalDivider()
                OutlinedTextField(packQuery, { packQuery = it },
                    label = { Text(stringResource(R.string.search_modpacks)) }, modifier = Modifier.fillMaxWidth())
                Button({ vm.searchModpacks(packQuery) }, enabled = !state.busy) {
                    Text(stringResource(R.string.search))
                }
                if (shown.isNotEmpty()) Text(stringResource(R.string.tap_version))
            }
        }
        items(state.packs, key = { "pack-" + it.id }) { pack ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(pack.title, style = MaterialTheme.typography.titleMedium)
                    Text(pack.description)
                    TextButton({ vm.installModpack(pack) }, enabled = !state.busy) {
                        Text(stringResource(R.string.install))
                    }
                }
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
    var doomed by remember { mutableStateOf<File?>(null) }
    doomed?.let { file -> ConfirmDelete(file.name, { doomed = null }) { vm.deleteContent(file) } }
    var selected by rememberSaveable { mutableStateOf("") }
    var typeName by rememberSaveable { mutableStateOf(ContentType.MODS.name) }
    var query by rememberSaveable { mutableStateOf("") }
    var curse by rememberSaveable { mutableStateOf(false) }
    val type = ContentType.valueOf(typeName)
    val instance = state.instances.firstOrNull { it.name == selected }
    // The two sites number their projects differently, so stars are kept apart.
    val kind = type.name + if (type == ContentType.WORLDS || (type == ContentType.MODS && curse)) ":curse" else ""
    val starred = remember(kind, state.favouriteChange) { vm.favouriteIds(kind) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importContent(it)
    }
    var saving by rememberSaveable { mutableStateOf("") }
    val zipSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.saveContent(File(saving), it)
    }
    val pictureSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        if (it != null) vm.saveContent(File(saving), it)
    }
    var askFriends by remember { mutableStateOf(false) }
    if (askFriends && instance != null) {
        AlertDialog(
            onDismissRequest = { askFriends = false },
            title = { Text(stringResource(R.string.play_with_friends)) },
            text = { Text(stringResource(R.string.friends_explained)) },
            confirmButton = {
                TextButton({ askFriends = false; vm.installFriendsMod(instance) }) {
                    Text(stringResource(R.string.install))
                }
            },
            dismissButton = { TextButton({ askFriends = false }) { Text(stringResource(R.string.cancel)) } })
    }
    LaunchedEffect(selected, typeName, instance != null) {
        instance?.let { vm.showContent(it, type) }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = pad) {
        item {
            Column(verticalArrangement = pad) {
                Text(stringResource(R.string.instance_label))
                state.instances.forEach {
                    FilterChip(selected == it.name, { selected = it.name; vm.clearResults() }, { Text(it.name) })
                }
                ContentType.values().toList().chunked(2).forEach { pair ->
                    Row(horizontalArrangement = pad) {
                        pair.forEach { FilterChip(type == it, { typeName = it.name; vm.clearResults() }, { Text(it.title) }) }
                    }
                }
                if (type == ContentType.MODS) {
                    OutlinedButton({ askFriends = true }, enabled = instance != null && !state.busy) {
                        Text(stringResource(R.string.play_with_friends))
                    }
                }
                Row(horizontalArrangement = pad) {
                    OutlinedButton({ picker.launch(arrayOf("*/*")) },
                        enabled = instance != null && !state.busy) { Text(stringResource(R.string.import_file)) }
                    if (type == ContentType.MODS) {
                        OutlinedButton({ instance?.let { vm.updateInstalledMods(it) } },
                            enabled = instance != null && !state.busy) { Text(stringResource(R.string.update_mods)) }
                    }
                }
            }
        }
        if (instance != null) {
            items(state.content, key = { it.path }) { file ->
                Row(Modifier.fillMaxWidth()) {
                    if (type == ContentType.SCREENSHOTS) Thumbnail(file)
                    Text(file.name, Modifier.weight(1f))
                    if (type == ContentType.WORLDS && file.isDirectory) {
                        TextButton({ saving = file.path; zipSaver.launch(file.name + ".zip") }) {
                            Text(stringResource(R.string.export))
                        }
                    }
                    if (type == ContentType.SCREENSHOTS && file.isFile) {
                        TextButton({ saving = file.path; pictureSaver.launch(file.name) }) {
                            Text(stringResource(R.string.save))
                        }
                    }
                    if (type == ContentType.MODS) {
                        TextButton({ vm.toggleContent(file) }) {
                            Text(stringResource(if (file.name.endsWith(".disabled")) R.string.enable else R.string.disable))
                        }
                    }
                    TextButton({ doomed = file }) { Text(stringResource(R.string.delete)) }
                }
            }
        }
        if (type != ContentType.SCREENSHOTS) {
            item {
                Column(verticalArrangement = pad) {
                    HorizontalDivider()
                    if (type == ContentType.SHADERS) Text(stringResource(R.string.shader_note))
                    if (type == ContentType.WORLDS) Text("CurseForge")
                    if (type == ContentType.MODS) Row(horizontalArrangement = pad) {
                        FilterChip(!curse, { curse = false; vm.clearResults() }, { Text("Modrinth") })
                        FilterChip(curse, { curse = true; vm.clearResults() }, { Text("CurseForge") })
                    }
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.search_mods)) },
                        modifier = Modifier.fillMaxWidth())
                    Button({ instance?.let {
                        if (type == ContentType.MODS) vm.searchMods(it, query, curse)
                        else if (type == ContentType.WORLDS) vm.searchWorlds(it, query)
                        else vm.searchPacks(it, query, packKind(type))
                    } },
                        enabled = instance != null && !state.busy) { Text(stringResource(R.string.search)) }
                    TextButton({ vm.showFavourites(kind) }, enabled = starred.isNotEmpty()) {
                        Text("★ " + stringResource(R.string.favourites))
                    }
                }
            }
            items(state.projects, key = { "project-" + it.id }) { project ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(project.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton({ vm.toggleFavouriteProject(kind, project) }) {
                                Text(if (project.id in starred) "★" else "☆")
                            }
                        }
                        Text(project.description)
                        TextButton({ instance?.let {
                            if (type == ContentType.MODS) vm.installMod(it, project, curse)
                            else if (type == ContentType.WORLDS) vm.installWorld(it, project)
                            else vm.installPack(it, project, type)
                        } },
                            enabled = instance != null && !state.busy) { Text(stringResource(R.string.install)) }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountsScreen(state: LauncherState, vm: LauncherViewModel) {
    var offlineName by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // deliberately not saved
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = pad) {
        state.accounts.forEachIndexed { index, account ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(horizontalArrangement = pad) {
                        SkinHead(account, state.skinVersion, vm)
                        Text(account.name, style = MaterialTheme.typography.titleMedium)
                    }
                    Text((if (account.microsoft) "Microsoft" else account.server.ifEmpty { stringResource(R.string.offline) }) + if (index == 0) " (${stringResource(R.string.selected)})" else "")
                    Row {
                        TextButton({ vm.selectAccount(account) }) { Text(stringResource(R.string.select)) }
                        TextButton({ vm.removeAccount(account) }) { Text(stringResource(R.string.remove)) }
                    }
                    SkinButtons(account, state, vm)
                }
            }
        }
        OutlinedTextField(state.clientId, vm::setClientId, label = { Text(stringResource(R.string.client_id)) },
            modifier = Modifier.fillMaxWidth())
        Button(vm::signIn, enabled = !state.busy) { Text(stringResource(R.string.sign_in_microsoft)) }
        HorizontalDivider()
        OutlinedTextField(offlineName, { offlineName = it }, label = { Text(stringResource(R.string.offline_name)) },
            modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.offline_limits))
        OutlinedButton({ vm.addOffline(offlineName) }) { Text(stringResource(R.string.add_offline)) }
        HorizontalDivider()
        Text(stringResource(R.string.third_party))
        Row(horizontalArrangement = pad) {
            AssistChip({ server = "https://authserver.ely.by/api/authlib-injector" }, { Text("Ely.by") })
            AssistChip({ server = "https://littleskin.cn/api/yggdrasil" }, { Text("LittleSkin") })
        }
        OutlinedTextField(server, { server = it }, label = { Text(stringResource(R.string.server_address)) },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.email_or_name)) },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.password)) },
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.password_warning))
        OutlinedButton({ vm.signInServer(server, user, password); password = "" },
            enabled = !state.busy && server.isNotBlank()) { Text(stringResource(R.string.sign_in_server)) }
    }
}

@Composable
private fun SkinButtons(account: Account, state: LauncherState, vm: LauncherViewModel) {
    val offline = !account.microsoft && account.server.isEmpty()
    var slim by remember { mutableStateOf(false) }
    val skinPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            if (offline) vm.setOfflinePicture(account, it, cape = false, slim = slim)
            else vm.changeSkin(account, it, slim)
        }
    }
    val capePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.setOfflinePicture(account, it, cape = true, slim = slim)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = pad) {
        FilterChip(slim, { slim = !slim }, { Text(stringResource(R.string.slim_arms)) })
        TextButton({ skinPicker.launch(arrayOf("image/png")) }, enabled = !state.busy) {
            Text(stringResource(R.string.change_skin))
        }
        if (offline) {
            TextButton({ capePicker.launch(arrayOf("image/png")) }, enabled = !state.busy) {
                Text(stringResource(R.string.add_cape))
            }
            TextButton({ vm.clearOfflinePictures(account) }, enabled = !state.busy) {
                Text(stringResource(R.string.reset))
            }
        } else if (account.microsoft) {
            TextButton({ vm.loadCapes(account) }, enabled = !state.busy) {
                Text(stringResource(R.string.choose_cape))
            }
        }
    }
    if (offline) Text(stringResource(R.string.offline_skin_note), style = MaterialTheme.typography.bodySmall)
    if (state.capeAccount?.uuid == account.uuid && account.microsoft) CapeDialog(state.capes, vm)
}

@Composable
private fun CapeDialog(capes: List<Cape>, vm: LauncherViewModel) {
    AlertDialog(
        onDismissRequest = vm::closeCapes,
        title = { Text(stringResource(R.string.choose_cape)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (capes.isEmpty()) Text(stringResource(R.string.no_capes))
                capes.forEach { cape ->
                    FilterChip(cape.active, { vm.chooseCape(cape.id) }, { Text(cape.name) })
                }
                if (capes.any { it.active }) {
                    TextButton({ vm.chooseCape(null) }) { Text(stringResource(R.string.hide_cape)) }
                }
            }
        },
        confirmButton = { TextButton(vm::closeCapes) { Text(stringResource(R.string.close)) } },
    )
}

/** The 8x8 face from the skin, with the hat layer on top. Tap it for the whole player in 3D. */
@Composable
private fun SkinHead(account: Account, version: Int, vm: LauncherViewModel) {
    var full by remember(account.uuid, account.server, version) { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf(false) }
    val head by produceState<ImageBitmap?>(null, account.uuid, account.server, version) {
        value = vm.skin(account)?.let { bytes ->
            val skin = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@let null
            if (skin.width < 64 || skin.height < 32) return@let null
            full = skin
            val scale = skin.width / 64
            val face = Bitmap.createBitmap(8 * scale, 8 * scale, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(face)
            val target = Rect(0, 0, face.width, face.height)
            for (x in intArrayOf(8, 40)) {
                canvas.drawBitmap(skin, Rect(x * scale, 8 * scale, (x + 8) * scale, 16 * scale), target, null)
            }
            face.asImageBitmap()
        }
    }
    head?.let {
        Image(it, contentDescription = "Skin of ${account.name}",
            modifier = Modifier.size(32.dp).clickable { preview = true }, filterQuality = FilterQuality.None)
    }
    full?.let { if (preview) SkinPreview(account.name, it) { preview = false } }
}

@Composable
fun SettingsBar(state: LauncherState, vm: LauncherViewModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.exportLogs(it)
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.backup(it)
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.restore(it)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.setBackground(it)
    }
    Row(Modifier.padding(horizontal = 16.dp)) {
        TextButton({ backgroundPicker.launch(arrayOf("image/*")) }, enabled = !state.busy) {
            Text(stringResource(R.string.choose_background))
        }
        if (state.background != 0L) {
            TextButton(vm::removeBackground) { Text(stringResource(R.string.remove_background)) }
        }
    }
    val pointerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.setPointer(it)
    }
    Row(Modifier.padding(horizontal = 16.dp).horizontalScroll(rememberScrollState())) {
        TextButton({ pointerPicker.launch(arrayOf("image/png")) }, enabled = !state.busy) {
            Text(stringResource(R.string.choose_pointer))
        }
        TextButton(vm::removePointer) { Text(stringResource(R.string.reset)) }
    }
    var controls by remember { mutableStateOf(false) }
    TextButton({ controls = true }, Modifier.padding(horizontal = 16.dp)) { Text(stringResource(R.string.edit_controls)) }
    if (controls) ControlsEditor(vm) { controls = false }
    var gameSettings by remember { mutableStateOf(false) }
    TextButton({ gameSettings = true }, Modifier.padding(horizontal = 16.dp)) {
        Text(stringResource(R.string.game_settings))
    }
    if (gameSettings) GameSettingsDialog(state.gameOptions, vm::setGameOptions) { gameSettings = false }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = pad) {
        listOf("system", "light", "dark").forEach {
            FilterChip(state.theme == it, { vm.setTheme(it) }, {
                Text(when (it) {
                    "light" -> stringResource(R.string.theme_light)
                    "dark" -> stringResource(R.string.theme_dark)
                    else -> stringResource(R.string.theme_system)
                })
            })
        }
    }
    Row(Modifier.padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = pad) {
        FilterChip(state.accent == "", { vm.setAccent("") }, { Text(stringResource(R.string.phone_colours)) })
        // A dot in the colour says which is which in any language.
        accents.forEach { (name, color) ->
            FilterChip(state.accent == name, { vm.setAccent(name) }, { Text("●", color = color) })
        }
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = pad) {
        FilterChip(state.mirror == Mirror.BMCLAPI,
            { vm.setMirror(if (state.mirror == Mirror.BMCLAPI) Mirror.OFFICIAL else Mirror.BMCLAPI) },
            { Text(stringResource(R.string.mirror)) })
        TextButton({ export.launch("mclauncher-logs.zip") }) { Text(stringResource(R.string.export_logs)) }
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = pad) {
        TextButton({ backup.launch("mclauncher-backup.zip") }) { Text(stringResource(R.string.back_up)) }
        TextButton({ restore.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.restore)) }
    }
    val links = LocalUriHandler.current
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = pad) {
        TextButton(vm::checkForUpdates, enabled = !state.busy) { Text(stringResource(R.string.check_updates)) }
        if (state.newRelease.isNotEmpty()) {
            TextButton({ links.openUri(RELEASES_PAGE + state.newRelease) }) { Text(stringResource(R.string.open_download)) }
        }
    }
    OutlinedTextField(state.curseKey, vm::setCurseKey, label = { Text(stringResource(R.string.curse_key)) },
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

private const val STARLING_SOURCE = "https://github.com/starling-client/starling"

/** Starts the Rust edition, in builds that include it (the :rust-edition module); else nothing. */
@Composable
private fun RustEditionButton() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val game = remember {
        Intent().setClassName(context, "io.github.juanluci.starling.LauncherActivity")
    }
    // False where this build was made without it.
    val included = remember { context.packageManager.resolveActivity(game, 0) != null }
    if (!included) return
    Button({ context.startActivity(game) }) { Text(stringResource(R.string.play_rust_edition)) }
    Text(stringResource(R.string.rust_edition_note), style = MaterialTheme.typography.bodySmall)
    TextButton({ uriHandler.openUri(STARLING_SOURCE) }) { Text(stringResource(R.string.rust_edition_source)) }
}
