package dev.mclauncher.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mclauncher.auth.Account
import dev.mclauncher.auth.AccountStore
import dev.mclauncher.auth.MicrosoftAuth
import dev.mclauncher.auth.offlineAccount
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Mirror
import dev.mclauncher.launch.LaunchFiles
import dev.mclauncher.mods.Loader
import dev.mclauncher.mods.Modrinth
import dev.mclauncher.mods.Mrpack
import dev.mclauncher.mods.Project
import dev.mclauncher.versions.GameFiles
import dev.mclauncher.versions.Instance
import dev.mclauncher.versions.InstanceStore
import dev.mclauncher.versions.LaunchArguments
import dev.mclauncher.versions.RemoteVersion
import dev.mclauncher.versions.Session
import dev.mclauncher.versions.VersionRepository
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LauncherState(
    val instances: List<Instance> = emptyList(),
    val versions: List<RemoteVersion> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val projects: List<Project> = emptyList(),
    val preview: String = "",
    val busy: Boolean = false,
    val message: String = "",
    val mirror: Mirror = Mirror.OFFICIAL,
    val clientId: String = "",
)

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(LauncherState(
        mirror = if (prefs.getBoolean("bmclapi", false)) Mirror.BMCLAPI else Mirror.OFFICIAL,
        clientId = prefs.getString("clientId", "").orEmpty()))
    val uiState = state.asStateFlow()

    private val downloader = Downloader { state.value.mirror }
    private val files = GameFiles(File(app.filesDir, "minecraft"))
    private val repository = VersionRepository(files, downloader)
    private val instances = InstanceStore(File(app.filesDir, "instances"))
    private val accounts = AccountStore(File(app.filesDir, "accounts.bin"))
    private var job: Job? = null

    val deviceRamMb: Int = ActivityManager.MemoryInfo().let {
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        (it.totalMem / (1024 * 1024)).toInt()
    }

    init { refresh() }

    fun refresh() = state.update { it.copy(instances = instances.list(), accounts = accounts.list()) }

    fun setMirror(mirror: Mirror) {
        prefs.edit().putBoolean("bmclapi", mirror == Mirror.BMCLAPI).apply()
        state.update { it.copy(mirror = mirror) }
    }

    fun setClientId(id: String) {
        prefs.edit().putString("clientId", id.trim()).apply()
        state.update { it.copy(clientId = id.trim()) }
    }

    fun cancel() { job?.cancel() }

    private fun status(message: String) = state.update { it.copy(message = message) }

    private fun task(block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = "Working...") }
        job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                status("Done")
            } catch (e: CancellationException) {
                status("Cancelled")
                throw e
            } catch (e: Exception) {
                status("Error: ${e.message}")
            } finally {
                state.update { it.copy(busy = false) }
                refresh()
            }
        }
    }

    fun loadVersions() = task {
        val list = repository.remoteVersions()
        state.update { it.copy(versions = list) }
    }

    /** Creates an instance and downloads its files. [loader] null means vanilla. */
    fun createInstance(name: String, minecraft: String, loader: Loader?) = task {
        if (instances.dir(name).exists()) throw IOException("\"$name\" already exists")
        val id = if (loader == null) minecraft else {
            val newest = loader.versions(minecraft).firstOrNull()
                ?: throw IOException("${loader.id} does not support $minecraft")
            loader.install(files, minecraft, newest)
        }
        repository.install(id, ::status)
        instances.create(Instance(name, id))
    }

    fun repair(instance: Instance) = task { repository.install(instance.versionId, ::status) }
    fun delete(instance: Instance) = task { instances.delete(instance.name) }
    fun rename(instance: Instance, to: String) = task { instances.rename(instance.name, to) }
    fun duplicate(instance: Instance, to: String) = task { instances.duplicate(instance.name, to) }
    fun save(instance: Instance) = task { instances.save(instance) }

    /** Shows the exact command. The game itself cannot start until the rendering bridge exists. */
    fun preview(instance: Instance) = task {
        var account = accounts.list().firstOrNull() ?: throw IOException("Add an account first")
        if (account.microsoft) {
            account = MicrosoftAuth(state.value.clientId).refresh(account)
            accounts.select(account)
        }
        val version = repository.resolve(instance.versionId)
        val command = LaunchArguments.build(version, files, instance, instances.gameDir(instance.name),
            Session(account.name, account.uuid, account.accessToken, account.userType))
        val text = "Needs Java ${version.javaMajor}\n\n" + command.redacted(account.accessToken)
        state.update { it.copy(preview = text) }
    }

    fun closePreview() = state.update { it.copy(preview = "") }

    fun addOffline(name: String) = task { accounts.select(offlineAccount(name.trim())) }
    fun selectAccount(account: Account) = task { accounts.select(account) }
    fun removeAccount(account: Account) = task { accounts.remove(account) }

    fun signIn() = task {
        val auth = MicrosoftAuth(state.value.clientId)
        val code = auth.start()
        status("Open ${code.verificationUri} and enter ${code.userCode}")
        accounts.select(auth.waitForLogin(code))
    }

    private fun minecraftVersion(instance: Instance): Pair<String, Loader?> {
        val json = org.json.JSONObject(files.versionJson(instance.versionId).readText())
        val parent = json.optString("inheritsFrom")
        val loader = Loader.values().firstOrNull { instance.versionId.startsWith("${it.id}-loader") }
        return (parent.ifEmpty { instance.versionId }) to loader
    }

    fun searchMods(instance: Instance, query: String) = task {
        val (minecraft, loader) = minecraftVersion(instance)
        if (loader == null) throw IOException("Pick a Fabric or Quilt instance")
        val found = Modrinth(downloader).search(query, minecraft, loader)
        state.update { it.copy(projects = found) }
    }

    fun installMod(instance: Instance, project: Project) = task {
        val (minecraft, loader) = minecraftVersion(instance)
        if (loader == null) throw IOException("Pick a Fabric or Quilt instance")
        val mods = File(instances.gameDir(instance.name), "mods")
        Modrinth(downloader).install(project.id, minecraft, loader, mods)
    }

    fun importPack(uri: Uri) = task {
        val app = getApplication<Application>()
        val temp = File.createTempFile("pack", ".mrpack", app.cacheDir)
        try {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open file")
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            val importer = Mrpack(downloader)
            val pack = importer.read(temp)
            val name = pack.name.replace(Regex("[^A-Za-z0-9 ._()-]"), "_").trim('.', ' ').take(48)
            if (instances.dir(name).exists()) throw IOException("\"$name\" already exists")
            val id = pack.loader?.install(files, pack.minecraft, pack.loaderVersion) ?: pack.minecraft
            repository.install(id, ::status)
            instances.create(Instance(name, id))
            try {
                importer.install(temp, instances.gameDir(name), ::status)
            } catch (e: Throwable) {
                instances.delete(name) // do not leave half a modpack behind
                throw e
            }
        } finally {
            temp.delete()
        }
    }

    fun exportLogs(uri: Uri) = task {
        val app = getApplication<Application>()
        val output = app.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot write file")
        ZipOutputStream(output).use { zip ->
            LaunchFiles(app).dir.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
