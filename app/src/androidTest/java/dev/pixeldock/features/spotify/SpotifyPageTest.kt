package dev.pixeldock.features.spotify

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.pixeldock.ui.DockTheme
import dev.pixeldock.ui.Moods
import dev.pixeldock.ui.PageEnv
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpotifyPageTest {
    @get:Rule val rule = createComposeRule()

    private val wide = PageEnv(landscape = true, chrome = true, active = true, night = false)

    private fun page(ui: SpotifyUi) = rule.setContent {
        DockTheme {
            SpotifyPage(ui, Moods.Neon, wide, {}, {}, {}, {}, {}, {})
        }
    }

    @Test fun unlinkedPageOffersOneConnectPill() {
        page(SpotifyUi())
        rule.onNodeWithText("Link your Spotify").assertIsDisplayed()
        rule.onNodeWithText("Connect Spotify").assertIsDisplayed()
    }

    @Test fun unlinkedPageWithoutAClientIdHidesThePill() {
        page(SpotifyUi(canConnect = false, message = "Add spotify.clientId to local.properties"))
        rule.onNodeWithText("Connect Spotify").assertDoesNotExist()
        rule.onNodeWithText("Add spotify.clientId to local.properties").assertIsDisplayed()
    }

    @Test fun playingPageShowsTrackAndTransport() {
        val track = SpotifyTrack(
            "The Less I Know The Better", "Tame Impala", "Currents", null,
            216_000, 72_000, System.currentTimeMillis(),
        )
        page(SpotifyUi(linked = true, track = track, device = "MacBook Pro", playing = true))
        rule.onNodeWithText("The Less I Know The Better").assertIsDisplayed()
        rule.onNodeWithText("Tame Impala · Currents").assertIsDisplayed()
        rule.onNodeWithContentDescription("Play or pause").assertIsDisplayed()
        rule.onNodeWithContentDescription("Next track").assertIsDisplayed()
        rule.onNodeWithText("1:12").assertIsDisplayed()
        rule.onNodeWithText("3:36").assertIsDisplayed()
    }

    @Test fun idleDeviceOffersPlay() {
        page(SpotifyUi(linked = true, device = "MacBook Pro"))
        rule.onNodeWithText("READY").assertIsDisplayed()
        rule.onNodeWithText("MacBook Pro · Tap play").assertIsDisplayed()
    }

    @Test fun noActiveDeviceAsksToOpenSpotify() {
        page(SpotifyUi(linked = true))
        rule.onNodeWithText("NOTHING PLAYING").assertIsDisplayed()
        rule.onNodeWithText("Open Spotify on a device").assertIsDisplayed()
    }

    @Test fun noDeviceDisablesEverything() {
        page(SpotifyUi(linked = true))
        rule.onNodeWithContentDescription("Play or pause").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Next track").assertIsNotEnabled()
    }

    @Test fun idleDeviceEnablesPlayButNotSkip() {
        page(SpotifyUi(linked = true, device = "MacBook Pro"))
        rule.onNodeWithContentDescription("Play or pause").assertIsEnabled()
        rule.onNodeWithContentDescription("Next track").assertIsNotEnabled()
    }

    @Test fun landscapePanelStaysClearOfTheDockLane() {
        val track = SpotifyTrack(
            "The Less I Know The Better (Remastered 2020 Edition)",
            "Tame Impala", "Currents", null, 216_000, 72_000, System.currentTimeMillis(),
        )
        page(SpotifyUi(linked = true, track = track, device = "MacBook Pro", playing = true, volume = 55))
        val volume = rule.onNodeWithContentDescription("Volume").getUnclippedBoundsInRoot()
        val limit = rule.onRoot().getUnclippedBoundsInRoot().bottom - 64.dp
        assertTrue("device row ends at ${volume.bottom}, dock lane starts at $limit", volume.bottom <= limit)
    }
}
