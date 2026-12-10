package com.lexi.android.core.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.syncStore by preferencesDataStore(name = "sync_settings")

data class SyncCredentials(val account: String, val folder: String, val password: String, val lastSyncAt: Long?)

class SyncCredentialsStore(private val context: Context) {
    val credentials: Flow<SyncCredentials?> = context.syncStore.data.map { values ->
        val account = values[ACCOUNT]
        val folder = values[FOLDER]
        val encrypted = values[PASSWORD]
        if (account.isNullOrBlank() || folder.isNullOrBlank() || encrypted.isNullOrBlank()) null
        else runCatching { SyncCredentials(account, folder, decrypt(encrypted), values[LAST_SYNC]) }.getOrNull()
    }

    suspend fun save(account: String, folder: String, password: String) {
        val cleanAccount = account.trim()
        val cleanFolder = folder.trim()
        require(cleanAccount.length in 3..254 && !cleanAccount.any(Char::isWhitespace)) { "坚果云账号格式无效" }
        require(cleanFolder.length in 1..100 && cleanFolder !in setOf(".", "..") && cleanFolder.none { it == '/' || it == '\\' }) {
            "同步目录必须是一级文件夹名称"
        }
        require(password.length in 8..256 && password.none(Char::isISOControl)) { "应用密码格式无效" }
        val encrypted = encrypt(password)
        context.syncStore.edit { values ->
            values[ACCOUNT] = cleanAccount
            values[FOLDER] = cleanFolder
            values[PASSWORD] = encrypted
        }
    }

    suspend fun disconnect() {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        context.syncStore.edit { values ->
            values.remove(ACCOUNT)
            values.remove(FOLDER)
            values.remove(PASSWORD)
            values.remove(LAST_SYNC)
        }
    }

    suspend fun markSynced(at: Long) {
        context.syncStore.edit { it[LAST_SYNC] = at }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(ByteBuffer.allocate(cipher.iv.size + encrypted.size).put(cipher.iv).put(encrypted).array(), Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val packed = Base64.decode(value, Base64.NO_WRAP)
        require(packed.size > IV_BYTES) { "同步凭据无法解密，请重新配置" }
        val buffer = ByteBuffer.wrap(packed)
        val iv = ByteArray(IV_BYTES).also(buffer::get)
        val encrypted = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
            generateKey()
        }
    }

    private companion object {
        const val KEY_ALIAS = "lexi_nutstore_password"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val ACCOUNT = stringPreferencesKey("nutstore_account")
        val FOLDER = stringPreferencesKey("nutstore_folder")
        val PASSWORD = stringPreferencesKey("nutstore_password_encrypted")
        val LAST_SYNC = longPreferencesKey("nutstore_last_sync")
    }
}
