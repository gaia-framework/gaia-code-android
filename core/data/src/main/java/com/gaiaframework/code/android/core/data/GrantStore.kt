package com.gaiaframework.code.android.core.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.model.DebugLaunch
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.core.model.Grant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEY = "gaia.code.pairing.v1"
private const val GRANT = "sealed_grant"
private const val DRAFT = "sealed_editor.v1."
private const val DEBUG = "sealed_debug."
private const val IV_SIZE = 12

/** Only a paired Code bearer may resume. The exact server origin and API path are authenticated. */
class GrantStore(
    private val preferences: SharedPreferences,
) : GrantVault {
    override val server get() = preferences.getString("server", null).orEmpty()
    override val selected get() = preferences.getString("selected", null)

    override fun saveSelection(
        server: String,
        session: String?,
    ) {
        preferences
            .edit()
            .putString("server", server)
            .putString("selected", session)
            .apply()
    }

    override val present get() = preferences.contains(GRANT)

    private fun cipherKey(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(KEY, null) as? SecretKey)?.let { return it }
        require(create)
        val spec =
            KeyGenParameterSpec
                .Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun checkCodeGrant(grant: Grant) {
        if (!Instant.parse(grant.expiresAt).isAfter(Instant.now())) throw com.gaiaframework.code.CodeFailure(401)
    }

    override suspend fun remember(
        server: String,
        grant: Grant,
    ) {
        val value =
            withContext(Dispatchers.IO) {
                checkCodeGrant(grant)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, cipherKey(true))
                cipher.updateAAD(server.encodeToByteArray())
                require(cipher.iv.size == IV_SIZE)
                val bytes = Json.encodeToString(grant).encodeToByteArray()
                try {
                    Base64.encodeToString(cipher.iv + cipher.doFinal(bytes), Base64.NO_WRAP)
                } finally {
                    bytes.fill(0)
                }
            }
        preferences
            .edit()
            .putString("server", server)
            .putString(GRANT, value)
            .apply()
    }

    override suspend fun restore(server: String): Grant =
        withContext(Dispatchers.IO) {
            val data = Base64.decode(requireNotNull(preferences.getString(GRANT, null)), Base64.NO_WRAP)
            require(data.size > IV_SIZE)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, cipherKey(false), GCMParameterSpec(128, data, 0, IV_SIZE))
            cipher.updateAAD(server.encodeToByteArray())
            val plain = cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
            try {
                Json.decodeFromString<Grant>(plain.decodeToString()).also { checkCodeGrant(it) }
            } finally {
                plain.fill(0)
            }
        }

    override suspend fun rememberLaunch(
        task: String,
        launch: DebugLaunch,
    ) {
        val grant = preferences.getString(GRANT, null) ?: return
        val aad = "$server\u0000$task".encodeToByteArray()
        val encoded =
            withContext(Dispatchers.IO) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, cipherKey(false))
                cipher.updateAAD(aad)
                require(cipher.iv.size == IV_SIZE)
                val plain = Json.encodeToString(launch).encodeToByteArray()
                try {
                    Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
                } finally {
                    plain.fill(0)
                }
            }
        if (preferences.getString(GRANT, null) == grant) {
            preferences.edit().putString(DEBUG + task, encoded).apply()
        }
    }

    override suspend fun savedLaunch(task: String): DebugLaunch? {
        if (!present) return null
        val encoded = preferences.getString(DEBUG + task, null) ?: return null
        val aad = "$server\u0000$task".encodeToByteArray()
        return withContext(Dispatchers.IO) {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size > IV_SIZE)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, cipherKey(false), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            cipher.updateAAD(aad)
            val plain = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
            try {
                Json.decodeFromString<DebugLaunch>(plain.decodeToString())
            } finally {
                plain.fill(0)
            }
        }
    }

    // A grant is unique to a pairing. Re-pairing, even at the same server,
    // cannot open a previous user's draft. The path stays inside the encrypted record.
    private fun additionalData(
        target: DraftTarget,
        grant: String,
    ) = Json.encodeToString(listOf(DRAFT, target.server, grant, target.host, target.target, target.task)).encodeToByteArray()

    override suspend fun saveDraft(
        target: DraftTarget,
        draft: EditorDraft?,
    ) {
        val grant = requireNotNull(preferences.getString(GRANT, null))
        require(target.server == server)
        val sealed =
            draft?.let {
                withContext(Dispatchers.IO) {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, cipherKey(false))
                    cipher.updateAAD(additionalData(target, grant))
                    require(cipher.iv.size == IV_SIZE)
                    val plain = Json.encodeToString(it).encodeToByteArray()
                    try {
                        Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
                    } finally {
                        plain.fill(0)
                    }
                }
            }
        // Check after encryption, on the same dispatcher as forget(). A cancelled
        // edit must never resurrect a discarded draft or cross into another account.
        check(server == target.server && preferences.getString(GRANT, null) == grant)
        preferences.edit().putString(DRAFT + target.task, sealed).apply()
        // A synchronous commit waits for preceding apply operations to reach disk.
        withContext(Dispatchers.IO) { check(preferences.edit().commit()) }
    }

    override suspend fun readDraft(target: DraftTarget): EditorDraft? {
        val grant = preferences.getString(GRANT, null) ?: return null
        if (target.server != server) return null
        val encoded = preferences.getString(DRAFT + target.task, null) ?: return null
        val draft =
            withContext(Dispatchers.IO) {
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                require(bytes.size > IV_SIZE)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, cipherKey(false), GCMParameterSpec(128, bytes, 0, IV_SIZE))
                cipher.updateAAD(additionalData(target, grant))
                val plain = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
                try {
                    Json.decodeFromString<EditorDraft>(plain.decodeToString())
                } finally {
                    plain.fill(0)
                }
            }
        return draft.takeIf { server == target.server && preferences.getString(GRANT, null) == grant }
    }

    override fun forget() {
        val editor = preferences.edit()
        preferences.all.keys
            .filter { it.startsWith(DEBUG) || it.startsWith(DRAFT) }
            .forEach(editor::remove)
        editor
            .remove(GRANT)
            .remove("selected")
            .apply()
    }
}
