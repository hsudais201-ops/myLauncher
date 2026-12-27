package dev.mclauncher.auth

import dev.mclauncher.download.Http
import dev.mclauncher.download.objects
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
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

/** Far more than any 64x64 picture needs. */
private const val MAX_PICTURE_BYTES = 1 shl 20

/** Reads a chosen skin or cape, giving up early if the file is clearly something else. */
fun readPicture(input: InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > MAX_PICTURE_BYTES) throw IOException("That file is too large for a skin or cape")
        out.write(buffer, 0, n)
    }
}

/** A skin is 64x64, or 64x32 in the old layout. */
fun isSkin(png: ByteArray) = pngSize(png).let { it == (64 to 64) || it == (64 to 32) }

fun isCape(png: ByteArray) = pngSize(png) == (64 to 32)

/** Checks the PNG signature and reads the size stored in the header. */
private fun pngSize(png: ByteArray): Pair<Int, Int>? {
    if (png.size < 24) return null
    val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    if (!png.copyOfRange(0, 8).contentEquals(signature)) return null
    val header = ByteBuffer.wrap(png, 16, 8)
    return header.int to header.int
}

/** A cape the Microsoft account already owns. Capes cannot be uploaded. */
data class Cape(val id: String, val name: String, val active: Boolean)

private const val PROFILE = "https://api.minecraftservices.com/minecraft/profile"

suspend fun ownedCapes(account: Account): List<Cape> {
    val response = Http.request(PROFILE, bearer = account.accessToken)
    if (response.code != 200) throw IOException("Cannot read the profile (HTTP ${response.code})")
    return JSONObject(response.body).optJSONArray("capes")?.objects().orEmpty().map {
        Cape(it.getString("id"), it.optString("alias", it.getString("id")), it.optString("state") == "ACTIVE")
    }
}

/** Shows the cape with [capeId], or hides the current one if null. */
suspend fun wearCape(account: Account, capeId: String?) = withContext(Dispatchers.IO) {
    val connection = Http.open("$PROFILE/capes/active")
    try {
        connection.setRequestProperty("Authorization", "Bearer ${account.accessToken}")
        if (capeId == null) {
            connection.requestMethod = "DELETE"
        } else {
            connection.requestMethod = "PUT"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(JSONObject().put("capeId", capeId).toString().toByteArray()) }
        }
        if (connection.responseCode !in 200..299) {
            throw IOException("Cape change failed (HTTP ${connection.responseCode})")
        }
    } finally {
        connection.disconnect()
    }
}
