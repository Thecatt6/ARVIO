package com.arflix.tv.core.plugin

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class PublicProviderAddressTest {
    @Test fun publicAddressesAccepted() {
        for (ip in listOf("8.8.8.8", "1.1.1.1", "2606:4700:4700::1111"))
            assertTrue(ip, isPublicProviderAddress(InetAddress.getByName(ip)))
    }
    @Test fun privateAndSpecialAddressesRejected() {
        for (ip in listOf("0.0.0.0", "127.0.0.1", "10.0.0.1", "192.168.1.1",
            "172.16.0.1", "100.64.0.1", "169.254.169.254", "192.0.2.1",
            "198.18.0.1", "203.0.113.1", "224.0.0.1", "::", "::1", "fc00::1",
            "fe80::1", "2001:db8::1", "::ffff:127.0.0.1"))
            assertFalse(ip, isPublicProviderAddress(InetAddress.getByName(ip)))
    }
}
