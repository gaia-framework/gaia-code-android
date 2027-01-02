package com.gaiaframework.code.android.core.data.storage

import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.gaiaframework.code.CodeDevices
import com.gaiaframework.code.android.core.domain.DeviceKeyLost
import com.gaiaframework.code.android.core.domain.DeviceLocked
import com.gaiaframework.code.android.core.domain.DeviceVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val DEVICE = "trusted_device.v2"
private const val REMOVAL = "pending_removal.v2."
private const val WRAPPING = "gaia.code.trusted.receipts.v2"
private const val TRANSFORM = "AES/GCM/NoPadding"
internal const val DEVICE_DRAFT_KEY = "gaia.code.trusted.drafts.v2"

@Serializable
private class Receipt(
    val server: String,
    val id: String,
    val removal: String,
)

/** The sealed reference is stable for this device grant. Token rotation never changes draft authentication. */
internal class AndroidDeviceVault(
    private val preferences: SharedPreferences,
    private val locked: () -> Boolean,
) : DeviceVault {
    private val sending = Mutex()
    override val label =
        Build.MODEL
            ?.filterNot(Char::isISOControl)
            ?.trim()
            ?.take(60)
            ?.takeIf { it.isNotBlank() } ?: "Android"
    override val enrolled get() = preferences.contains(DEVICE)
    override val removalPending get() = preferences.all.keys.any { it.startsWith(REMOVAL) }
    val binding get() = preferences.getString(DEVICE, null)

    override suspend fun createKey(): String =
        withContext(Dispatchers.IO) {
            if (locked()) throw DeviceLocked()
            check(!enrolled)
            createSigningKey()
        }

    override suspend fun discardUnregisteredKey() {
        withContext(Dispatchers.IO) {
            if (!enrolled) {
                runCatching { removeSigningKey() }
                runCatching { deviceKeys().deleteEntry(DEVICE_DRAFT_KEY) }
            }
        }
    }

    override suspend fun enroll(
        server: String,
        id: String,
    ) {
        val sealed =
            withContext(Dispatchers.IO) {
                val receipt = Receipt(server, id, signProof(CodeDevices.removalChallenge(id)))
                // Allocate the draft key once, independently of the identity and receipt keys.
                newAesKey(DEVICE_DRAFT_KEY)
                val cipher = Cipher.getInstance(TRANSFORM)
                cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(true))
                cipher.updateAAD(DEVICE.encodeToByteArray())
                require(cipher.iv.size == 12)
                urlEncoder.encodeToString(cipher.iv + cipher.doFinal(Json.encodeToString(receipt).encodeToByteArray()))
            }
        check(!enrolled && !preferences.contains("sealed_grant"))
        preferences
            .edit()
            .putString("server", server)
            .putString(DEVICE, sealed)
            .apply()
        withContext(Dispatchers.IO) { check(preferences.edit().commit()) }
    }

    private fun wrappingKey(create: Boolean): SecretKey {
        val key = deviceKeys().getKey(WRAPPING, null) as? SecretKey
        return key ?: if (create) newAesKey(WRAPPING) else throw DeviceKeyLost()
    }

    private fun newAesKey(alias: String): SecretKey {
        val spec =
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun open(sealed: String): Receipt {
        val bytes = Base64.getUrlDecoder().decode(sealed)
        require(bytes.size > 12)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(false), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(DEVICE.encodeToByteArray())
        val plain = cipher.doFinal(bytes, 12, bytes.size - 12)
        return try {
            Json.decodeFromString<Receipt>(plain.decodeToString())
        } finally {
            plain.fill(0)
        }
    }

    private suspend fun <T> unlocked(block: () -> T): T =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (_: GeneralSecurityException) {
                throw DeviceLocked()
            } catch (_: ProviderException) {
                throw DeviceLocked()
            }
        }

    override suspend fun identity(server: String): String =
        unlocked {
            if (locked()) throw DeviceLocked()
            val device = open(requireNotNull(binding))
            require(device.server == server)
            device.id
        }

    override suspend fun sign(
        server: String,
        id: String,
        challenge: String,
    ): String =
        unlocked {
            if (locked()) throw DeviceLocked()
            val device = open(requireNotNull(binding))
            require(device.server == server && device.id == id && challenge.startsWith("GAIA-Code-v1.$id."))
            signProof(challenge)
        }

    // A receipt is signed before enrollment completes. Even a temporarily locked key can be forgotten offline.
    fun forget(editor: SharedPreferences.Editor) {
        binding?.let { editor.putString(REMOVAL + UUID.randomUUID(), it) }
        // Commit the only usable revocation proof before deleting the installation key.
        editor.remove(DEVICE).commit()
        runCatching { removeSigningKey() }
        runCatching { deviceKeys().deleteEntry(DEVICE_DRAFT_KEY) }
    }

    override suspend fun sendRemovals(connections: WorkspaceConnections): Boolean =
        sending.withLock {
            preferences.all.filterKeys { it.startsWith(REMOVAL) }.forEach { (slot, sealed) ->
                try {
                    val receipt = unlocked { open(sealed as String) }
                    val root = connections.normalize(receipt.server)
                    require(root == receipt.server)
                    val devices = requireNotNull(connections.open(root).sessions.devices)
                    devices.forget(receipt.id, receipt.removal)
                    preferences.edit().remove(slot).apply()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Leave only the sealed, removal-only receipt. Retry on the next foreground connection.
                }
            }
            !removalPending
        }
}
