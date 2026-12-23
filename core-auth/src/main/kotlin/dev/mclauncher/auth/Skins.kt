package dev.mclauncher.auth

import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.util.Base64
import org.json.JSONObject

/** PNG bytes of the account's skin, or null (offline accounts and default skins). */
suspend fun fetchSkin(account: Account): ByteArray? {
    val base = when {
        account.microsoft -> "https://sessionserver.mojang.com"
        account.server.isNotEmpty() -> "${account.server}/sessionserver"
        else -> return null
    }
    val profile = Http.request("$base/session/minecraft/profile/${account.uuid}")
    if (profile.code != 200) return null
    val textures = JSONObject(profile.body).getJSONArray("properties").objects()
        .firstOrNull { it.getString("name") == "textures" } ?: return null
    val decoded = String(Base64.getDecoder().decode(textures.getString("value")))
    val url = JSONObject(decoded).getJSONObject("textures").optJSONObject("SKIN")?.getString("url")
        ?: return null
    val connection = Http.open(url.replaceFirst("http://", "https://"))
    return try {
        if (connection.responseCode != 200) null else connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}
