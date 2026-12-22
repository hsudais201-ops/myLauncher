package dev.mclauncher.auth

import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class Account(
    val name: String,
    val uuid: String,
    val microsoft: Boolean,
    val accessToken: String = "0",
    val refreshToken: String = "",
    val expiresAt: Long = 0,
    val server: String = "",
    val clientToken: String = "",
) {
    val userType get() = if (microsoft) "msa" else if (server.isNotEmpty()) "mojang" else "legacy"
}

/** Offline: single-player and online-mode=false servers only. No online-mode servers or Realms. */
fun offlineAccount(name: String): Account {
    require(name.matches(Regex("[A-Za-z0-9_]{3,16}"))) { "3-16 letters, digits or _" }
    val uuid = UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray())
    return Account(name, uuid.toString().replace("-", ""), microsoft = false)
}

data class DeviceCode(val userCode: String, val verificationUri: String, val deviceCode: String,
                      val interval: Int, val expiresIn: Int)

/** [clientId] must be your own Azure app registration that is allowed to use the Minecraft API. */
class MicrosoftAuth(private val clientId: String) {
    private val oauth = "https://login.microsoftonline.com/consumers/oauth2/v2.0"

    private fun form(vararg pairs: Pair<String, String>) =
        pairs.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }

    private suspend fun postForm(url: String, body: String) =
        Http.request(url, body, "application/x-www-form-urlencoded")

    private suspend fun postJson(url: String, body: JSONObject, step: String): JSONObject {
        val response = Http.request(url, body.toString())
        if (response.code != 200) throw IOException(explain(step, response.code, response.body))
        return JSONObject(response.body)
    }

    suspend fun start(): DeviceCode {
        require(clientId.isNotBlank()) { "Enter your Azure client ID first" }
        val response = postForm("$oauth/devicecode",
            form("client_id" to clientId, "scope" to "XboxLive.signin offline_access"))
        if (response.code != 200) throw IOException("Microsoft rejected the client ID (${response.code})")
        val json = JSONObject(response.body)
        return DeviceCode(json.getString("user_code"), json.getString("verification_uri"),
            json.getString("device_code"), json.optInt("interval", 5), json.optInt("expires_in", 900))
    }

    suspend fun waitForLogin(code: DeviceCode): Account {
        var interval = code.interval
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val response = postForm("$oauth/token", form(
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                "client_id" to clientId,
                "device_code" to code.deviceCode))
            val json = JSONObject(response.body)
            if (response.code == 200) return minecraft(json)
            when (val error = json.optString("error")) {
                "authorization_pending" -> {}
                "slow_down" -> interval += 5
                else -> throw IOException("Sign-in failed: $error")
            }
        }
        throw IOException("The code expired")
    }

    suspend fun refresh(account: Account): Account {
        if (!account.microsoft || System.currentTimeMillis() < account.expiresAt - 60_000) return account
        val response = postForm("$oauth/token", form(
            "grant_type" to "refresh_token",
            "client_id" to clientId,
            "refresh_token" to account.refreshToken,
            "scope" to "XboxLive.signin offline_access"))
        if (response.code != 200) throw IOException("Session expired: sign in again")
        return minecraft(JSONObject(response.body))
    }

    private suspend fun minecraft(msa: JSONObject): Account {
        val xbl = postJson("https://user.auth.xboxlive.com/user/authenticate", JSONObject()
            .put("Properties", JSONObject()
                .put("AuthMethod", "RPS")
                .put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=" + msa.getString("access_token")))
            .put("RelyingParty", "http://auth.xboxlive.com")
            .put("TokenType", "JWT"), "Xbox Live")
        val xsts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", JSONObject()
            .put("Properties", JSONObject()
                .put("SandboxId", "RETAIL")
                .put("UserTokens", JSONArray().put(xbl.getString("Token"))))
            .put("RelyingParty", "rp://api.minecraftservices.com/")
            .put("TokenType", "JWT"), "XSTS")
        val userHash = xsts.getJSONObject("DisplayClaims").getJSONArray("xui").getJSONObject(0).getString("uhs")
        val login = postJson("https://api.minecraftservices.com/authentication/login_with_xbox",
            JSONObject().put("identityToken", "XBL3.0 x=$userHash;${xsts.getString("Token")}"), "Minecraft")
        val token = login.getString("access_token")

        val owned = Http.request("https://api.minecraftservices.com/entitlements/mcstore", bearer = token)
        val items = if (owned.code == 200) JSONObject(owned.body).optJSONArray("items")?.objects().orEmpty()
        else emptyList()
        val profile = Http.request("https://api.minecraftservices.com/minecraft/profile", bearer = token)
        if (profile.code != 200) {
            throw IOException(if (items.isEmpty()) "This account does not own Minecraft: Java Edition"
            else "No Java profile yet: create your player name at minecraft.net")
        }
        val json = JSONObject(profile.body)
        return Account(json.getString("name"), json.getString("id"), true, token,
            msa.getString("refresh_token"),
            System.currentTimeMillis() + login.getLong("expires_in") * 1000)
    }

    private fun explain(step: String, code: Int, body: String): String {
        val xerr = runCatching { JSONObject(body).getLong("XErr") }.getOrNull()
        return when (xerr) {
            2148916233L -> "This Microsoft account has no Xbox profile. Create one at xbox.com"
            2148916235L -> "Xbox Live is not available in this account's region"
            2148916236L, 2148916237L -> "This account needs adult verification on xbox.com"
            2148916238L -> "Child account: an adult must add it to a Microsoft family"
            else -> "$step sign-in failed (HTTP $code)"
        }
    }
}
