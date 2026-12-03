package com.princeofworld.tvremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for protocol-specific key translation and device identification. */
class MultiBrandDriverProtocolTest {

    @Test
    fun rokuMapsAllRemoteButtons() {
        assertEquals("Up", RokuRemoteClient.keyName(19))
        assertEquals("Select", RokuRemoteClient.keyName(23))
        assertEquals("PowerOff", RokuRemoteClient.keyName(26))
        assertEquals("VolumeMute", RokuRemoteClient.keyName(164))
        assertEquals("ChannelUp", RokuRemoteClient.keyName(166))
        assertEquals("ChannelDown", RokuRemoteClient.keyName(167))
    }

    @Test
    fun samsungMapsNavigationAndMediaKeys() {
        assertEquals("KEY_UP", SamsungRemoteClient.keyName(19))
        assertEquals("KEY_DOWN", SamsungRemoteClient.keyName(20))
        assertEquals("KEY_LEFT", SamsungRemoteClient.keyName(21))
        assertEquals("KEY_RIGHT", SamsungRemoteClient.keyName(22))
        assertEquals("KEY_ENTER", SamsungRemoteClient.keyName(23))
        assertEquals("KEY_RETURN", SamsungRemoteClient.keyName(4))
        assertEquals("KEY_HOME", SamsungRemoteClient.keyName(3))
        assertEquals("KEY_VOLUP", SamsungRemoteClient.keyName(24))
        assertEquals("KEY_VOLDOWN", SamsungRemoteClient.keyName(25))
    }

    @Test(expected = IllegalArgumentException::class)
    fun samsungRejectsUnsupportedKey() {
        SamsungRemoteClient.keyName(999)
    }

    @Test
    fun vendorDiscoveryPrefersSecurePortsAndReportsLegacyFallbacks() {
        assertEquals(8002, SamsungRemoteClient.preferredApiPort(true, true))
        assertEquals(8001, SamsungRemoteClient.preferredApiPort(false, true))
        assertEquals(null, SamsungRemoteClient.preferredApiPort(false, false))
        assertEquals(3001, LgWebOsRemoteClient.preferredPort(true, true))
        assertEquals(3000, LgWebOsRemoteClient.preferredPort(false, true))
        assertEquals(null, LgWebOsRemoteClient.preferredPort(false, false))
    }

    @Test
    fun lgWebOsMapsPointerAndVolumeCommands() {
        assertEquals("type:button\nname:UP\n\n", LgWebOsRemoteClient.pointerCommand("UP"))
        assertEquals("type:button\nname:ENTER\n\n", LgWebOsRemoteClient.pointerCommand("ENTER"))
        assertEquals("ssap://audio/volumeUp", LgWebOsRemoteClient.volumeUri(24))
        assertEquals("ssap://audio/volumeDown", LgWebOsRemoteClient.volumeUri(25))
    }

    @Test(expected = IllegalArgumentException::class)
    fun lgWebOsRejectsUnknownPointerCommand() {
        LgWebOsRemoteClient.pointerCommand("POWER")
    }

    @Test
    fun lgRegistrationRequestsUserApprovalAndStoresPermissions() {
        val payload = LgWebOsRemoteClient.registrationPayload(null)
        assertEquals("PROMPT", payload.getString("pairingType"))
        assertTrue(payload.getJSONObject("manifest").getJSONArray("permissions").length() > 0)
    }

    @Test
    fun rokuIdentificationRequiresVendorAndTvFlag() {
        val valid = "<root><vendor-name>Roku</vendor-name><is-tv>true</is-tv></root>"
        val wrongVendor = "<root><vendor-name>Other</vendor-name><is-tv>true</is-tv></root>"
        val notTv = "<root><vendor-name>Roku</vendor-name><is-tv>false</is-tv></root>"
        assertTrue(RokuRemoteClient.isRokuDeviceInfo(valid))
        assertFalse(RokuRemoteClient.isRokuDeviceInfo(wrongVendor))
        assertFalse(RokuRemoteClient.isRokuDeviceInfo(notTv))
    }

    @Test
    fun samsungApiIdentificationRequiresRemoteDeviceResponse() {
        assertTrue(
            SamsungRemoteClient.isSamsungApiResponse(
                """{"device":{"name":"TV"},"remote":{"isSupport":true},"model":"Samsung"}"""
            )
        )
        assertFalse(SamsungRemoteClient.isSamsungApiResponse("""{"device":{"name":"TV"}}"""))
    }
}
