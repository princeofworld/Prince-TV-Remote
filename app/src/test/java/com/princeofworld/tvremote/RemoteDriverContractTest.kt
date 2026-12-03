package com.princeofworld.tvremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDriverContractTest {
    @Test fun everyExistingControlHasOneSharedRemoteKey() {
        assertEquals(RemoteKey.UP, RemoteKey.fromAndroidCode(19))
        assertEquals(RemoteKey.OK, RemoteKey.fromAndroidCode(23))
        assertEquals(RemoteKey.POWER, RemoteKey.fromAndroidCode(26))
        assertEquals(RemoteKey.MUTE, RemoteKey.fromAndroidCode(164))
        assertEquals(RemoteKey.CHANNEL_DOWN, RemoteKey.fromAndroidCode(167))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownControlCodeIsRejected() {
        RemoteKey.fromAndroidCode(999)
    }

    @Test fun commonAppsHaveStableDisplayNamesAndRokuIds() {
        assertEquals("YouTube", AppTarget.YOUTUBE.displayName)
        assertEquals("837", AppTarget.YOUTUBE.rokuId)
        assertEquals("12", AppTarget.NETFLIX.rokuId)
        assertTrue(AppTarget.CHROME.rokuId == null)
    }
}
