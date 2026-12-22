package dev.mclauncher.auth

import dev.mclauncher.download.DownloadTask
import dev.mclauncher.download.Downloader
import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

/** Third-party login servers that speak the authlib-injector protocol. Passwords are never stored. */
class YggdrasilAuth(server: String) {
    private val root = server.trim().trimEnd('/')

    private suspend fun post(path: String, body: JSONObject): JSONObject {
        require(root.startsWith("https://")) { "Server address must start with https://" }
        val response = Http.request("$root/authserver/$path", body.toString())
        if (response.code != 200) {
            val reason = runCatching { JSONObject(response.body).optString("errorMessage") }.getOrNull()
            throw IOException(reason?.ifEmpty { null } ?: "Login server returned HTTP ${response.code}")
        }
        return JSONObject(response.body)
    }

    suspend fun login(user: String, password: String): Account {
        val json = post("authenticate", JSONObject()
            .put("agent", JSONObject().put("name", "Minecraft").put("version", 1))
            .put("username", user)
            .put("password", password)
            .put("clientToken", UUID.randomUUID().toString().replace("-", "")))
        val selected = json.optJSONObject("selectedProfile")
        if (selected != null) return account(json, selected)
        // Several characters and none chosen: bind the first one.
        val first = json.optJSONArray("availableProfiles")?.objects()?.firstOrNull()
            ?: throw IOException("This account has no player profile")
        val bound = post("refresh", JSONObject()
            .put("accessToken", json.getString("accessToken"))
            .put("clientToken", json.getString("clientToken"))
            .put("selectedProfile", first))
        return account(bound, first)
    }

    suspend fun refresh(account: Account): Account {
        val tokens = JSONObject().put("accessToken", account.accessToken).put("clientToken", account.clientToken)
        if (Http.request("$root/authserver/validate", tokens.toString()).code == 204) return account
        val json = post("refresh", tokens)
        return account.copy(accessToken = json.getString("accessToken"))
    }

    private fun account(json: JSONObject, profile: JSONObject) = Account(
        name = profile.getString("name"),
        uuid = profile.getString("id"),
        microsoft = false,
        accessToken = json.getString("accessToken"),
        server = root,
        clientToken = json.getString("clientToken"),
    )
}

/** Downloads authlib-injector (AGPL-3.0, not bundled) and checks its published SHA-256. */
suspend fun ensureAuthlibInjector(downloader: Downloader, file: File): File {
    if (file.isFile) return file
    val latest = JSONObject(Http.get("https://authlib-injector.yushi.moe/artifact/latest.json"))
    val temp = File(file.path + ".unverified")
    temp.delete()
    downloader.download(DownloadTask(latest.getString("download_url"), temp))
    val actual = MessageDigest.getInstance("SHA-256").digest(temp.readBytes())
        .joinToString("") { "%02x".format(it) }
    if (actual != latest.getJSONObject("checksums").getString("sha256")) {
        temp.delete()
        throw IOException("authlib-injector checksum mismatch")
    }
    if (!temp.renameTo(file)) throw IOException("Cannot save authlib-injector")
    return file
}
