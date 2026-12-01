package com.princeofworld.tvremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungRemoteClientTest {
    @Test
    fun detectsSamsungSmartTvApiResponse() {
        val body = """{"device":{"modelName":"QLED"},"remote":"1.0","type":"Samsung SmartTV"}"""
        assertTrue(SamsungRemoteClient.isSamsungApiResponse(body))
    }

    @Test
    fun rejectsUnrelatedDeviceApiResponse() {
        val body = """{"device":{"modelName":"Other"},"remote":"1.0","type":"Generic TV"}"""
        assertFalse(SamsungRemoteClient.isSamsungApiResponse(body))
    }

    @Test
    fun mapsNavigationAndMediaKeys() {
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
    fun rejectsUnsupportedKeys() {
        SamsungRemoteClient.keyName(999)
    }
}
