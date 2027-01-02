package com.gaiaframework.code.android.core.data.storage

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.gaiaframework.code.android.core.domain.DeviceVault
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.model.DebugLaunch
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.core.model.GrantValidity
import com.gaiaframework.code.android.core.model.QuestionDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEY = "gaia.code.pairing.v1"
private const val GRANT = "sealed_grant"
private const val VALIDITY = "sealed_grant_validity"
private const val DRAFT = "sealed_editor.v1."
private const val DRAFT_FILES = "sealed_editor.v2."
private const val FOLLOW_UP = "sealed_follow_up.v1."
private const val ANSWERS = "sealed_questions.v1."
private const val DEBUG = "sealed_debug."
private const val IV_SIZE = 12
private const val TRANSFORMATION = "AES/GCM/NoPadding"

/** A saved pairing is either a legacy expiring bearer or a server-bound device-key reference, never both. */
class GrantStore(
    private val preferences: SharedPreferences,
    locked: () -> Boolean = { false },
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

    private val trusted = AndroidDeviceVault(preferences, locked)
    override val device: DeviceVault get() = trusted

    private fun binding() = trusted.binding ?: preferences.getString(GRANT, null)

    override val present get() = binding() != null

    private fun cipherKey(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (trusted.enrolled) return requireNotNull(keys.getKey(DEVICE_DRAFT_KEY, null) as? SecretKey)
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
                check(!trusted.enrolled)
                checkCodeGrant(grant)
                val cipher = Cipher.getInstance(TRANSFORMATION)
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
        slots.clear()
        indexedTarget = null
        preferences
            .edit()
            .putString("server", server)
            .putString(GRANT, value)
            .remove(VALIDITY)
            .apply()
    }

    // Draft encryption binds to the original sealed grant. Renew only its authenticated validity metadata.
    private fun validityBinding(
        server: String,
        grant: String,
    ) = Json.encodeToString(listOf(VALIDITY, server, grant)).encodeToByteArray()

    override suspend fun updateValidity(
        server: String,
        validity: GrantValidity,
    ) {
        val grant = preferences.getString(GRANT, null) ?: return
        if (server != this.server) return
        val encoded =
            withContext(Dispatchers.IO) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, cipherKey(false))
                cipher.updateAAD(validityBinding(server, grant))
                require(cipher.iv.size == IV_SIZE)
                Base64.encodeToString(cipher.iv + cipher.doFinal(Json.encodeToString(validity).encodeToByteArray()), Base64.NO_WRAP)
            }
        if (server == this.server && preferences.getString(GRANT, null) == grant) {
            preferences.edit().putString(VALIDITY, encoded).apply()
        }
    }

    override suspend fun restore(server: String): Grant =
        withContext(Dispatchers.IO) {
            val envelope = requireNotNull(preferences.getString(GRANT, null))
            val data = Base64.decode(envelope, Base64.NO_WRAP)
            require(data.size > IV_SIZE)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, cipherKey(false), GCMParameterSpec(128, data, 0, IV_SIZE))
            cipher.updateAAD(server.encodeToByteArray())
            val plain = cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
            try {
                val grant = Json.decodeFromString<Grant>(plain.decodeToString())
                val encoded = preferences.getString(VALIDITY, null)
                val current =
                    if (encoded != null && grant.renewable) {
                        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                        cipher.init(Cipher.DECRYPT_MODE, cipherKey(false), GCMParameterSpec(128, bytes, 0, IV_SIZE))
                        cipher.updateAAD(validityBinding(server, envelope))
                        val info = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
                        val validity = Json.decodeFromString<GrantValidity>(info.decodeToString())
                        Grant(grant.token, validity.expiresAt, validity.renewable)
                    } else {
                        grant
                    }
                current.also { checkCodeGrant(it) }
            } finally {
                plain.fill(0)
            }
        }

    private fun launchBinding(task: String): ByteArray =
        if (trusted.enrolled) {
            Json.encodeToString(listOf(DEBUG, server, binding(), task)).encodeToByteArray()
        } else {
            "$server\u0000$task".encodeToByteArray()
        }

    override suspend fun rememberLaunch(
        task: String,
        launch: DebugLaunch,
    ) {
        val grant = binding() ?: return
        val aad = launchBinding(task)
        val encoded =
            withContext(Dispatchers.IO) {
                val cipher = Cipher.getInstance(TRANSFORMATION)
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
        if (binding() == grant) {
            preferences.edit().putString(DEBUG + task, encoded).apply()
        }
    }

    override suspend fun savedLaunch(task: String): DebugLaunch? {
        if (!present) return null
        val encoded = preferences.getString(DEBUG + task, null) ?: return null
        val aad = launchBinding(task)
        return withContext(Dispatchers.IO) {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size > IV_SIZE)
            val cipher = Cipher.getInstance(TRANSFORMATION)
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
        kind: String = DRAFT,
    ) = Json.encodeToString(listOf(kind, target.server, grant, target.host, target.target, target.task)).encodeToByteArray()

    private suspend inline fun <reified T> sealDraft(
        draft: T,
        binding: ByteArray,
    ): String =
        withContext(Dispatchers.IO) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, cipherKey(false))
            cipher.updateAAD(binding)
            require(cipher.iv.size == IV_SIZE)
            val plain = Json.encodeToString(draft).encodeToByteArray()
            try {
                Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
            } finally {
                plain.fill(0)
            }
        }

    private inline fun <reified T> openDraft(
        encoded: String,
        key: SecretKey,
        binding: ByteArray,
    ): T {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.size > IV_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_SIZE))
        cipher.updateAAD(binding)
        val plain = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
        return try {
            Json.decodeFromString<T>(plain.decodeToString())
        } finally {
            plain.fill(0)
        }
    }

    /** Distinct namespace from editor drafts. No file path, transcript or question content enters the key. */
    override suspend fun saveAnswers(
        target: DraftTarget,
        draft: QuestionDraft?,
    ) {
        val grant = requireNotNull(binding())
        require(target.server == server)
        val encoded = draft?.let { sealDraft(it, additionalData(target, grant, ANSWERS)) }
        check(target.server == server && binding() == grant)
        preferences.edit().putString(ANSWERS + target.task, encoded).apply()
        withContext(Dispatchers.IO) { check(preferences.edit().commit()) }
    }

    override suspend fun readAnswers(target: DraftTarget): QuestionDraft? {
        if (target.server != server) return null
        val grant = binding() ?: return null
        val encoded = preferences.getString(ANSWERS + target.task, null) ?: return null
        val draft =
            withContext(Dispatchers.IO) {
                openDraft<QuestionDraft>(encoded, cipherKey(false), additionalData(target, grant, ANSWERS))
            }
        return draft.takeIf { target.server == server && binding() == grant }
    }

    // Follow-up recovery is opt-in through enrollment. Never promote temporary drafts or store a request ID.
    override suspend fun saveFollowUp(
        target: DraftTarget,
        text: String?,
    ) {
        val identity = requireNotNull(trusted.binding)
        require(target.server == server)
        val sealed = text?.let { sealDraft(it, additionalData(target, identity, FOLLOW_UP)) }
        check(target.server == server && trusted.binding == identity)
        preferences.edit().putString(FOLLOW_UP + target.task, sealed).apply()
        withContext(Dispatchers.IO) { check(preferences.edit().commit()) }
    }

    override suspend fun readFollowUp(target: DraftTarget): String? {
        val identity = trusted.binding ?: return null
        if (target.server != server) return null
        val sealed = preferences.getString(FOLLOW_UP + target.task, null) ?: return null
        val text =
            withContext(Dispatchers.IO) {
                openDraft<String>(sealed, cipherKey(false), additionalData(target, identity, FOLLOW_UP))
            }
        return text.takeIf { target.server == server && trusted.binding == identity }
    }

    // Keep filenames inside the sealed records. Random slots also let a legacy
    // single-draft record stay in place until the user saves or discards it.
    private val slots = mutableMapOf<String, String>()
    private var indexedTarget: DraftTarget? = null

    private fun prefix(target: DraftTarget) = "$DRAFT_FILES${target.task.length}:${target.task}:"

    override suspend fun saveDraft(
        target: DraftTarget,
        path: String,
        draft: EditorDraft?,
    ) {
        val grant = requireNotNull(binding())
        require(target.server == server && (draft == null || draft.path == path))
        if (indexedTarget != target) readDrafts(target)
        val slot = slots[path] ?: if (draft == null) return else prefix(target) + UUID.randomUUID()
        val sealed = draft?.let { sealDraft(it, additionalData(target, grant)) }
        // Check again after encryption on the same dispatcher as forget().
        check(server == target.server && binding() == grant && indexedTarget == target)
        if (draft == null) slots.remove(path) else slots[path] = slot
        preferences.edit().putString(slot, sealed).apply()
        withContext(Dispatchers.IO) { check(preferences.edit().commit()) }
    }

    override suspend fun readDrafts(target: DraftTarget): List<EditorDraft> {
        val grant = binding() ?: return emptyList()
        if (target.server != server) return emptyList()
        val records =
            withContext(Dispatchers.IO) {
                val old = DRAFT + target.task
                val group = prefix(target)
                val entries = preferences.all.filterKeys { it == old || it.startsWith(group) }
                if (entries.isEmpty()) return@withContext emptyMap<String, EditorDraft>()
                val key = cipherKey(false)
                val aad = additionalData(target, grant)
                entries.mapValues { (_, value) -> openDraft<EditorDraft>(value as String, key, aad) }
            }
        if (target.server != server || binding() != grant) return emptyList()
        val index = records.entries.associate { (slot, draft) -> draft.path to slot }
        check(index.size == records.size)
        slots.clear()
        slots.putAll(index)
        indexedTarget = target
        return records.values.sortedBy { it.path }
    }

    override fun forget() {
        slots.clear()
        indexedTarget = null
        val editor = preferences.edit()
        preferences.all.keys
            .filter {
                it.startsWith(FOLLOW_UP) ||
                    it.startsWith(DEBUG) ||
                    it.startsWith(DRAFT) ||
                    it.startsWith(DRAFT_FILES) ||
                    it.startsWith(ANSWERS)
            }.forEach(editor::remove)
        editor
            .remove(GRANT)
            .remove(VALIDITY)
            .remove("selected")
        if (trusted.enrolled) trusted.forget(editor) else editor.apply()
    }
}
