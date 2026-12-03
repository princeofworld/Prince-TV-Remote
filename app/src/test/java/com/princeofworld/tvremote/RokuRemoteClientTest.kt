package com.princeofworld.tvremote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RokuRemoteClientTest {
    @Test
    fun recognizesRokuTvUsingEcpVendorName() {
        val xml = """
            <device-info>
                <vendor-name>Roku</vendor-name>
                <model-name>Roku TV</model-name>
                <is-tv>true</is-tv>
            </device-info>
        """.trimIndent()

        assertTrue(RokuRemoteClient.isRokuDeviceInfo(xml))
    }

    @Test
    fun recognizesWhitespaceAndCaseDifferences() {
        val xml = "<device-info><VENDOR-NAME> Roku </VENDOR-NAME><IS-TV> true </IS-TV></device-info>"

        assertTrue(RokuRemoteClient.isRokuDeviceInfo(xml))
    }

    @Test
    fun rejectsRokuStreamingPlayerWhenNotATv() {
        val xml = "<device-info><vendor-name>Roku</vendor-name><is-tv>false</is-tv></device-info>"

        assertFalse(RokuRemoteClient.isRokuDeviceInfo(xml))
    }

    @Test
    fun rejectsOtherManufacturers() {
        val xml = "<device-info><vendor-name>TCL</vendor-name><is-tv>true</is-tv></device-info>"

        assertFalse(RokuRemoteClient.isRokuDeviceInfo(xml))
    }

    @Test
    fun rejectsMissingVendorMetadata() {
        val xml = "<device-info><device-type>Roku</device-type><is-tv>true</is-tv></device-info>"

        assertFalse(RokuRemoteClient.isRokuDeviceInfo(xml))
    }
    @Test
    fun extractsStableSerialNumberForAutoReconnect() {
        val xml = "<device-info><vendor-name>Roku</vendor-name><is-tv>true</is-tv><serial-number>ABC12345</serial-number></device-info>"
        assertTrue(RokuRemoteClient.deviceIdentityFromXml(xml) == "roku:ABC12345")
    }

    @Test
    fun fallsBackToUdnWhenSerialNumberIsMissing() {
        val xml = "<device-info><vendor-name>Roku</vendor-name><is-tv>true</is-tv><udn>uuid:roku-device-1</udn></device-info>"
        assertTrue(RokuRemoteClient.deviceIdentityFromXml(xml) == "roku:uuid:roku-device-1")
    }

}
