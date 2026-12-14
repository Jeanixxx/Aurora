package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EurekaTrustTest {
    private val cert = "abc".toByteArray()

    @Test fun theFingerprintMatchesWithColonsAndAnyCase() {
        val real = EurekaTrust.sha256(cert)
        assertEquals(64, real.length)
        assertTrue(EurekaTrust.matches(real, real.uppercase().chunked(2).joinToString(":")))
    }

    @Test fun noFingerprintOrAWrongOneTrustsNobody() {
        val real = EurekaTrust.sha256(cert)
        assertFalse(EurekaTrust.matches(real, ""))
        assertFalse(EurekaTrust.matches(real, "1234"))
        assertFalse(EurekaTrust.matches(real, EurekaTrust.sha256("otra".toByteArray())))
    }

    @Test fun onlyAUidThatIsExactlyEurekaPasses() {
        assertTrue(EurekaTrust.isEurekaPackage(listOf("mx.eureka.app")))
        assertFalse(EurekaTrust.isEurekaPackage(listOf("mx.eureka.app", "com.otra")))
        assertFalse(EurekaTrust.isEurekaPackage(listOf("com.otra")))
        assertFalse(EurekaTrust.isEurekaPackage(null))
    }
}
