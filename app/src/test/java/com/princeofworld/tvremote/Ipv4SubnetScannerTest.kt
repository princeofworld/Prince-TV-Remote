package com.princeofworld.tvremote

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ipv4SubnetScannerTest {
    private fun ipv4(value: String) = InetAddress.getByName(value) as Inet4Address

    @Test fun scansEntireSmallHotspotSubnetAndExcludesPhone() {
        val peers = Ipv4SubnetScanner.candidates(ipv4("192.168.43.1"), 24).map { it.host }
        assertEquals(253, peers.size)
        assertFalse(peers.contains("192.168.43.1"))
        assertTrue(peers.contains("192.168.43.2"))
        assertTrue(peers.contains("192.168.43.254"))
    }

    @Test fun scansBothRequestedCommonHotspotAndWifiSubnets() {
        val hotspot = Ipv4SubnetScanner.candidates(ipv4("192.168.43.1"), 24).map { it.host }.toSet()
        val wifi = Ipv4SubnetScanner.candidates(ipv4("192.168.1.1"), 24).map { it.host }.toSet()
        assertEquals(253, hotspot.size)
        assertEquals(253, wifi.size)
        assertTrue(hotspot.contains("192.168.43.254"))
        assertTrue(wifi.contains("192.168.1.254"))
        assertFalse(hotspot.contains("192.168.43.1"))
        assertFalse(wifi.contains("192.168.1.1"))
    }

    @Test fun samplesAroundPhoneOnLargePrivateSubnet() {
        val peers = Ipv4SubnetScanner.candidates(ipv4("10.20.30.40"), 16).map { it.host }
        assertEquals(1022, peers.size)
        assertTrue(peers.contains("10.20.28.41"))
        assertTrue(peers.contains("10.20.32.38"))
        assertFalse(peers.contains("10.20.30.40"))
    }

    @Test fun rejectsUnsupportedAndNonPrivateSubnets() {
        assertTrue(Ipv4SubnetScanner.candidates(ipv4("192.168.1.2"), 31).isEmpty())
        assertTrue(Ipv4SubnetScanner.candidates(ipv4("8.8.8.8"), 24).isEmpty())
    }
}
