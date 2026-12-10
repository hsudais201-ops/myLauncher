package com.mflegend.flamelauncher

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FlameLauncherApp() }
    }
}

enum class LauncherDestination(val label: String, val description: String) {
    HOME("Home", "Your Minecraft launcher overview"),
    VERSIONS("Versions", "Browse and manage Minecraft versions"),
    LIBRARY("Game Library", "Manage your Minecraft game files"),
    PROFILES("Profiles", "Organize isolated game installations"),
    CONTENT("Mods & Packs", "Manage Minecraft mods and content packs"),
    RUNTIME("Java Runtime", "Review Android Java runtime readiness"),
    SETTINGS("Settings", "Configure Flame Launcher")
}

private val FlameColors = darkColorScheme(
    primary = Color(0xFFFF7138),
    secondary = Color(0xFFFFA477),
    background = Color(0xFF101116),
    surface = Color(0xFF1A1C23),
    onBackground = Color(0xFFF4F1EE),
    onSurface = Color(0xFFF4F1EE)
)

@Composable
fun FlameLauncherApp() {
    var selected by rememberSaveable { mutableStateOf(LauncherDestination.HOME.name) }
    val destination = LauncherDestination.valueOf(selected)

    MaterialTheme(colorScheme = FlameColors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    listOf(
                        LauncherDestination.HOME,
                        LauncherDestination.VERSIONS,
                        LauncherDestination.LIBRARY,
                        LauncherDestination.PROFILES,
                        LauncherDestination.CONTENT,
                        LauncherDestination.RUNTIME,
                        LauncherDestination.SETTINGS
                    ).forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { selected = item.name },
                            icon = { Text(item.label.take(1)) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Surface(
                modifier = Modifier.fillMaxSize().padding(padding),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("FLAME LAUNCHER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(destination.label, style = MaterialTheme.typography.headlineMedium)
                    Text(destination.description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
                        Row(modifier = Modifier.padding(20.dp)) {
                            Text(
                                "Minecraft: Java Edition",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                    Text(
                        "Foundation build · Game installation and launching are not enabled yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
