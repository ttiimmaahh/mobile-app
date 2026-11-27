package io.music_assistant.client.support

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import io.music_assistant.client.support.pages.ConnectPage
import io.music_assistant.client.support.pages.HomePage
import io.music_assistant.client.support.pages.assertOnPage
import io.music_assistant.client.ui.compose.App
import io.music_assistant.client.ui.utils.DeviceChrome

/**
 * [deviceChrome] stands in for the window geometry that iOS reports, and [floatingGlassBars] for the flag that
 * iOS passes to float the bottom bars. Both can read state.
 */
fun launchApp(
    composeTestRule: ComposeContentTestRule,
    floatingGlassBars: () -> Boolean = { false },
    reduceMotion: () -> Boolean = { false },
    deviceChrome: () -> DeviceChrome = { DeviceChrome.None },
): ConnectPage {
    composeTestRule.setContent {
        App(deviceChrome = deviceChrome(), floatingGlassBars = floatingGlassBars(), reduceMotion = reduceMotion)
    }

    return ConnectPage(composeTestRule).assertOnPage()
}

fun launchLoggedInApp(
    composeTestRule: ComposeContentTestRule,
    fakeServiceClient: FakeServiceClient,
    floatingGlassBars: () -> Boolean = { false },
    reduceMotion: () -> Boolean = { false },
    deviceChrome: () -> DeviceChrome = { DeviceChrome.None },
): HomePage {
    return launchApp(composeTestRule, floatingGlassBars, reduceMotion, deviceChrome)
        .connect()
        .login(fakeServiceClient.username, fakeServiceClient.password)
}
