package com.gaiaframework.code.android.core.domain

import java.io.IOException

/** A single Code installation. No bearer or Assistant session is stored here. */
interface DeviceVault {
    val label: String
    val enrolled: Boolean
    val removalPending: Boolean

    suspend fun createKey(): String

    suspend fun discardUnregisteredKey() = Unit

    suspend fun enroll(
        server: String,
        id: String,
    )

    suspend fun identity(server: String): String

    suspend fun sign(
        server: String,
        id: String,
        challenge: String,
    ): String

    suspend fun sendRemovals(connections: WorkspaceConnections): Boolean
}

class DeviceKeyLost : IOException()

class DeviceLocked : IOException()

class VerificationRequired : IOException()
