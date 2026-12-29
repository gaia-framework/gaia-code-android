package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.android.core.data.BuildConfig
import com.gaiaframework.code.android.core.model.Grant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointTest {
    @Test fun onlyDebugBuildsAcceptTheExactEmulatorLoopbackAddress() {
        val loopback = runCatching { endpoint("http://127.0.0.1:24562") }
        assertEquals(BuildConfig.DEBUG, loopback.isSuccess)
        for (host in listOf("localhost", "ip6-localhost", "[::1]", "127.0.0.2", "127.0.0.1.example", "10.0.2.2")) {
            assertTrue(host, runCatching { endpoint("http://$host:24562") }.isFailure)
        }
    }

    @Test fun httpRule() {
        assertEquals("https://gaia.example/api/v1/", endpoint("https://gaia.example").toString())
        listOf("https://u:p@localhost", "http://demo.example", "https://demo.example?a=b", "https://demo.example/other").forEach { url ->
            assertTrue(runCatching { endpoint(url) }.isFailure)
        }
    }

    @Test fun rejectsWrongTokenShapeEvenWhenNotRememberingDevice() {
        assertTrue(runCatching { Grant("other", "2027-01-01T00:00:00Z") }.isFailure)
    }
}
