package com.princeofworld.tvremote

import org.junit.Assert.assertEquals
import org.junit.Test

class LgWebOsRemoteClientTest {
    @Test
    fun mapsNavigationKeysToPointerInputFrames() {
        assertEquals("type:button\nname:UP\n\n", LgWebOsRemoteClient.pointerCommand("UP"))
        assertEquals("type:button\nname:DOWN\n\n", LgWebOsRemoteClient.pointerCommand("DOWN"))
        assertEquals("type:button\nname:LEFT\n\n", LgWebOsRemoteClient.pointerCommand("LEFT"))
        assertEquals("type:button\nname:RIGHT\n\n", LgWebOsRemoteClient.pointerCommand("RIGHT"))
        assertEquals("type:button\nname:ENTER\n\n", LgWebOsRemoteClient.pointerCommand("ENTER"))
        assertEquals("type:button\nname:BACK\n\n", LgWebOsRemoteClient.pointerCommand("BACK"))
        assertEquals("type:button\nname:HOME\n\n", LgWebOsRemoteClient.pointerCommand("HOME"))
    }

    @Test
    fun mapsVolumeKeysToSsapCommands() {
        assertEquals("ssap://audio/volumeUp", LgWebOsRemoteClient.volumeUri(24))
        assertEquals("ssap://audio/volumeDown", LgWebOsRemoteClient.volumeUri(25))
    }

    @Test
    fun includesClientKeyOnReRegistration() {
        val payload = LgWebOsRemoteClient.registrationPayload("stored-key")
        assertEquals("stored-key", payload.optString("client-key"))
        assertEquals("PROMPT", payload.optString("pairingType"))
    }
}
