package dev.mclauncher.auth

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** The skin and cape files of offline accounts. They stay on this device. */
class SkinStore(private val root: File) {
    fun dir(uuid: String): File {
        require(uuid.matches(Regex("[0-9a-f]{32}"))) { "Bad UUID" }
        return File(root, uuid)
    }

    fun skin(uuid: String) = File(dir(uuid), "skin.png").takeIf { it.isFile }
    fun cape(uuid: String) = File(dir(uuid), "cape.png").takeIf { it.isFile }
    fun slim(uuid: String) = File(dir(uuid), "slim").isFile
    fun hasAny(uuid: String) = skin(uuid) != null || cape(uuid) != null

    fun setSkin(uuid: String, png: ByteArray, slim: Boolean) {
        require(isSkin(png)) { "The skin must be a 64x64 or 64x32 PNG" }
        val dir = dir(uuid).apply { mkdirs() }
        File(dir, "skin.png").writeBytes(png)
        if (slim) File(dir, "slim").writeText("") else File(dir, "slim").delete()
    }

    fun setCape(uuid: String, png: ByteArray) {
        require(isCape(png)) { "The cape must be a 64x32 PNG" }
        File(dir(uuid).apply { mkdirs() }, "cape.png").writeBytes(png)
    }

    fun clear(uuid: String) {
        dir(uuid).deleteRecursively()
    }
}

/**
 * Answers authlib-injector on this device only, so the game shows an offline player's skin and
 * cape. It grants no access to anything: online servers still check accounts with Mojang.
 */
class LocalSkinServer(
    private val name: String,
    private val uuid: String,
    skin: ByteArray?,
    cape: ByteArray?,
    private val slim: Boolean,
) : Closeable {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val skinHash = skin?.let(::hash)
    private val capeHash = cape?.let(::hash)
    private val textures = listOfNotNull(skin, cape).associateBy(::hash)

    val url = "http://127.0.0.1:${server.localPort}/"

    init {
        thread(isDaemon = true, name = "skin-server") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    break
                }
                thread(isDaemon = true) { runCatching { socket.use(::answer) } }
            }
        }
    }

    override fun close() = server.close()

    private fun answer(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream().buffered()
        val path = line(input).split(' ').getOrNull(1) ?: return
        var length = 0
        var headers = 0
        while (true) {
            val header = line(input)
            if (header.isEmpty() || ++headers > 100) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) {
                length = header.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        // Read what was sent, so closing does not reset the connection.
        repeat(length.coerceIn(0, 65_536)) { input.read() }

        val route = path.substringBefore('?').replace("//", "/")
        var status = "200 OK"
        var type = "application/json"
        val body: ByteArray = when {
            route == "/" -> metadata().toByteArray()
            route == "/sessionserver/session/minecraft/profile/$uuid" -> profile().toByteArray()
            route == "/sessionserver/session/minecraft/hasJoined" -> profile().toByteArray()
            route == "/sessionserver/session/minecraft/join" -> {
                status = "204 No Content"
                ByteArray(0)
            }
            route == "/api/profiles/minecraft" -> "[]".toByteArray()
            route.startsWith("/textures/") && route.substringAfterLast('/') in textures -> {
                type = "image/png"
                textures.getValue(route.substringAfterLast('/'))
            }
            else -> {
                status = "204 No Content"
                ByteArray(0)
            }
        }
        socket.getOutputStream().apply {
            write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n").toByteArray())
            write(body)
            flush()
        }
    }

    private fun line(input: InputStream): String {
        val text = StringBuilder()
        while (text.length < 8192) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) text.append(c.toChar())
        }
        return text.toString()
    }

    private fun metadata(): String {
        val key = Base64.getEncoder().encodeToString(keys.public.encoded).chunked(64).joinToString("\n")
        return JSONObject()
            .put("meta", JSONObject().put("serverName", "Local skins"))
            .put("skinDomains", JSONArray().put("127.0.0.1"))
            .put("signaturePublickey", "-----BEGIN PUBLIC KEY-----\n$key\n-----END PUBLIC KEY-----\n")
            .toString()
    }

    private fun profile(): String {
        val entries = JSONObject()
        skinHash?.let {
            val skin = JSONObject().put("url", "${url}textures/$it")
            if (slim) skin.put("metadata", JSONObject().put("model", "slim"))
            entries.put("SKIN", skin)
        }
        capeHash?.let { entries.put("CAPE", JSONObject().put("url", "${url}textures/$it")) }
        val value = Base64.getEncoder().encodeToString(JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("profileId", uuid)
            .put("profileName", name)
            .put("textures", entries)
            .toString().toByteArray())
        val signature = Signature.getInstance("SHA1withRSA").run {
            initSign(keys.private)
            update(value.toByteArray())
            Base64.getEncoder().encodeToString(sign())
        }
        return JSONObject()
            .put("id", uuid)
            .put("name", name)
            .put("properties", JSONArray().put(
                JSONObject().put("name", "textures").put("value", value).put("signature", signature)))
            .toString()
    }

    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
