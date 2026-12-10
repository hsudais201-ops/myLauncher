package com.mflegend.flamelauncher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.mflegend.flamelauncher.catalog.MojangVersionCatalogClient
import com.mflegend.flamelauncher.catalog.MojangVersion
import com.mflegend.flamelauncher.catalog.MojangVersionDetails

private val FlameOrange = Color(0xFFFF6B35)
private val Night = Color(0xFF111318)
private val Panel = Color(0xFF1B1F27)

private enum class LauncherPage(val label: String) {
    HOME("Home"),
    VERSIONS("Versions"),
    LIBRARY("Game library"),
    PROFILES("Profiles"),
    MODS("Mods & packs"),
    RUNTIME("Java runtime"),
    SETTINGS("Settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FlameLauncherApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlameLauncherApp() {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("flame_launcher", 0) }
    var darkTheme by rememberSaveable {
        mutableStateOf(preferences.getBoolean("dark_theme", true))
    }
    var selectedPage by rememberSaveable { mutableStateOf(LauncherPage.HOME) }
    var gameTreeUri by rememberSaveable {
        mutableStateOf(preferences.getString("game_tree_uri", null))
    }
    var showAbout by remember { mutableStateOf(false) }
    val drawerState = androidx.compose.material3.rememberDrawerState(
        initialValue = androidx.compose.material3.DrawerValue.Closed
    )
    val scope = rememberCoroutineScope()

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            preferences.edit().putString("game_tree_uri", uri.toString()).apply()
            gameTreeUri = uri.toString()
        }
    }

    val colors = if (darkTheme) {
        darkColorScheme(
            primary = FlameOrange,
            secondary = Color(0xFFFFB08F),
            background = Night,
            surface = Panel
        )
    } else {
        lightColorScheme(
            primary = Color(0xFFB6421A),
            secondary = Color(0xFF7D3219)
        )
    }

    MaterialTheme(colorScheme = colors) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet {
                    Text(
                        "FLAME LAUNCHER",
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LauncherPage.entries.forEach { page ->
                        NavigationDrawerItem(
                            label = { Text(page.label) },
                            selected = selectedPage == page,
                            onClick = {
                                selectedPage = page
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        "Minecraft: Java Edition on Android",
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Flame Launcher", fontWeight = FontWeight.Bold)
                                Text(
                                    selectedPage.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.ViewList, contentDescription = "Open navigation")
                            }
                        },
                        actions = {
                            IconButton(onClick = { showAbout = true }) {
                                Icon(Icons.Default.SportsEsports, contentDescription = "About Flame Launcher")
                            }
                        }
                    )
                }
            ) { padding ->
                Surface(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when (selectedPage) {
                        LauncherPage.HOME -> HomeScreen(
                            gameTreeUri = gameTreeUri,
                            onChooseFolder = { folderPicker.launch(null) },
                            onOpenVersions = { selectedPage = LauncherPage.VERSIONS }
                        )
                        LauncherPage.VERSIONS -> VersionsScreen()
                        LauncherPage.LIBRARY -> FeatureScreen(
                            "Game library",
                            "Browse versions, assets, saves, mods, resource packs and screenshots.",
                            "The library will use the selected Android document tree. No broad storage permission is requested."
                        )
                        LauncherPage.PROFILES -> FeatureScreen(
                            "Installation profiles",
                            "Keep versions, settings and game directories isolated from one another.",
                            "Profile storage and switching will be added after the game-file repository."
                        )
                        LauncherPage.MODS -> FeatureScreen(
                            "Mods & resource packs",
                            "Manage Fabric/Forge mods, resource packs, worlds and skins.",
                            "Content management will be connected to real game files in a later stage."
                        )
                        LauncherPage.RUNTIME -> FeatureScreen(
                            "Java runtime",
                            "Inspect and manage a compatible Android Java runtime for Minecraft Java.",
                            "Importing a runtime does not prove it can execute on Android. Runtime compatibility must be validated separately."
                        )
                        LauncherPage.SETTINGS -> SettingsScreen(
                            darkTheme = darkTheme,
                            onThemeChanged = {
                                darkTheme = it
                                preferences.edit().putBoolean("dark_theme", it).apply()
                            },
                            gameTreeUri = gameTreeUri,
                            onChooseFolder = { folderPicker.launch(null) },
                            onClearFolder = {
                                gameTreeUri?.let { saved ->
                                    runCatching {
                                        context.contentResolver.releasePersistableUriPermission(
                                            Uri.parse(saved),
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                        )
                                    }
                                }
                                preferences.edit().remove("game_tree_uri").apply()
                                gameTreeUri = null
                            },
                            onAbout = { showAbout = true }
                        )
                    }
                }
            }
        }

        if (showAbout) {
            AlertDialog(
                onDismissRequest = { showAbout = false },
                title = { Text("Flame Launcher") },
                text = {
                    Text(
                        "An Android-first Minecraft: Java Edition launcher by MFLegend. " +
                            "Gameplay is not enabled until the Java runtime, native graphics/input/audio " +
                            "integration, authentication and device tests are complete."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { showAbout = false }) { Text("Close") }
                }
            )
        }
    }
}

