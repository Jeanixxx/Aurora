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

    @Test fun aShortNameMustReallyPointInsideTheTailnet() {
        val tailscale = { _: String -> listOf("100.101.5.7", "fd7a:115c:a1e0::5%tailscale0") }
        val hostileWifi = { _: String -> listOf("203.0.113.9") }
        assertNull(HubUrlPolicy.resolvedProblem("http://desktop-kjg0e0q:8765", tailscale))
        assertNotNull(HubUrlPolicy.resolvedProblem("http://desktop-kjg0e0q:8765", hostileWifi))
        assertNotNull(HubUrlPolicy.resolvedProblem("http://pc.local:8765", hostileWifi))
    }

    /** 0.35.2: con Tailscale apagado, el Wi-Fi de un café puede contestar que la PC es otro aparato de su red. */
    @Test fun aShortNameThatPointsToTheLocalWifiNeverGetsThePassword() {
        for (ip in listOf("192.168.1.66", "10.0.0.9", "172.16.0.4", "127.0.0.1", "fe80::1%wlan0", "fd00::9"))
            assertNotNull(ip, HubUrlPolicy.resolvedProblem("http://desktop-kjg0e0q:8765") { listOf(ip) })
        assertNotNull(HubUrlPolicy.resolvedProblem("http://desktop-kjg0e0q:8765") { listOf("100.101.5.7", "192.168.1.66") })
        assertNull(HubUrlPolicy.resolvedProblem("http://192.168.1.20:8765") { throw AssertionError("una IP escrita a mano no se busca") })
    }

    @Test fun literalAddressesHttpsAndUnresolvableNamesNeedNoLookup() {
        val boom = { _: String -> throw AssertionError("no debía resolver") }
        assertNull(HubUrlPolicy.resolvedProblem("http://100.101.5.7:8765", boom))
        assertNull(HubUrlPolicy.resolvedProblem("https://hub.example.com", boom))
        assertNull(HubUrlPolicy.resolvedProblem("http://desktop-kjg0e0q:8765") { throw java.net.UnknownHostException() })
    }
}
