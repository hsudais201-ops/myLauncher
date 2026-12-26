package dev.mclauncher.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The bottom-bar tabs, by position. */
object Tab {
    const val INSTALL = 1
    const val ACCOUNTS = 3
    const val SETTINGS = 4
}

/** What a new player still has to do before anything can be started. Gone once all is done. */
@Composable
fun SetupGuide(state: LauncherState, openTab: (Int) -> Unit) {
    val steps = listOf(
        Step("Add an account", state.accounts.isNotEmpty(), Tab.ACCOUNTS),
        Step("Install a Minecraft version", state.instances.isNotEmpty(), Tab.INSTALL),
        Step("Add a Java runtime", state.runtimes.isNotEmpty(), Tab.SETTINGS),
    )
    if (steps.all { it.done }) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Getting started", style = MaterialTheme.typography.titleMedium)
            steps.forEachIndexed { index, step ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${step.title}", Modifier.weight(1f))
                    if (step.done) Text("Done", color = MaterialTheme.colorScheme.primary)
                    else TextButton({ openTab(step.tab) }) { Text("Open") }
                }
            }
            Text("Java runtimes are not included. They must be Android builds, added by you.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

private class Step(val title: String, val done: Boolean, val tab: Int)