@Composable
private fun HomeScreen(
    gameTreeUri: String?,
    onChooseFolder: () -> Unit,
    onOpenVersions: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("READY WHEN YOU ARE", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        Text("Your Minecraft,\nyour setup.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
        Text(
            "Manage Minecraft Java installations from one Android app. The launcher will only enable Play when every compatibility check passes.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Minecraft: Java Edition", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Game launch is locked while the Android runtime and native integrations are under development.")
                Button(onClick = onOpenVersions, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Archive, contentDescription = null)
                    Text("  Explore versions")
                }
            }
        }
        StatusCard("Game folder", gameTreeUri?.let { "Selected" } ?: "Not selected")
        StatusCard("Java runtime", "Not verified")
        StatusCard("Game launch", "Unavailable — compatibility work pending")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("First setup step", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Choose a folder where Flame Launcher can store Minecraft files.")
                Button(onClick = onChooseFolder) {
                    Icon(Icons.Default.Folder, contentDescription = null)
                    Text("  Choose game folder")
                }
            }
        }
    }
}

@Composable
private fun StatusCard(title: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FeatureScreen(title: String, description: String, status: String) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Development status", style = MaterialTheme.typography.titleMedium)
                Text(status)
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    darkTheme: Boolean,
    onThemeChanged: (Boolean) -> Unit,
    gameTreeUri: String?,
    onChooseFolder: () -> Unit,
    onClearFolder: () -> Unit,
    onAbout: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Dark theme", fontWeight = FontWeight.SemiBold)
                    Text("Use the dark Flame appearance.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = darkTheme, onCheckedChange = onThemeChanged)
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Minecraft game folder", style = MaterialTheme.typography.titleMedium)
                Text(
                    gameTreeUri ?: "No folder selected. Choose a folder through Android's system picker.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onChooseFolder) { Text(if (gameTreeUri == null) "Choose folder" else "Change") }
                    if (gameTreeUri != null) TextButton(onClick = onClearFolder) { Text("Forget") }
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("About", style = MaterialTheme.typography.titleMedium)
                Text("Flame Launcher • 0.1.0 • MFLegend")
                TextButton(onClick = onAbout) { Text("Compatibility and project status") }
            }
        }
    }
}


@Composable
private fun VersionsScreen() {
    val client = remember { MojangVersionCatalogClient() }
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf(emptyList<MojangVersion>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedVersion by remember { mutableStateOf<MojangVersion?>(null) }
    var selectedDetails by remember { mutableStateOf<MojangVersionDetails?>(null) }
    var detailsLoading by remember { mutableStateOf(false) }
    var detailsError by remember { mutableStateOf<String?>(null) }

    val refresh: suspend () -> Unit = {
        loading = true
        error = null
        try {
            versions = client.fetchVersions()
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load the official version catalog."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Minecraft versions", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Official Minecraft: Java Edition releases and snapshots from Mojang's version manifest.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { scope.launch { refresh() } }, enabled = !loading) {
                Text(if (loading) "Refreshing…" else "Refresh catalog")
            }
            if (loading) CircularProgressIndicator()
        }
        if (error != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Catalog unavailable: $error",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        if (!loading && versions.isEmpty() && error == null) {
            Text("No versions loaded yet.")
        }
        versions.take(40).forEach { version ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    selectedVersion = version
                    selectedDetails = null
                    detailsError = null
                    scope.launch {
                        detailsLoading = true
                        try {
                            selectedDetails = client.fetchVersionDetails(version)
                        } catch (failure: Exception) {
                            detailsError = failure.message ?: "Could not validate version metadata."
                        } finally {
                            detailsLoading = false
                        }
                    }
                }
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(version.id, fontWeight = FontWeight.SemiBold)
                        Text(version.releaseTime.take(10), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(version.type.replace('_', ' '), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (selectedVersion != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Selected version: ${selectedVersion?.id}", style = MaterialTheme.typography.titleMedium)
                    when {
                        detailsLoading -> Text("Validating official version metadata…")
                        detailsError != null -> Text(
                            "Metadata validation failed: $detailsError",
                            color = MaterialTheme.colorScheme.error
                        )
                        selectedDetails != null -> {
                            Text("Metadata validated")
                            Text("Main class: ${selectedDetails?.mainClass}")
                            Text("Client JAR: ${selectedDetails?.clientJarSize} bytes")
                            Text("Asset index: ${selectedDetails?.assetIndexId}")
                        }
                    }
                }
            }
        }
        if (versions.isNotEmpty()) {
            Text(
                "Select a version to validate its official metadata. Download and installation are not enabled yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
