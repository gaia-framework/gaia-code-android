package com.gaiaframework.code.android.core.data.storage

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import com.gaiaframework.code.android.core.domain.DeviceKeyLost
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

private const val SIGNING = "gaia.code.trusted.sign.v2"

internal val urlEncoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()

internal fun deviceKeys(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

internal fun createSigningKey(): String {
    val parameters =
        KeyGenParameterSpec
            .Builder(SIGNING, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .apply { if (Build.VERSION.SDK_INT >= 35) setUnlockedDeviceRequired(true) }
            .build()
    val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
    generator.initialize(parameters)
    return publicPoint(generator.generateKeyPair().public as ECPublicKey)
}

internal fun removeSigningKey() = deviceKeys().deleteEntry(SIGNING)

internal fun signProof(challenge: String): String {
    val key = deviceKeys().getKey(SIGNING, null) as? PrivateKey ?: throw DeviceKeyLost()
    return try {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(key)
        signer.update(challenge.encodeToByteArray())
        urlEncoder.encodeToString(rawSignature(signer.sign()))
    } catch (_: KeyPermanentlyInvalidatedException) {
        throw DeviceKeyLost()
    }
}

internal fun publicPoint(key: ECPublicKey): String {
    require(key.params.curve.field.fieldSize == 256)
    return urlEncoder.encodeToString(byteArrayOf(4) + component(key.w.affineX) + component(key.w.affineY))
}

private fun component(value: BigInteger): ByteArray {
    require(value.signum() >= 0 && value.bitLength() <= 256)
    val bytes = value.toByteArray()
    return if (bytes.size == 33) bytes.copyOfRange(1, 33) else ByteArray(32 - bytes.size) + bytes
}

// Android Keystore emits a short DER sequence of two signed INTEGERs. The wire format is fixed-width R || S.
internal fun rawSignature(der: ByteArray): ByteArray {
    require(der.size in 8..72 && der[0].toInt() == 48 && der[1].toInt() == der.size - 2)
    var index = 2

    fun readInteger(): ByteArray {
        require(index + 2 <= der.size && der[index++].toInt() == 2)
        val size = der[index++].toInt()
        require(size in 1..33 && index + size <= der.size)
        val value = BigInteger(der.copyOfRange(index, index + size))
        index += size
        return component(value)
    }
    return (readInteger() + readInteger()).also { require(index == der.size) }
}
