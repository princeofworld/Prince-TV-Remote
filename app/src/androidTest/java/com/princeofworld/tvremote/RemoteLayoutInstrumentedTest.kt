package com.princeofworld.tvremote

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.assertTrue
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class RemoteLayoutInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun remoteControlsAndFiveQuickLaunchTargetsAreVisible() {
        compose.onNodeWithTag("remote_dpad").assertIsDisplayed()
        compose.onNodeWithTag("mute_button").assertIsDisplayed()
        compose.onNodeWithTag("volume_pill").assertIsDisplayed()
        compose.onNodeWithTag("channel_pill").assertIsDisplayed()
        listOf("youtube", "play_store", "chrome", "netflix", "instagram").forEach {
            compose.onNodeWithTag("quick_" + it).assertIsDisplayed()
        }
        compose.onNodeWithTag("bottom_navigation").assertIsDisplayed()
    }

    @Test
    fun muteIsCenteredBetweenSidePillsAndBelowDpad() {
        val dpad = compose.onNodeWithTag("remote_dpad").fetchSemanticsNode().boundsInRoot
        val mute = compose.onNodeWithTag("mute_button").fetchSemanticsNode().boundsInRoot
        val volume = compose.onNodeWithTag("volume_pill").fetchSemanticsNode().boundsInRoot
        val channel = compose.onNodeWithTag("channel_pill").fetchSemanticsNode().boundsInRoot
        val muteCenterX = (mute.left + mute.right) / 2f
        val dpadCenterX = (dpad.left + dpad.right) / 2f
        val volumeCenterX = (volume.left + volume.right) / 2f
        val channelCenterX = (channel.left + channel.right) / 2f
        assertTrue("Mute must be horizontally centered under the D-pad", abs(muteCenterX - dpadCenterX) <= 4f)
        assertTrue("Mute must remain between volume and channel controls", muteCenterX > volumeCenterX && muteCenterX < channelCenterX)
        assertTrue("Mute must sit below the D-pad", mute.top >= dpad.bottom)
    }

    @Test
    fun bottomNavigationRemainsInsideAvailableScreenBounds() {
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val bottom = compose.onNodeWithTag("bottom_navigation").fetchSemanticsNode().boundsInRoot
        assertTrue("Bottom navigation must not extend below the screen", bottom.bottom <= root.bottom)
        assertTrue("Bottom navigation must remain within horizontal bounds", bottom.left >= root.left && bottom.right <= root.right)
    }
}