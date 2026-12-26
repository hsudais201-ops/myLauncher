package dev.mclauncher.app

import androidx.compose.ui.res.stringResource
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
        Step(stringResource(R.string.setup_account), state.accounts.isNotEmpty(), Tab.ACCOUNTS),
        Step(stringResource(R.string.setup_version), state.instances.isNotEmpty(), Tab.INSTALL),
        Step(stringResource(R.string.setup_java), state.runtimes.isNotEmpty(), Tab.SETTINGS),
    )
    if (steps.all { it.done }) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.getting_started), style = MaterialTheme.typography.titleMedium)
            steps.forEachIndexed { index, step ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${step.title}", Modifier.weight(1f))
                    if (step.done) Text(stringResource(R.string.done), color = MaterialTheme.colorScheme.primary)
                    else TextButton({ openTab(step.tab) }) { Text(stringResource(R.string.open)) }
                }
            }
            Text(stringResource(R.string.java_note),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

private class Step(val title: String, val done: Boolean, val tab: Int)
