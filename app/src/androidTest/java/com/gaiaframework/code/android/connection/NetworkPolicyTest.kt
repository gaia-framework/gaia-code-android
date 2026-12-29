package com.gaiaframework.code.android.connection

import android.security.NetworkSecurityPolicy
import com.gaiaframework.code.android.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NetworkPolicyTest {
    @Test fun platformRestrictsCleartextToTheDebugRelay() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertEquals(BuildConfig.DEBUG, policy.isCleartextTrafficPermitted("127.0.0.1"))
        for (host in listOf("localhost", "ip6-localhost", "[::1]", "127.0.0.2", "10.0.2.2", "server.example")) {
            assertFalse(host, policy.isCleartextTrafficPermitted(host))
        }
    }
}
