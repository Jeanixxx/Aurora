package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HubUrlPolicyTest {
    @Test fun httpsIsAlwaysFine() = assertNull(HubUrlPolicy.problem("https://mi-hub.example.com"))

    @Test fun tailscaleAndPrivateNetworksMayUseHttp() {
        for (u in listOf(
            "http://desktop-kjg0e0q:8765", "http://mihub.tail1234.ts.net:8765", "http://100.101.102.103:8765",
            "http://192.168.1.20:8765", "http://10.0.0.5:8765", "http://172.16.4.1:8765", "http://localhost:8765",
            "http://127.0.0.1:8765", "http://[fd7a:115c:a1e0::1]:8765", "http://pc.local:8765",
        )) assertNull(u, HubUrlPolicy.problem(u))
    }

    @Test fun publicHostsCannotReceiveThePasswordInTheClear() {
        for (u in listOf("http://example.com", "http://8.8.8.8:8765", "http://172.32.0.1", "http://100.128.0.1", "http://hub.mi-dominio.mx:8765"))
            assertNotNull(u, HubUrlPolicy.problem(u))
    }

    @Test fun garbageIsRejectedWithAReadableReason() {
        assertEquals("La dirección no es válida.", HubUrlPolicy.problem("esto no es una url"))
        assertNotNull(HubUrlPolicy.problem("ftp://hub:21"))
    }
}
