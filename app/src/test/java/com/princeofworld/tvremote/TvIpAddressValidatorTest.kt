package com.princeofworld.tvremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvIpAddressValidatorTest {
    @Test fun acceptsHotspotAndWifiIpv4Addresses() {
        assertTrue(TvIpAddressValidator.isValidIpv4("192.168.43.120"))
        assertTrue(TvIpAddressValidator.isValidIpv4("192.168.1.255"))
    }

    @Test fun rejectsHostnamesMalformedAddressesAndOutOfRangeOctets() {
        assertFalse(TvIpAddressValidator.isValidIpv4("tv.local"))
        assertFalse(TvIpAddressValidator.isValidIpv4("192.168.43.256"))
        assertFalse(TvIpAddressValidator.isValidIpv4("192.168.1"))
        assertFalse(TvIpAddressValidator.isValidIpv4("192.168.001.2"))
        assertFalse(TvIpAddressValidator.isValidIpv4("2001:db8::1"))
    }
}
