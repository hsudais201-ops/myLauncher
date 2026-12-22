package dev.mclauncher.app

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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.mclauncher.launch.GameActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { LauncherTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@Composable
private fun LauncherTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun App(vm: LauncherViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    val tabs = listOf("Play", "Install", "Mods", "Accounts", "Java")
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(tab == index, { tab = index }, icon = {}, label = { Text(title) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(vm::cancel) { Text("Cancel") }
            }
            if (state.message.isNotEmpty()) Text(state.message, Modifier.padding(horizontal = 16.dp))
            when (tab) {
                0 -> InstancesScreen(state, vm)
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
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Java runtimes", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(url, { url = it }, label = { Text("Archive URL (.tar.xz)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sha, { sha = it }, label = { Text("SHA-256") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ vm.download(name, url, sha) }, enabled = !state.busy) { Text("Download") }
            OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("Import files") }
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
                        TextButton({ vm.delete(runtime) }) { Text("Delete") }
                    }
                }
            }
        }

        if (state.lastRun.isNotEmpty()) Text(state.lastRun, style = MaterialTheme.typography.titleMedium)
        SelectionContainer {
            Text(state.log, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}
