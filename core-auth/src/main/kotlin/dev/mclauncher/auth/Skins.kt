package dev.mclauncher.auth

import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/** Uploads a new skin. [slim] selects the narrow-arm model. */
suspend fun uploadSkin(account: Account, png: ByteArray, slim: Boolean) = withContext(Dispatchers.IO) {
    require(isSkin(png)) { "The skin must be a 64x64 or 64x32 PNG" }
    val (url, method, field, model) = when {
        account.microsoft -> listOf("https://api.minecraftservices.com/minecraft/profile/skins",
            "POST", "variant", if (slim) "slim" else "classic")
        account.server.isNotEmpty() -> listOf("${account.server}/api/user/profile/${account.uuid}/skin",
            "PUT", "model", if (slim) "slim" else "")
        else -> throw IOException("Offline accounts have no online skin")
    }
    val boundary = "mclauncher" + System.nanoTime()
    val head = "--$boundary\r\nContent-Disposition: form-data; name=\"$field\"\r\n\r\n$model\r\n" +
        "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n" +
        "Content-Type: image/png\r\n\r\n"
    val connection = Http.open(url)
    try {
        connection.requestMethod = method
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${account.accessToken}")
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.outputStream.use {
            it.write(head.toByteArray())
            it.write(png)
            it.write("\r\n--$boundary--\r\n".toByteArray())
        }
        if (connection.responseCode !in 200..299) {
            throw IOException("Skin upload failed (HTTP ${connection.responseCode})")
        }
    } finally {
        connection.disconnect()
    }
}

/** Checks the PNG signature and the size stored in the header. */
fun isSkin(png: ByteArray): Boolean {
    if (png.size < 24) return false
    val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    if (!png.copyOfRange(0, 8).contentEquals(signature)) return false
    val header = ByteBuffer.wrap(png, 16, 8)
    val width = header.int
    val height = header.int
    return width == 64 && (height == 64 || height == 32)
}
