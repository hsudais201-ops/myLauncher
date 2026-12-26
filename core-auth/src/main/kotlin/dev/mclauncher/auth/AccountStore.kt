package dev.mclauncher.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.mclauncher.download.objects
import dev.mclauncher.download.replaceWith
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** Accounts, encrypted with a key held in the Android Keystore. The first one is selected. */
class AccountStore(private val file: File) {

    fun list(): List<Account> = runCatching {
        val data = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        JSONArray(String(cipher.doFinal(data, 12, data.size - 12))).objects().map {
            Account(it.getString("name"), it.getString("uuid"), it.getBoolean("microsoft"),
                it.getString("access"), it.getString("refresh"), it.getLong("expires"),
                it.optString("server"), it.optString("clientToken"))
        }
    }.getOrDefault(emptyList())

    /** Adds or replaces the account and selects it. */
    fun select(account: Account) = save(listOf(account) + list().filter { !same(it, account) })

    fun remove(account: Account) = save(list().filter { !same(it, account) })

    private fun same(a: Account, b: Account) = a.uuid == b.uuid && a.microsoft == b.microsoft && a.server == b.server

    private fun save(accounts: List<Account>) {
        val array = JSONArray()
        accounts.forEach {
            array.put(JSONObject().put("name", it.name).put("uuid", it.uuid).put("microsoft", it.microsoft)
                .put("access", it.accessToken).put("refresh", it.refreshToken).put("expires", it.expiresAt)
                .put("server", it.server).put("clientToken", it.clientToken))
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        file.replaceWith(cipher.iv + cipher.doFinal(array.toString().toByteArray()))
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        return generator.generateKey()
    }

    private companion object { const val ALIAS = "accounts" }
}
