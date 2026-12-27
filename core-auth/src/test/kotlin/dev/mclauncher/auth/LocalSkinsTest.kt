package dev.mclauncher.auth

import java.net.URL
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSkinsTest {
    /** Only the header is real; nothing here decodes the picture. */
    private fun png(width: Int, height: Int): ByteArray {
        val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        return signature + ByteBuffer.allocate(16).putInt(13).put("IHDR".toByteArray())
            .putInt(width).putInt(height).array()
    }

    private val uuid = offlineAccount("Steve").uuid

    @Test fun storesOnlyValidPictures() {
        val root = Files.createTempDirectory("skins").toFile()
        try {
            val store = SkinStore(root)
            assertThrows(IllegalArgumentException::class.java) { store.setCape(uuid, png(64, 64)) }
            assertThrows(IllegalArgumentException::class.java) { store.setSkin(uuid, png(32, 32), false) }
            assertThrows(IllegalArgumentException::class.java) { store.dir("../x") }
            store.setSkin(uuid, png(64, 64), true)
            store.setCape(uuid, png(64, 32))
            assertTrue(store.slim(uuid) && store.hasAny(uuid))
            store.clear(uuid)
            assertEquals(false, store.hasAny(uuid))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun refusesHugeFiles() {
        assertArrayEquals(png(64, 64), readPicture(png(64, 64).inputStream()))
        assertThrows(java.io.IOException::class.java) { readPicture(ByteArray(2 shl 20).inputStream()) }
    }

    @Test fun servesASignedProfileWithBothTextures() {
        LocalSkinServer("Steve", uuid, png(64, 64), png(64, 32), slim = true).use { server ->
            val meta = JSONObject(URL(server.url).readText())
            val profile = JSONObject(URL("${server.url}sessionserver/session/minecraft/profile/$uuid?unsigned=false").readText())
            val property = profile.getJSONArray("properties").getJSONObject(0)
            val pem = meta.getString("signaturePublickey").lines().filterNot { it.startsWith("-----") }.joinToString("")
            val key = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(pem)))
            val verifier = Signature.getInstance("SHA1withRSA")
            verifier.initVerify(key)
            verifier.update(property.getString("value").toByteArray())
            assertTrue(verifier.verify(Base64.getDecoder().decode(property.getString("signature"))))

            val textures = JSONObject(String(Base64.getDecoder().decode(property.getString("value"))))
                .getJSONObject("textures")
            assertEquals("slim", textures.getJSONObject("SKIN").getJSONObject("metadata").getString("model"))
            assertArrayEquals(png(64, 32), URL(textures.getJSONObject("CAPE").getString("url")).readBytes())
        }
    }
}
