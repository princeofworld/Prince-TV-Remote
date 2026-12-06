package com.princeofworld.tvremote

import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteLayoutInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun dpadAndAllFiveQuickLaunchTilesArePresentAndWithinExpectedBounds() {
        val density = composeRule.activity.resources.displayMetrics.density
        val dpad = composeRule.onNodeWithTag("remote-dpad").fetchSemanticsNode().boundsInRoot
        assertEquals(220f * density, dpad.width, 2f)
        assertEquals(220f * density, dpad.height, 2f)

        val tiles = listOf("youtube", "play_store", "chrome", "netflix", "instagram").map { app ->
            val tile = composeRule.onNodeWithTag("quick-launch-$app")
            tile.assertExists().assertIsDisplayed()
            tile.fetchSemanticsNode().boundsInRoot
        }
        tiles.forEach { assertTrue(it.width >= 70f * density) }
        assertEquals(tiles[0].center.y, tiles[1].center.y, 2f)
        assertEquals(tiles[1].center.y, tiles[2].center.y, 2f)
        assertTrue(tiles[3].top > tiles[0].bottom)
        assertEquals(tiles[3].center.y, tiles[4].center.y, 2f)
    }

    @Test
    fun muteIsHorizontallyCenteredBetweenVolumeAndChannelPills() {
        val volume = composeRule.onNodeWithTag("volume-pill").fetchSemanticsNode().boundsInRoot
        val mute = composeRule.onNodeWithTag("mute-control").fetchSemanticsNode().boundsInRoot
        val channel = composeRule.onNodeWithTag("channel-pill").fetchSemanticsNode().boundsInRoot
        assertEquals((volume.center.x + channel.center.x) / 2f, mute.center.x, 2f)
        assertTrue(mute.center.y >= volume.top && mute.center.y <= volume.bottom)
    }

    @Test
    fun bottomNavigationButtonsRemainVisibleInsideTheScreen() {
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        listOf("back", "home", "settings").forEach { label ->
            val button = composeRule.onNodeWithTag("bottom-$label")
            button.assertExists().assertIsDisplayed()
            val bounds = button.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= root.left)
            assertTrue(bounds.right <= root.right)
            assertTrue(bounds.top >= root.top)
            assertTrue(bounds.bottom <= root.bottom)
        }
    }
}
