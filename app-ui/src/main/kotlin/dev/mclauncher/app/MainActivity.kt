package dev.mclauncher.app

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mclauncher.launch.GameActivity
import dev.mclauncher.launch.GraphicsTestActivity
import java.io.File
import java.io.IOException
import java.util.jar.JarFile

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: LauncherViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()
            LauncherTheme(state.theme, state.accent) { Surface(Modifier.fillMaxSize()) { App(vm) } }
        }
    }
}

/** The colours the player can pick instead of the phone's own. */
internal val accents = mapOf(
    "green" to Color(0xFF2E7D32), "blue" to Color(0xFF1565C0), "purple" to Color(0xFF6A1B9A),
    "orange" to Color(0xFFE65100), "red" to Color(0xFFC62828),
)

/** A scheme around [color]: lightened for dark screens, and as it is for light ones. */
private fun accented(color: Color, dark: Boolean): ColorScheme {
    val main = if (dark) lerp(color, Color.White, 0.5f) else color
    val onMain = if (dark) lerp(color, Color.Black, 0.6f) else Color.White
    val soft = if (dark) lerp(color, Color.Black, 0.4f) else lerp(color, Color.White, 0.8f)
    val onSoft = if (dark) lerp(color, Color.White, 0.85f) else lerp(color, Color.Black, 0.6f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(primary = main, onPrimary = onMain, primaryContainer = soft, onPrimaryContainer = onSoft,
        secondaryContainer = soft, onSecondaryContainer = onSoft)
}

@Composable
private fun LauncherTheme(theme: String, accent: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = theme == "dark" || (theme == "system" && isSystemInDarkTheme())
    val chosen = accents[accent]
    val colors = when {
        chosen != null -> accented(chosen, dark)
        Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Decoded no larger than a phone screen needs. */
private fun loadBackground(file: File): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}

@Composable
private fun App(vm: LauncherViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf(R.string.play, R.string.tab_install, R.string.tab_mods, R.string.tab_accounts, R.string.tab_settings).map { stringResource(it) }
    // Over a chosen picture the screen is only partly covered, so that text stays readable.
    val filesDir = LocalContext.current.filesDir
    val picture = remember(state.background) {
        if (state.background == 0L) null else loadBackground(File(filesDir, "background"))
    }
    if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    val screen = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = if (picture == null) screen else screen.copy(alpha = 0.8f),
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(tab == index, { tab = index }, icon = {}, label = { Text(title) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // The launcher's native parts are built for 64-bit ARM only.
            if ("arm64-v8a" !in Build.SUPPORTED_ABIS) {
                Text(stringResource(R.string.wrong_processor), Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.error)
            }
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(vm::cancel) { Text(stringResource(R.string.cancel)) }
            }
            if (state.message.isNotEmpty()) Text(state.message, Modifier.padding(horizontal = 16.dp))
            when (tab) {
                0 -> InstancesScreen(state, vm) { tab = it }
                1 -> InstallScreen(state, vm)
                2 -> ModsScreen(state, vm)
                3 -> AccountsScreen(state, vm)
                else -> {
                    SettingsBar(state, vm)
                    RuntimeScreen()
                }
            }
        }
    }
}

@Composable
private fun RuntimeScreen(vm: MainViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("jre-17") }
    var url by rememberSaveable { mutableStateOf("") }
    var sha by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) vm.import(name, it)
    }
    var jarHome by rememberSaveable { mutableStateOf("") }
    var jarError by remember { mutableStateOf("") }
    val jarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && jarHome.isNotEmpty()) {
            try {
                val jar = File(context.cacheDir, "user.jar")
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open file")
                input.use { source -> jar.outputStream().use { source.copyTo(it) } }
                val mainClass = JarFile(jar).use { it.manifest?.mainAttributes?.getValue("Main-Class") }
                    ?: throw IOException("This JAR has no Main-Class")
                jarError = ""
                context.startActivity(GameActivity.jarIntent(context, File(jarHome), jar, mainClass))
            } catch (e: IOException) {
                jarError = "Error: ${e.message}"
            }
        }
    }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.java_runtimes), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.archive_url)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sha, { sha = it }, label = { Text("SHA-256") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ vm.download(name, url, sha) }, enabled = !state.busy) { Text(stringResource(R.string.download)) }
            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text(stringResource(R.string.import_files)) }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.message.isNotEmpty()) Text(state.message)

        state.runtimes.forEach { runtime ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${runtime.name}: Java ${runtime.majorVersion} (${runtime.arch})")
                    fun run(vararg args: String) =
                        context.startActivity(GameActivity.intent(context, runtime.home, args.toList()))
                    Row {
                        TextButton({ run() }) { Text("Run probe") }
                        TextButton({ run("exit", "3") }) { Text("Exit 3") }
                        TextButton({ run("throw") }) { Text("Throw") }
                        TextButton({ vm.delete(runtime) }) { Text(stringResource(R.string.delete)) }
                    }
                    TextButton({
                        jarHome = runtime.home.path
                        jarPicker.launch(arrayOf("*/*"))
                    }) { Text(stringResource(R.string.run_jar)) }
                }
            }
        }

        Text(stringResource(R.string.jar_warning))
        if (jarError.isNotEmpty()) Text(jarError, color = MaterialTheme.colorScheme.error)
        if (state.lastRun.isNotEmpty()) Text(state.lastRun, style = MaterialTheme.typography.titleMedium)
        OutlinedButton({ context.startActivity(Intent(context, GraphicsTestActivity::class.java)) }) {
            Text(stringResource(R.string.test_graphics))
        }
        var showLogs by rememberSaveable { mutableStateOf(false) }
        OutlinedButton({ showLogs = true }) { Text(stringResource(R.string.view_logs)) }
        if (showLogs) LogsDialog { showLogs = false }
    }
}
