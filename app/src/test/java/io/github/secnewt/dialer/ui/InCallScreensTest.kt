package io.github.secnewt.dialer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import io.github.secnewt.dialer.calls.AudioRoute
import io.github.secnewt.dialer.calls.AudioState
import io.github.secnewt.dialer.calls.CallPhase
import io.github.secnewt.dialer.calls.LiveCall
import io.github.secnewt.test.assertTextAtLeast
import io.github.secnewt.ui.NewtLook
import io.github.secnewt.ui.NewtLookTheme
import io.github.secnewt.ui.NewtTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Screenshots, accessibility checks and taps for the incoming-call and in-call screens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
@OptIn(ExperimentalRoborazziApi::class)
class InCallScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = 1_800_000_000_000L

    private val mom = LiveCall(
        id = "call-1",
        number = "5550197731",
        name = "Mom",
        phase = CallPhase.ACTIVE,
        connectedAtMillis = now - 125_000,
        canHold = true,
    )
    private val unknown = LiveCall(id = "call-2", number = "+1 972-555-0142", name = null, phase = CallPhase.RINGING)

    private fun render(name: String, dark: Boolean, fontScale: Float = 1f, terminal: Boolean = false, content: @Composable () -> Unit) =
        composeRule.renderScreen(name, dark, fontScale, terminal, content = content)

    private fun snapshot(name: String) {
        composeRule.onRoot().captureRoboImage("build/screenshots/$name.png")
        composeRule.onRoot().checkRoboAccessibility(
            RoborazziATFAccessibilityCheckOptions(
                failureLevel = RoborazziATFAccessibilityChecker.CheckLevel.Warning,
            ),
        )
        composeRule.assertTextAtLeast(16f)
    }

    @Composable
    private fun Screen(
        call: LiveCall,
        other: LiveCall? = null,
        audio: AudioState = AudioState(),
        actions: CallActions = CallActions(),
    ) = CallScreen(call = call, other = other, audio = audio, actions = actions, nowMillis = now)

    @Test
    fun incomingTerminalDark() = render("terminal_incall_incoming_contact_dark", dark = true, terminal = true) {
        Screen(mom.copy(phase = CallPhase.RINGING, connectedAtMillis = null))
    }

    @Test
    fun incomingSpamTerminalLight() = render("terminal_incall_incoming_spam_light", dark = false, terminal = true) {
        Screen(unknown.copy(spamLabel = "Likely spam"))
    }

    @Test
    fun incomingFromAContactDark() = render("incall_incoming_contact_dark", dark = true) {
        Screen(mom.copy(phase = CallPhase.RINGING, connectedAtMillis = null))
    }

    @Test
    fun incomingLikelySpamLight() = render("incall_incoming_spam_light", dark = false) {
        Screen(unknown.copy(spamLabel = "Likely spam"))
    }

    @Test
    fun incomingWhileOnACallLargestFont() = render("incall_incoming_waiting_dark_font200", dark = true, fontScale = 2f) {
        Screen(unknown, other = mom)
    }

    @Test
    fun inCallDark() = render("incall_active_dark", dark = true) { Screen(mom) }

    @Test
    fun inCallMutedOnSpeakerLight() = render("incall_muted-speaker_light", dark = false) {
        Screen(mom, audio = AudioState(route = AudioRoute.SPEAKER, muted = true))
    }

    @Test
    fun inCallWithBluetoothAndAHeldCallDark() = render("incall_bluetooth-held_dark", dark = true) {
        val available = setOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER, AudioRoute.BLUETOOTH)
        Screen(
            unknown.copy(phase = CallPhase.ACTIVE, connectedAtMillis = now - 5_000),
            other = mom.copy(phase = CallPhase.ON_HOLD),
            audio = AudioState(route = AudioRoute.BLUETOOTH, available = available),
        )
    }

    @Test
    fun inCallLargestFont() = render("incall_active_light_font200", dark = false, fontScale = 2f) { Screen(mom) }

    @Test
    fun callingDark() = render("incall_dialing_dark", dark = true) {
        Screen(mom.copy(phase = CallPhase.DIALING, connectedAtMillis = null))
    }

    @Test
    fun callEndedDark() = render("incall_ended_dark", dark = true) { Screen(mom.copy(phase = CallPhase.ENDED)) }

    @Test
    fun keypadOpenDark() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom) } }
        composeRule.onNodeWithText("Keypad").performClick()
        snapshot("incall_keypad_dark")
    }

    @Test
    fun answerAndDeclineReportTheCall() {
        val answered = mutableListOf<String>()
        val declined = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(unknown, actions = CallActions(onAnswer = { answered += it }, onDecline = { declined += it }))
            }
        }
        composeRule.onNodeWithText("Answer").performClick()
        composeRule.onNodeWithText("Decline").performClick()
        assertEquals(listOf("call-2"), answered)
        assertEquals(listOf("call-2"), declined)
    }

    @Test
    fun theTimerShowsHowLongTheCallHasGone() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom) } }
        composeRule.onNodeWithText("2:05").assertExists()
        composeRule.onNodeWithText("(555) 019-7731").assertExists()
    }

    @Test
    fun muteAndSpeakerAreSwitches() {
        val muted = mutableListOf<Boolean>()
        val routes = mutableListOf<AudioRoute>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(
                    mom,
                    audio = AudioState(route = AudioRoute.SPEAKER),
                    actions = CallActions(onMute = { muted += it }, onRoute = { routes += it }),
                )
            }
        }
        composeRule.onNodeWithContentDescription("Mute").assertIsOff().performClick()
        composeRule.onNodeWithContentDescription("Speaker").assertIsOn().performClick()
        assertEquals(listOf(true), muted)
        assertEquals(listOf(AudioRoute.EARPIECE), routes)
    }

    @Test
    fun keypadSendsTonesToTheCall() {
        val tones = mutableListOf<Pair<String, Char>>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(mom, actions = CallActions(onTone = { id, digit -> tones += id to digit }))
            }
        }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithContentDescription("1").performClick()
        composeRule.onNodeWithContentDescription("Pound").performClick()
        assertEquals(listOf("call-1" to '1', "call-1" to '#'), tones)
        composeRule.onNodeWithText("Hide keypad").performClick()
        composeRule.onNodeWithText("Mute").assertExists()
    }

    @Test
    fun keypadKeysAreEvenAndPasteClearsEndCallAt200pct() {
        copyToClipboard("hello")
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                NewtTheme(darkTheme = true) { Screen(mom.copy(name = "City Paratransit Office")) }
            }
        }
        composeRule.onNodeWithText("Keypad").performClick()
        fun bounds(description: String) =
            composeRule.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot
        // 1, * and # have no letters under them, but are as tall as the keys beside them.
        assertEquals(bounds("2").height, bounds("1").height, 0.5f)
        assertEquals(bounds("0").height, bounds("Star").height, 0.5f)
        assertEquals(bounds("0").height, bounds("Pound").height, 0.5f)
        // Paste and Hide keypad sit fully above End call, never under it.
        val endCallTop = composeRule.onNodeWithText("End call").fetchSemanticsNode().boundsInRoot.top
        val paste = composeRule.onNodeWithText("Paste").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val hide = composeRule.onNodeWithText("Hide keypad").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(paste.bottom <= endCallTop)
        assertTrue(hide.bottom <= endCallTop)
        // What Paste did shows beside it, in view, not up above the keys.
        composeRule.onNodeWithText("Paste").performClick()
        val note = composeRule.onNodeWithText("Nothing to paste. Copy a number first.").assertIsDisplayed()
        assertTrue(note.fetchSemanticsNode().boundsInRoot.bottom <= paste.top + 0.5f)
    }

    @Test
    fun pasteIsGoneOnceTheCallEnds() {
        var phase by mutableStateOf(CallPhase.ACTIVE)
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom.copy(phase = phase)) } }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithText("Paste").assertIsDisplayed()
        phase = CallPhase.ENDED
        composeRule.onNodeWithText("Paste").assertDoesNotExist()
        composeRule.onNodeWithText("Hide keypad").assertDoesNotExist()
    }

    private fun copyToClipboard(text: String) {
        ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("test", text))
    }

    @Test
    fun pasteAsksFirstThenSendsTheDigitsAsTones() {
        val log = mutableListOf<String>()
        copyToClipboard("4111 1111 1111 4242")
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(
                    mom,
                    actions = CallActions(
                        onToneStart = { id, digit -> log += "$id $digit" },
                        onToneStop = { log += "stop" },
                    ),
                )
            }
        }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithText("Paste").performClick()
        composeRule.onNodeWithText("Send 16 digits ending in 4242?").assertIsDisplayed()
        assertEquals(emptyList<String>(), log)
        composeRule.onNodeWithText("Send").performClick()
        composeRule.mainClock.advanceTimeBy(16 * 500L)
        composeRule.waitForIdle()
        assertEquals("4111111111114242".map { "call-1 $it" }, log.filter { it != "stop" })
        assertEquals(16, log.count { it == "stop" })
        // The card number never shows on screen.
        composeRule.onNodeWithText("4242", substring = true).assertDoesNotExist()
    }

    @Test
    fun cancellingThePasteSendsNothing() {
        val log = mutableListOf<Char>()
        copyToClipboard("PIN 1234")
        composeRule.setContent {
            NewtTheme(darkTheme = true) { Screen(mom, actions = CallActions(onToneStart = { _, d -> log += d })) }
        }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithText("Paste").performClick()
        composeRule.onNodeWithText("Send 1234?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Send 1234?").assertDoesNotExist()
        assertEquals(emptyList<Char>(), log)
    }

    @Test
    fun pastingWithNoDigitsSaysSo() {
        copyToClipboard("hello")
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom) } }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithText("Paste").performClick()
        composeRule.onNodeWithText("Nothing to paste. Copy a number first.").assertIsDisplayed()
    }

    @Test
    fun sendingPastedDigitsDark() {
        copyToClipboard("4111111111114242")
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom) } }
        composeRule.onNodeWithText("Keypad").performClick()
        composeRule.onNodeWithText("Paste").performClick()
        composeRule.onNodeWithText("Send").assertIsDisplayed()
        captureScreenRoboImage("build/screenshots/incall_paste_ask_dark.png")
        composeRule.onNodeWithText("Send").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("Send").performClick()
        composeRule.mainClock.advanceTimeBy(1_600L)
        snapshot("incall_paste_sending_dark")
    }

    @Test
    fun holdingTheCallersNumberCopiesIt() {
        copyToClipboard("")
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(mom) } }
        composeRule.onNodeWithText(formatCaller("5550197731")).performSemanticsAction(SemanticsActions.OnLongClick)
        val clip = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("5550197731", clip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun endCallHangsUp() {
        val ended = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) { Screen(mom, actions = CallActions(onHangUp = { ended += it })) }
        }
        composeRule.onNodeWithText("End call").performClick()
        assertEquals(listOf("call-1"), ended)
    }

    @Test
    fun swapPicksUpTheHeldCall() {
        var swapped = 0
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(
                    unknown.copy(phase = CallPhase.ACTIVE, connectedAtMillis = now),
                    other = mom.copy(phase = CallPhase.ON_HOLD),
                    actions = CallActions(onSwap = { swapped++ }),
                )
            }
        }
        composeRule.onNodeWithText("On hold: Mom").assertExists()
        composeRule.onNodeWithText("Swap").performClick()
        assertEquals(1, swapped)
    }

    @Test
    fun mergeJoinsTheHeldCall() {
        val merged = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(
                    unknown.copy(phase = CallPhase.ACTIVE, connectedAtMillis = now, canMerge = true),
                    other = mom.copy(phase = CallPhase.ON_HOLD),
                    actions = CallActions(onMerge = { merged += it }),
                )
            }
        }
        composeRule.onNodeWithText("Merge").performClick()
        assertEquals(listOf("call-2"), merged)
    }

    @Test
    fun noMergeButtonWhenTheNetworkCantMerge() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(
                    unknown.copy(phase = CallPhase.ACTIVE, connectedAtMillis = now),
                    other = mom.copy(phase = CallPhase.ON_HOLD),
                )
            }
        }
        composeRule.onNodeWithText("Merge").assertDoesNotExist()
    }

    @Test
    fun conferenceDark() = render("incall_conference_dark", dark = true) {
        val people = listOf(
            mom.copy(id = "call-3", parentId = "conf"),
            unknown.copy(id = "call-4", phase = CallPhase.ACTIVE, parentId = "conf"),
        )
        Screen(
            LiveCall(
                id = "conf",
                number = null,
                name = null,
                phase = CallPhase.ACTIVE,
                connectedAtMillis = now - 61_000,
                canHold = true,
                isConference = true,
                participants = people,
            ),
        )
    }

    @Test
    fun mergeAvailableLargestFont() = render("incall_merge_light_font200", dark = false, fontScale = 2f) {
        Screen(
            unknown.copy(phase = CallPhase.ACTIVE, connectedAtMillis = now - 5_000, canMerge = true),
            other = mom.copy(phase = CallPhase.ON_HOLD),
        )
    }

    private val ringingMom = mom.copy(phase = CallPhase.RINGING, connectedAtMillis = null, starred = true, numberType = "mobile")

    @Test
    fun incomingRedesignDark() = render("incall_incoming_redesign_dark", dark = true) { Screen(ringingMom) }

    @Test
    fun incomingRedesignTerminalLight() = render("terminal_incall_incoming_redesign_light", dark = false, terminal = true) { Screen(ringingMom) }

    @Test
    fun textBackDeclinesTheCall() {
        val texted = mutableListOf<String>()
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(ringingMom, actions = CallActions(onTextBack = { texted += it })) } }
        composeRule.onNodeWithText("Text back").performClick()
        assertEquals(listOf("call-1"), texted)
    }

    @Test
    fun silenceBecomesSilenced() {
        val silenced = mutableListOf<String>()
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(ringingMom, actions = CallActions(onSilence = { silenced += it })) } }
        composeRule.onNodeWithText("Silence").performClick()
        assertEquals(listOf("call-1"), silenced)
        composeRule.onNodeWithText("Silenced").assertIsNotEnabled()
        composeRule.onNodeWithText("Answer").assertIsEnabled()
    }

    @Test
    fun noTextBackForAHiddenNumber() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(unknown.copy(number = null)) } }
        composeRule.onNodeWithText("Text back").assertDoesNotExist()
        composeRule.onNodeWithText("Silence").assertExists()
    }

    @Test
    fun answerStaysOnScreenAt200pctWithALongName() = render("incall_incoming_long-name_light_font200", dark = false, fontScale = 2f) {
        Screen(ringingMom.copy(name = "Dr. Patel's office front desk", lastTalkedMillis = now - 86_400_000, lastTalkedSeconds = 240))
    }.also { composeRule.onNodeWithText("Answer").assertIsDisplayed() }

    @Test
    fun answerAndDeclineAreNotSideBySide() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Screen(ringingMom) } }
        val answer = composeRule.onNodeWithText("Answer").fetchSemanticsNode().boundsInRoot
        val decline = composeRule.onNodeWithText("Decline").fetchSemanticsNode().boundsInRoot
        assertTrue("Answer below Decline", answer.top >= decline.bottom)
    }

    @Test
    fun controlsSayTheirStateInWords() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                Screen(mom.copy(phase = CallPhase.ON_HOLD), audio = AudioState(muted = true, route = AudioRoute.SPEAKER))
            }
        }
        composeRule.onNodeWithText("Muted", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Speaker on", useUnmergedTree = true).assertExists()
        // The status at the top says "On hold" too.
        composeRule.onAllNodesWithText("On hold", useUnmergedTree = true).assertCountEquals(2)
        // Screen readers hear the control's name and its state, not a changing name.
        composeRule.onNodeWithContentDescription("Mute").assertIsOn()
        composeRule.onNodeWithContentDescription("Hold").assertIsOn()
    }
}
