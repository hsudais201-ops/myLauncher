package dev.mclauncher.app

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mclauncher.auth.Account
import dev.mclauncher.auth.AccountStore
import dev.mclauncher.auth.MicrosoftAuth
import dev.mclauncher.auth.YggdrasilAuth
import dev.mclauncher.auth.ensureAuthlibInjector
import dev.mclauncher.mods.ContentStore
import dev.mclauncher.mods.ContentType
import dev.mclauncher.mods.OptiFine
import dev.mclauncher.mods.CurseForge
import dev.mclauncher.mods.updateMods
import dev.mclauncher.runtime.RuntimeManager
import dev.mclauncher.runtime.JavaRuntime
import dev.mclauncher.runtime.managedFor
import dev.mclauncher.runtime.pickRuntime
import android.provider.OpenableColumns
import org.json.JSONObject
import dev.mclauncher.auth.offlineAccount
import dev.mclauncher.auth.Cape
import dev.mclauncher.auth.SkinStore
import dev.mclauncher.auth.ownedCapes
import dev.mclauncher.auth.readPicture
import dev.mclauncher.auth.wearCape
import dev.mclauncher.mods.Pack
import dev.mclauncher.launch.PlayTime
import dev.mclauncher.launch.GameOptions
import dev.mclauncher.launch.OfflineSkin
import dev.mclauncher.auth.savedIfUnreachable
import dev.mclauncher.auth.fetchSkin
import dev.mclauncher.auth.uploadSkin
import dev.mclauncher.input.ControlLayout
import dev.mclauncher.input.LayoutStore
import dev.mclauncher.mods.FileBrowser
import dev.mclauncher.mods.CursePack
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Mirror
import dev.mclauncher.launch.GameActivity
import dev.mclauncher.launch.GameStart
import dev.mclauncher.launch.MinecraftActivity
import dev.mclauncher.launch.LaunchFiles
import dev.mclauncher.launch.Logs
import dev.mclauncher.mods.Installers
import dev.mclauncher.mods.Loader
import dev.mclauncher.mods.Favourites
import dev.mclauncher.mods.Modrinth
import dev.mclauncher.mods.PackKind
import dev.mclauncher.mods.Mrpack
import dev.mclauncher.mods.Project
import dev.mclauncher.versions.GameFiles
import dev.mclauncher.versions.Instance
import dev.mclauncher.versions.Renderer
import dev.mclauncher.versions.InstanceStore
import dev.mclauncher.versions.LaunchArguments
import dev.mclauncher.versions.LaunchCommand
import dev.mclauncher.versions.ResolvedVersion
import dev.mclauncher.versions.glLibrary
import dev.mclauncher.versions.isArm64Library
import dev.mclauncher.versions.isPlayable
import dev.mclauncher.versions.usesLwjgl2
import dev.mclauncher.versions.preferOpenGl
import dev.mclauncher.versions.RemoteVersion
import dev.mclauncher.versions.Session
import dev.mclauncher.versions.VersionRepository
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    val curseKey: String = "",
    val theme: String = "system",
    val favouriteChange: Int = 0, // bumped so that stars redraw
    val accent: String = "", // empty: the phone's own colours where it has them
    val gameOptions: GameOptions = GameOptions(),
    val background: Long = 0, // when the background picture was chosen; 0 for none
    val content: List<File> = emptyList(),
    val runtimes: List<String> = emptyList(),
    val packs: List<Project> = emptyList(), // modpacks found on Modrinth
    val gameRunning: Boolean = false, // Play was refused because Java is still running
    val newRelease: String = "", // tag of a newer launcher release, once one was found
    val skinVersion: Int = 0, // bumped so that pictures reload
    val capeAccount: Account? = null, // set while choosing one of this account's capes
    val capes: List<Cape> = emptyList(),
)

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(LauncherState(
        mirror = if (prefs.getBoolean("bmclapi", false)) Mirror.BMCLAPI else Mirror.OFFICIAL,
        clientId = prefs.getString("clientId", "").orEmpty(),
        curseKey = prefs.getString("curseKey", "").orEmpty(),
        theme = prefs.getString("theme", "system").orEmpty(),
        accent = prefs.getString("accent", "").orEmpty(),
        gameOptions = GameOptions(
            prefs.getInt("resolution", 100), prefs.getInt("sensitivity", 100),
            prefs.getBoolean("joystick", false), prefs.getBoolean("hotbarTap", true),
            prefs.getBoolean("showFps", false), prefs.getBoolean("useCutout", false),
            prefs.getBoolean("sustainedPerformance", false), prefs.getBoolean("vibrate", false),
            prefs.getInt("holdMillis", 350), prefs.getInt("controllerSpeed", 100),
            prefs.getBoolean("invertY", false)).clamped(),
        background = File(app.filesDir, "background").lastModified()))
    val uiState = state.asStateFlow()

    private val downloader = Downloader { state.value.mirror }
    private val files = GameFiles(File(app.filesDir, "minecraft"))
    private val repository = VersionRepository(files, downloader)
    private val instances = InstanceStore(File(app.filesDir, "instances"))
    private val accounts = AccountStore(File(app.filesDir, "accounts.bin"))
    private val runtimes = RuntimeManager(File(app.filesDir, "runtimes"), app.cacheDir)
    private var shownContent: Pair<String, ContentType>? = null
    private var job: Job? = null

    val deviceRamMb: Int = ActivityManager.MemoryInfo().let {
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        (it.totalMem / (1024 * 1024)).toInt()
    }

    init { refresh() }

    fun refresh() = state.update {
        it.copy(instances = instances.list(), accounts = accounts.list(),
            runtimes = runtimes.list().map { runtime -> runtime.name },
            content = shownContent?.let { (name, type) -> store(name).list(type) }.orEmpty())
    }

    private fun store(instance: String) = ContentStore(instances.gameDir(instance))

    fun showContent(instance: Instance, type: ContentType) {
        shownContent = instance.name to type
        refresh()
    }

    fun toggleContent(file: File) = task { ContentStore(file.parentFile!!.parentFile!!).toggle(file) }
    fun deleteContent(file: File) = task { file.deleteRecursively() }

    fun importContent(uri: Uri) = task {
        val (instance, type) = shownContent ?: throw IOException(text(R.string.pick_instance_first))
        val app = getApplication<Application>()
        val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: throw IOException(text(R.string.cannot_read_name))
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
        input.use { store(instance).import(type, name, it, app.cacheDir) }
    }

    fun setCurseKey(key: String) {
        prefs.edit().putString("curseKey", key.trim()).apply()
        state.update { it.copy(curseKey = key.trim()) }
    }

    fun setGameOptions(options: GameOptions) {
        prefs.edit().putInt("resolution", options.resolution).putInt("sensitivity", options.sensitivity)
            .putBoolean("joystick", options.joystick).putBoolean("hotbarTap", options.hotbarTap)
            .putBoolean("showFps", options.showFps).putBoolean("useCutout", options.useCutout)
            .putBoolean("sustainedPerformance", options.sustainedPerformance)
            .putBoolean("vibrate", options.vibrate).putInt("holdMillis", options.holdMillis)
            .putInt("controllerSpeed", options.controllerSpeed).putBoolean("invertY", options.invertY).apply()
        state.update { it.copy(gameOptions = options) }
    }

    private val backgroundFile get() = File(getApplication<Application>().filesDir, "background")

    /** Keeps a copy, so the picture stays even if the original is moved. */
    fun setBackground(uri: Uri) = task {
        val app = getApplication<Application>()
        val temp = File(app.cacheDir, "background")
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
        input.use { source -> temp.outputStream().use { source.copyTo(it) } }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path, bounds)
        if (bounds.outWidth <= 0) throw IOException(text(R.string.not_a_picture))
        temp.copyTo(backgroundFile, overwrite = true)
        temp.delete()
        state.update { it.copy(background = backgroundFile.lastModified()) }
    }

    fun removeBackground() {
        backgroundFile.delete()
        state.update { it.copy(background = 0) }
    }

    fun playSeconds(instance: Instance) = PlayTime.seconds(instances.dir(instance.name))

    fun exportPack(instance: Instance, uri: Uri) = task(text(R.string.modpack_exported)) {
        val (minecraft, loader) = minecraftVersion(instance)
        val pack = Pack(instance.name, minecraft, loader, loader?.loaderVersion(instance.versionId, minecraft).orEmpty())
        val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException(text(R.string.cannot_open_file))
        out.use { Mrpack(downloader).export(instances.gameDir(instance.name), pack, it) }
    }

    fun setMirror(mirror: Mirror) {
        prefs.edit().putBoolean("bmclapi", mirror == Mirror.BMCLAPI).apply()
        state.update { it.copy(mirror = mirror) }
    }

    fun setClientId(id: String) {
        prefs.edit().putString("clientId", id.trim()).apply()
        state.update { it.copy(clientId = id.trim()) }
    }

    fun cancel() { job?.cancel() }

    private fun text(id: Int, vararg args: Any?): String = getApplication<Application>().getString(id, *args)

    private fun status(message: String) = state.update { it.copy(message = message) }

    /** Only when asked: the launcher never contacts GitHub by itself. */
    fun checkForUpdates() {
        if (state.value.busy) return
        var result = ""
        state.update { it.copy(busy = true, message = text(R.string.checking)) }
        job = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val current = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
                val tag = withContext(Dispatchers.IO) { newerRelease(releaseTags(), current) }
                state.update { it.copy(newRelease = tag.orEmpty()) }
                result = if (tag == null) text(R.string.no_newer_release, current) else text(R.string.newer_release, tag)
            } catch (e: CancellationException) {
                result = text(R.string.cancelled)
                throw e
            } catch (e: Exception) {
                result = text(R.string.error_message, e.message)
            } finally {
                state.update { it.copy(busy = false) }
                status(result)
            }
        }
    }

    /** Replaces the running task's success message when there is something to add. */
    private var successNote: String? = null

    private fun task(success: String = text(R.string.done), block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = text(R.string.working)) }
        successNote = null
        job = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                status(successNote ?: success)
            } catch (e: CancellationException) {
                status(text(R.string.cancelled))
                throw e
            } catch (e: Exception) {
                status(text(R.string.error_message, e.message))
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
            installLoader(loader, minecraft, newest)
        }
        repository.install(id, ::status)
        instances.create(Instance(name, id))
    }

    /** The player downloads the OptiFine jar; its own patcher is run on the game jar. */
    fun installOptiFine(uri: Uri, name: String) = task {
        if (instances.dir(name).exists()) throw IOException("\"$name\" already exists")
        val app = getApplication<Application>()
        val jar = File(app.cacheDir, "optifine.jar")
        try {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
            input.use { source -> jar.outputStream().use { source.copyTo(it) } }
            val info = OptiFine.read(jar)
            val vanilla = repository.install(info.minecraft, ::status)
            if (!vanilla.isPlayable) throw IOException(text(R.string.version_not_playable))
            val runtime = javaFor(vanilla.javaMajor)
            val patched = File(files.libraries, info.libraryPath)
            patched.parentFile?.mkdirs()
            patched.delete()
            status(text(R.string.running_installer, "OptiFine"))
            runInstaller(runtime.home, jar, OptiFine.PATCHER,
                listOf(files.clientJar(vanilla.jarId).absolutePath, jar.absolutePath, patched.absolutePath))
            if (!patched.isFile) throw IOException(text(R.string.installer_created_nothing, patched.name))
            OptiFine.install(files, jar, info)
            repository.install(info.versionId, ::status)
            instances.create(Instance(name, info.versionId))
        } finally {
            jar.delete()
        }
    }

    /** Returns the new version id. Call [VersionRepository.install] on it afterwards. */
    private suspend fun installLoader(loader: Loader, minecraft: String, loaderVersion: String): String {
        if (!loader.needsInstaller) return loader.installProfile(files, minecraft, loaderVersion)
        // The installer patches the vanilla client, so that has to be in place first.
        val vanilla = repository.install(minecraft, ::status)
        val runtime = javaFor(vanilla.javaMajor)
        status(text(R.string.downloading_installer, loader.id))
        val jar = File(getApplication<Application>().cacheDir, "${loader.id}-installer.jar")
        try {
            Installers.download(downloader, loader, minecraft, loaderVersion, jar)
            val installer = Installers.read(jar)
            if (installer.minecraft != minecraft) {
                throw IOException(text(R.string.installer_wrong_version, installer.minecraft, minecraft))
            }
            Installers.prepare(files)
            status(text(R.string.running_installer, loader.id))
            runInstaller(runtime.home, jar, installer.mainClass,
                listOf("--installClient", files.root.absolutePath))
            if (!files.versionJson(installer.versionId).isFile) {
                throw IOException(text(R.string.installer_created_nothing, installer.versionId))
            }
            return installer.versionId
        } finally {
            jar.delete()
        }
    }

    /** Runs the installer in the :game process and waits for its exit code. */
    private suspend fun runInstaller(javaHome: File, jar: File, mainClass: String, args: List<String>) {
        val app = getApplication<Application>()
        if (gamePid() != null) throw IOException(text(R.string.java_busy_wait))
        val result = LaunchFiles(app).status
        result.delete()
        val intent = GameActivity.jarIntent(app, javaHome, jar, mainClass,
            args, (deviceRamMb / 3).coerceIn(256, 1024))
        withContext(Dispatchers.Main) { app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        fun exitCode() = if (result.isFile) {
            result.readText().takeIf { it.startsWith("exit:") }?.removePrefix("exit:")?.toIntOrNull()
        } else null
        var started = false
        var waited = 0
        try {
            while (true) {
                delay(500)
                waited += 500
                val code = exitCode()
                if (code != null) {
                    if (code != 0) throw IOException(text(R.string.installer_failed, code))
                    break
                }
                if (gamePid() != null) {
                    started = true
                } else if (exitCode() == null) { // read again: it may have just finished
                    if (started) throw IOException(text(R.string.installer_died))
                    if (waited >= 20_000) throw IOException(text(R.string.java_did_not_start))
                }
            }
        } finally {
            // Also covers Cancel. A finished process is already on its way out.
            gamePid()?.let { android.os.Process.killProcess(it) }
        }
    }

    fun repair(instance: Instance) = task { repository.install(instance.versionId, ::status) }
    fun delete(instance: Instance) = task { instances.delete(instance.name) }
    fun duplicate(instance: Instance, to: String) = task { instances.duplicate(instance.name, to) }
    fun update(instance: Instance, edited: Instance) = task { instances.update(instance.name, edited) }

    private class Prepared(
        val account: Account,
        val version: ResolvedVersion,
        val command: LaunchCommand,
        val runtime: JavaRuntime?,
        /** No network: the saved Microsoft sign-in was used without renewing it. */
        val offline: Boolean,
        val skin: OfflineSkin?,
    )

    private fun offlineSkin(account: Account): OfflineSkin? {
        if (!isOffline(account) || !skins.hasAny(account.uuid) || !authlibJar.isFile) return null
        val store = File(getApplication<Application>().filesDir, "skins")
        return OfflineSkin(account.name, account.uuid, store, authlibJar)
    }

    /** Signs in again if needed and builds the launch command. */
    private suspend fun prepare(instance: Instance, lwjglJar: File?): Prepared {
        var account = accounts.list().firstOrNull() ?: throw IOException(text(R.string.add_account_first))
        var offline = false
        if (account.microsoft) {
            val renewed = savedIfUnreachable(account) { MicrosoftAuth(state.value.clientId).refresh(account) }
            account = renewed.first
            offline = renewed.second
            accounts.select(account)
        } else if (account.server.isNotEmpty()) {
            account = YggdrasilAuth(account.server).refresh(account)
            accounts.select(account)
        }
        val version = repository.resolve(instance.versionId)
        repository.ensureLogConfig(version)
        var command = LaunchArguments.build(version, files, instance, instances.gameDir(instance.name),
            Session(account.name, account.uuid, account.accessToken, account.userType), lwjglJar)
        // Point LWJGL at the Android builds packaged with the launcher.
        val nativeDir = getApplication<Application>().applicationInfo.nativeLibraryDir
        val extra = mutableListOf(
            "-Dorg.lwjgl.librarypath=$nativeDir",
            "-Dorg.lwjgl.glfw.libname=$nativeDir/libglfw.so",
            "-Dorg.lwjgl.sdl.libname=$nativeDir/libSDL3.so",
            "-Dorg.lwjgl.openal.libname=$nativeDir/libopenal.so",
            "-Dorg.lwjgl.freetype.libname=$nativeDir/libfreetype.so",
            "-Dorg.lwjgl.system.allocator=system",
        )
        val glLibrary = if (instance.renderer == Renderer.CUSTOM) {
            if (!customRenderer.isFile) throw IOException(text(R.string.no_custom_renderer))
            customRenderer.path
        } else {
            "$nativeDir/${version.glLibrary(instance.renderer)}"
        }
        extra += "-Dorg.lwjgl.opengl.libname=$glLibrary"
        if (account.server.isNotEmpty()) {
            val jar = ensureAuthlibInjector(downloader, authlibJar)
            extra += "-javaagent:${jar.path}=${account.server}"
        }
        command = command.copy(jvmArgs = extra + command.jvmArgs)
        return Prepared(account, version, command, pickRuntime(runtimes.list(), version.javaMajor, instance.runtime), offline,
            offlineSkin(account))
    }

    /**
     * The runtime for a version that needs Java [required]: the one [chosen] for the instance, else
     * an installed one of the matching version, else it is downloaded now. Versions the launcher has
     * no download for use any installed runtime that is new enough.
     */
    private suspend fun javaFor(required: Int, chosen: String = ""): JavaRuntime {
        val installed = runtimes.list()
        installed.firstOrNull { it.name == chosen }?.let { return it }
        val managed = managedFor(required)
        installed.firstOrNull { it.majorVersion == managed?.major }?.let { return it }
        val fallback = pickRuntime(installed, required, "")
        if (managed == null) return fallback ?: throw IOException(text(R.string.add_java_first, required))
        status(text(R.string.downloading_java, managed.major))
        return try {
            runtimes.download(managed, ::status)
        } catch (e: IOException) {
            // Offline: a newer runtime that is already there may still run it.
            fallback ?: throw e
        }
    }

    /** Shows the exact command. */
    fun preview(instance: Instance) = task {
        val prepared = prepare(instance, null)
        val java = prepared.runtime?.let { "${it.name} (Java ${it.majorVersion})" } ?: "downloaded when you press Play"
        val text = "Needs Java ${prepared.version.javaMajor}. Runtime: $java\n\n" +
            prepared.command.redacted(prepared.account.accessToken)
        state.update { it.copy(preview = text) }
    }

    fun play(instance: Instance) = task(text(R.string.game_started)) {
        val app = getApplication<Application>()
        val wanted = repository.resolve(instance.versionId)
        if (!wanted.isPlayable) {
            throw IOException(text(R.string.version_not_playable))
        }
        if (gamePid() != null) {
            state.update { it.copy(gameRunning = true) }
            throw IOException(text(R.string.java_busy_stop))
        }
        state.update { it.copy(gameRunning = false) }
        val jarName = if (wanted.usesLwjgl2) "lwjgl2.jar" else "lwjgl.jar"
        val jar = File(app.filesDir, jarName)
        try {
            app.assets.open(jarName).use { input -> jar.outputStream().use { input.copyTo(it) } }
        } catch (e: FileNotFoundException) {
            throw IOException(text(R.string.no_lwjgl))
        }
        val prepared = prepare(instance, jar)
        val runtime = javaFor(prepared.version.javaMajor, instance.runtime)
        if (!files.clientJar(prepared.version.jarId).isFile) throw IOException(text(R.string.files_missing))
        val (classpath, jvmArgs) = prepared.command.splitClasspath()
        val start = GameStart(runtime.home, jvmArgs, classpath, prepared.command.mainClass,
            prepared.command.gameArgs, instances.gameDir(instance.name),
            if (instance.renderer == Renderer.CUSTOM) customRenderer.path
            else prepared.version.glLibrary(instance.renderer),
            prepared.skin, state.value.gameOptions)
        prepared.version.preferOpenGl(instances.gameDir(instance.name))
        val intent = MinecraftActivity.intent(app, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        withContext(Dispatchers.Main) { app.startActivity(intent) }
        if (prepared.offline) successNote = text(R.string.started_offline)
    }

    private fun gamePid(): Int? {
        val app = getApplication<Application>()
        val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return manager.runningAppProcesses.orEmpty()
            .firstOrNull { it.processName == "${app.packageName}:game" }?.pid
    }

    /** For a game that hangs or was left running. Unsaved progress is lost. */
    fun stopGame() {
        gamePid()?.let { android.os.Process.killProcess(it) }
        state.update { it.copy(gameRunning = false, message = text(R.string.java_stopped)) }
    }

    fun closePreview() = state.update { it.copy(preview = "") }

    fun addOffline(name: String) = task { accounts.select(offlineAccount(name.trim())) }
    fun signInServer(server: String, user: String, password: String) = task {
        accounts.select(YggdrasilAuth(server).login(user.trim(), password))
    }

    fun selectAccount(account: Account) = task { accounts.select(account) }
    fun removeAccount(account: Account) = task {
        accounts.remove(account)
        if (isOffline(account)) skins.clear(account.uuid)
    }

    fun signIn() = task {
        val auth = MicrosoftAuth(state.value.clientId)
        val code = auth.start()
        status(text(R.string.open_and_enter, code.verificationUri, code.userCode))
        accounts.select(auth.waitForLogin(code))
    }

    private fun minecraftVersion(instance: Instance): Pair<String, Loader?> {
        val json = org.json.JSONObject(files.versionJson(instance.versionId).readText())
        val parent = json.optString("inheritsFrom")
        val loader = Loader.values().firstOrNull { it.matches(instance.versionId) }
        return (parent.ifEmpty { instance.versionId }) to loader
    }

    private fun requireLoader(instance: Instance): Pair<String, Loader> {
        val (minecraft, loader) = minecraftVersion(instance)
        return minecraft to (loader ?: throw IOException(text(R.string.need_loader)))
    }

    fun searchMods(instance: Instance, query: String, curse: Boolean) = task {
        val (minecraft, loader) = requireLoader(instance)
        val found = if (curse) CurseForge(downloader, state.value.curseKey).search(query, minecraft, loader)
        else Modrinth(downloader).search(query, minecraft, loader)
        state.update { it.copy(projects = found) }
    }

    fun installMod(instance: Instance, project: Project, curse: Boolean) = task {
        val (minecraft, loader) = requireLoader(instance)
        val mods = File(instances.gameDir(instance.name), "mods")
        if (curse) CurseForge(downloader, state.value.curseKey).install(project.id, minecraft, loader, mods)
        else Modrinth(downloader).install(project.id, minecraft, loader, mods)
    }

    /** e4mc gives a world opened to LAN an address that friends elsewhere can join. */
    fun installFriendsMod(instance: Instance) = task(text(R.string.friends_installed)) {
        val (minecraft, loader) = requireLoader(instance)
        val mods = File(instances.gameDir(instance.name), "mods")
        Modrinth(downloader).install("e4mc", minecraft, loader, mods)
        state.update { it.copy(content = mods.listFiles().orEmpty().filter { file -> file.isFile }.sorted()) }
    }

    fun searchPacks(instance: Instance, query: String, kind: PackKind) = task {
        val found = Modrinth(downloader).searchPacks(query, kind, minecraftVersion(instance).first)
        state.update { it.copy(projects = found) }
    }

    fun installPack(instance: Instance, project: Project, type: ContentType) = task {
        val folder = File(instances.gameDir(instance.name), type.folder)
        Modrinth(downloader).downloadPack(project.id, minecraftVersion(instance).first, folder)
    }

    private val favourites get() = Favourites(File(getApplication<Application>().filesDir, "favourites.json"))

    fun favouriteIds(kind: String): Set<String> = favourites.list(kind).map { it.id }.toSet()

    fun toggleFavouriteProject(kind: String, project: Project) {
        favourites.toggle(kind, project)
        state.update { it.copy(favouriteChange = it.favouriteChange + 1) }
    }

    fun showFavourites(kind: String) = state.update { it.copy(projects = favourites.list(kind)) }

    fun searchWorlds(instance: Instance, query: String) = task {
        if (state.value.curseKey.isBlank()) throw IOException(text(R.string.need_curse_key))
        val found = CurseForge(downloader, state.value.curseKey).searchWorlds(query, minecraftVersion(instance).first)
        state.update { it.copy(projects = found) }
    }

    fun installWorld(instance: Instance, project: Project) = task {
        val app = getApplication<Application>()
        val folder = File(app.cacheDir, "world-download").apply { mkdirs() }
        try {
            val zip = CurseForge(downloader, state.value.curseKey)
                .downloadWorld(project.id, minecraftVersion(instance).first, folder)
            zip.inputStream().use { store(instance.name).import(ContentType.WORLDS, zip.name, it, app.cacheDir) }
        } finally {
            folder.deleteRecursively()
        }
    }

    private val pointerFile get() = File(getApplication<Application>().filesDir, "pointer")

    /** The picture the gamepad moves in menus, in place of the white dot. */
    fun setPointer(uri: Uri) = task {
        val app = getApplication<Application>()
        val temp = File(app.cacheDir, "pointer")
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
        input.use { source -> temp.outputStream().use { source.copyTo(it) } }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.path, bounds)
        // It is drawn tiny; a huge one would only waste the game's memory.
        if (bounds.outWidth !in 1..512 || bounds.outHeight !in 1..512) throw IOException(text(R.string.pointer_too_big))
        temp.copyTo(pointerFile, overwrite = true)
        temp.delete()
    }

    fun removePointer() {
        pointerFile.delete()
        status(text(R.string.done))
    }

    fun searchModpacks(query: String) = task {
        val found = Modrinth(downloader).searchPacks(query, PackKind.MODPACK, null)
        state.update { it.copy(packs = found) }
    }

    fun installModpack(project: Project) = task(text(R.string.modpack_installed)) {
        val folder = File(getApplication<Application>().cacheDir, "modpack-download").apply { mkdirs() }
        try {
            installPackFile(Modrinth(downloader).downloadPack(project.id, null, folder))
        } finally {
            folder.deleteRecursively()
        }
    }

    /** Saves a screenshot as it is, or a world as a zip, to a place the player picked. */
    fun saveContent(file: File, uri: Uri) = task {
        val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException(text(R.string.cannot_write_file))
        output.use { out ->
            if (file.isDirectory) ContentStore(file.parentFile!!.parentFile!!).exportWorld(file, out)
            else file.inputStream().use { it.copyTo(out) }
        }
    }

    fun clearResults() = state.update { it.copy(projects = emptyList()) }

    fun updateInstalledMods(instance: Instance) = task(text(R.string.mod_update_finished)) {
        val (minecraft, loader) = requireLoader(instance)
        status(text(R.string.checking_updates))
        updateMods(downloader, File(instances.gameDir(instance.name), "mods"), minecraft, loader)
    }

    /** Settings and instance definitions only: no tokens, API keys, worlds or mods. */
    fun backup(uri: Uri) = task {
        val output = getApplication<Application>().contentResolver.openOutputStream(uri)
            ?: throw IOException(text(R.string.cannot_write_file))
        ZipOutputStream(output).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val settings = JSONObject().put("bmclapi", state.value.mirror == Mirror.BMCLAPI)
                .put("clientId", state.value.clientId)
            put("settings.json", settings.toString().toByteArray())
            instances.list().forEach {
                put("instances/${it.name}.json", File(instances.dir(it.name), "instance.json").readBytes())
            }
        }
    }

    fun restore(uri: Uri) = task(text(R.string.restored)) {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: throw IOException(text(R.string.cannot_open_file))
        val backup = input.use { readBackup(it) }
        val settings = JSONObject(backup.settings)
        setMirror(if (settings.optBoolean("bmclapi")) Mirror.BMCLAPI else Mirror.OFFICIAL)
        setClientId(settings.optString("clientId"))
        for ((name, text) in backup.instances) {
            if (instances.dir(name).exists()) continue // never overwrite an existing instance
            val json = JSONObject(text)
            instances.save(Instance(name, VersionRepository.checkId(json.getString("version")),
                json.optInt("ram", 1024), json.optString("jvmArgs"), json.optString("runtime"),
                Renderer.of(json.optString("renderer")), json.optString("server"), json.optBoolean("favorite"),
                json.optJSONArray("servers")?.let { list -> (0 until list.length()).map(list::getString) }.orEmpty(),
                json.optString("gameArgs")))
        }
    }

    /** Accepts Modrinth .mrpack and CurseForge zip packs. */
    fun importPack(uri: Uri) = task(text(R.string.modpack_installed)) {
        val app = getApplication<Application>()
        val temp = File.createTempFile("pack", ".zip", app.cacheDir)
        try {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            installPackFile(temp)
        } finally {
            temp.delete()
        }
    }

    private suspend fun installPackFile(temp: File) {
        val curse = CursePack.isCursePack(temp)
        val importer = Mrpack(downloader)
        val curseForge = CurseForge(downloader, state.value.curseKey)
        if (curse && state.value.curseKey.isBlank()) throw IOException(text(R.string.need_curse_key))
        val pack = if (curse) CursePack.read(temp) else importer.read(temp)
        val name = pack.name.replace(Regex("[^A-Za-z0-9 ._()-]"), "_").trim('.', ' ').take(48)
        if (instances.dir(name).exists()) throw IOException("\"$name\" already exists")
        val id = pack.loader?.let { installLoader(it, pack.minecraft, pack.loaderVersion) }
            ?: pack.minecraft
        repository.install(id, ::status)
        instances.create(Instance(name, id))
        try {
            val gameDir = instances.gameDir(name)
            if (curse) {
                curseForge.installFiles(CursePack.files(temp), gameDir, ::status)
                CursePack.extractOverrides(temp, gameDir)
            } else {
                importer.install(temp, gameDir, ::status)
            }
        } catch (e: Throwable) {
            instances.delete(name) // do not leave half a modpack behind
            throw e
        }
    }

    private val sharedLayout = File(app.filesDir, "controls.json")

    /** An instance's own buttons; without any, it uses the ones shared by all. */
    private fun ownLayout(instance: String) = File(instances.dir(instance), "controls.json")

    fun loadLayout(instance: String? = null): ControlLayout {
        val own = instance?.let(::ownLayout)?.takeIf { it.isFile }
        return LayoutStore(own ?: sharedLayout).load()
    }

    fun saveLayout(layout: ControlLayout, instance: String? = null) =
        LayoutStore(instance?.let(::ownLayout) ?: sharedLayout).save(layout)

    fun useSharedLayout(instance: String) {
        ownLayout(instance).delete()
    }

    fun toggleFavorite(instance: Instance) = task {
        instances.save(instance.copy(favorite = !instance.favorite))
    }

    /** Returns the message to show. */
    fun exportLayout(uri: Uri, layout: ControlLayout): String = try {
        val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException(text(R.string.cannot_write_file))
        output.use { it.write(layout.toJson().toByteArray()) }
        text(R.string.layout_exported)
    } catch (e: IOException) {
        text(R.string.error_message, e.message)
    }

    fun importLayout(uri: Uri): ControlLayout? = runCatching {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)!!
        ControlLayout.fromJson(input.use { it.readBytes().decodeToString() })
    }.getOrNull()

    fun browser(instance: Instance) = FileBrowser(instances.gameDir(instance.name))

    fun importFile(instance: Instance, path: String, uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: throw IOException(text(R.string.cannot_read_name))
        val input = resolver.openInputStream(uri) ?: throw IOException(text(R.string.cannot_open_file))
        input.use { browser(instance).import(path, name, it) }
    }

    fun exportFile(instance: Instance, path: String, uri: Uri) {
        val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException(text(R.string.cannot_write_file))
        output.use { out -> browser(instance).resolve(path).inputStream().use { it.copyTo(out) } }
    }

    fun changeSkin(account: Account, uri: Uri, slim: Boolean) = task(text(R.string.skin_changed)) {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: throw IOException(text(R.string.cannot_open_file))
        val png = input.use(::readPicture)
        val fresh = if (account.microsoft) MicrosoftAuth(state.value.clientId).refresh(account)
        else YggdrasilAuth(account.server).refresh(account)
        uploadSkin(fresh, png, slim)
        skinChanged(account)
    }

    private val customRenderer get() = File(getApplication<Application>().filesDir, "renderer/custom.so")

    /** Native code that runs with the app's own access, so the screen warns before choosing it. */
    fun importRenderer(uri: Uri) = task(text(R.string.renderer_imported)) {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: throw IOException(text(R.string.cannot_open_file))
        val temp = File(getApplication<Application>().cacheDir, "renderer.so")
        try {
            input.use { source -> temp.outputStream().use { source.copyTo(it) } }
            val header = temp.inputStream().use { stream -> ByteArray(20).also { stream.read(it) } }
            if (!isArm64Library(header)) throw IOException(text(R.string.not_arm64_library))
            customRenderer.parentFile?.mkdirs()
            customRenderer.delete()
            temp.copyTo(customRenderer)
            customRenderer.setReadOnly()
        } finally {
            temp.delete()
        }
    }

    private val authlibJar get() = File(getApplication<Application>().filesDir, "authlib.jar")
    private val skins get() = SkinStore(File(getApplication<Application>().filesDir, "skins"))

    private fun isOffline(account: Account) = !account.microsoft && account.server.isEmpty()

    private fun skinChanged(account: Account) {
        skinCache.remove(account.server + account.uuid)
        state.update { it.copy(skinVersion = it.skinVersion + 1) }
    }

    /** Offline accounts keep these on the device; [cape] picks which of the two is being set. */
    fun setOfflinePicture(account: Account, uri: Uri, cape: Boolean, slim: Boolean) =
        task(text(R.string.skin_saved_offline)) {
            val input = getApplication<Application>().contentResolver.openInputStream(uri)
                ?: throw IOException(text(R.string.cannot_open_file))
            val png = input.use(::readPicture)
            // The game shows the picture through this, so fetch it while there is a connection.
            ensureAuthlibInjector(downloader, authlibJar)
            if (cape) skins.setCape(account.uuid, png) else skins.setSkin(account.uuid, png, slim)
            skinChanged(account)
        }

    fun clearOfflinePictures(account: Account) = task {
        skins.clear(account.uuid)
        skinChanged(account)
    }

    fun loadCapes(account: Account) = task {
        val fresh = MicrosoftAuth(state.value.clientId).refresh(account)
        accounts.select(fresh)
        val capes = ownedCapes(fresh)
        state.update { it.copy(capes = capes, capeAccount = fresh) }
    }

    fun chooseCape(capeId: String?) = task(text(R.string.skin_changed)) {
        val account = state.value.capeAccount ?: return@task
        wearCape(account, capeId)
        state.update { it.copy(capeAccount = null) }
    }

    fun closeCapes() = state.update { it.copy(capeAccount = null) }

    fun setAccent(accent: String) {
        prefs.edit().putString("accent", accent).apply()
        state.update { it.copy(accent = accent) }
    }

    fun setTheme(theme: String) {
        prefs.edit().putString("theme", theme).apply()
        state.update { it.copy(theme = theme) }
    }

    private val skinCache = mutableMapOf<String, ByteArray?>()

    suspend fun skin(account: Account): ByteArray? = withContext(Dispatchers.IO) {
        if (isOffline(account)) return@withContext skins.skin(account.uuid)?.readBytes()
        val key = account.server + account.uuid
        if (key !in skinCache) {
            val bytes = runCatching { fetchSkin(account) }.getOrNull() ?: return@withContext null
            skinCache[key] = bytes
        }
        skinCache[key]
    }

    fun exportLogs(uri: Uri) = task {
        val app = getApplication<Application>()
        val output = app.contentResolver.openOutputStream(uri) ?: throw IOException(text(R.string.cannot_write_file))
        ZipOutputStream(output).use { zip ->
            Logs.find(LaunchFiles(app).dir, File(app.filesDir, "instances")).forEach { log ->
                zip.putNextEntry(ZipEntry(log.label.replace(": ", "/")))
                zip.write(Logs.read(log.file).joinToString("\n").toByteArray())
                zip.closeEntry()
            }
        }
    }
}
