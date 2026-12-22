package dev.mclauncher.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mclauncher.launch.LaunchFiles
import dev.mclauncher.runtime.JavaRuntime
import dev.mclauncher.runtime.RuntimeManager
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val runtimes: List<JavaRuntime> = emptyList(),
    val busy: Boolean = false,
    val message: String = "",
    val lastRun: String = "",
    val log: String = "",
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val manager = RuntimeManager(File(app.filesDir, "runtimes"), app.cacheDir)
    private val files = LaunchFiles(app)
    private val state = MutableStateFlow(UiState())
    val uiState = state.asStateFlow()

    fun refresh() {
        val status = if (files.status.isFile) files.status.readText() else ""
        val lastRun = when {
            status.isEmpty() -> ""
            status == "running" -> "Last run: process died without an exit code (crash)"
            else -> "Last run: exit code ${status.removePrefix("exit:")}"
        }
        val log = if (files.log.isFile) files.log.readLines().takeLast(100).joinToString("\n") else ""
        state.update { it.copy(runtimes = manager.list(), lastRun = lastRun, log = log) }
    }

    fun download(name: String, url: String, sha256: String) = task {
        manager.download(name, url.trim(), sha256, ::status)
    }

    fun import(name: String, uris: List<Uri>) = task {
        val resolver = getApplication<Application>().contentResolver
        manager.install(name, uris.map { uri ->
            { resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri") }
        }, ::status)
    }

    fun delete(runtime: JavaRuntime) = task { manager.delete(runtime) }

    private fun status(message: String) = state.update { it.copy(message = message) }

    private fun task(block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = "Working...") }
        viewModelScope.launch {
            val message = try {
                block()
                "Done"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            state.update { it.copy(busy = false, message = message) }
            refresh()
        }
    }
}
