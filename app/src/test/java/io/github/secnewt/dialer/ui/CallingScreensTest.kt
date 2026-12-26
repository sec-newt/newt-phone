package io.github.secnewt.dialer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import io.github.secnewt.dialer.announce.AnnounceMode
import io.github.secnewt.dialer.calls.CallHistory
import io.github.secnewt.dialer.calls.CallKind
import io.github.secnewt.dialer.calls.LoggedCall
import io.github.secnewt.dialer.contacts.Contact
import io.github.secnewt.dialer.contacts.PhoneEntry
import io.github.secnewt.dialer.screening.CallAction
import io.github.secnewt.dialer.screening.Reason
import io.github.secnewt.dialer.screening.ScreenedCall
import io.github.secnewt.dialer.screening.Verification
import io.github.secnewt.ui.NewtLook
import io.github.secnewt.ui.NewtLookTheme
import io.github.secnewt.ui.NewtTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime

/** Screenshots, accessibility checks and taps for Recents and the dialpad. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
@OptIn(ExperimentalRoborazziApi::class)
class CallingScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone = ZoneId.of("America/Chicago")
    private val now = ZonedDateTime.of(2026, 10, 6, 18, 0, 0, 0, zone)
    private fun ago(hours: Long) = now.minusHours(hours).toInstant().toEpochMilli()

    private val calls = listOf(
        LoggedCall(1, "5550197731", null, CallKind.MISSED, ago(1)),
        LoggedCall(2, "5550123456", "Mom", CallKind.INCOMING, ago(2), durationSeconds = 754),
        LoggedCall(3, "5550123456", "Mom", CallKind.INCOMING, ago(3), durationSeconds = 30),
        LoggedCall(4, "5550142290", "Alex Rivera", CallKind.OUTGOING, ago(26), durationSeconds = 95),
        LoggedCall(5, null, null, CallKind.MISSED, ago(30)),
        LoggedCall(6, "8005550000", null, CallKind.BLOCKED, ago(50)),
    )
    private val screened = listOf(
        ScreenedCall(ago(1), "5550197731", Verification.FAILED, CallAction.SILENCE, Reason.FAILED_VERIFICATION),
        ScreenedCall(ago(50), "8005550000", Verification.NONE, CallAction.BLOCK, Reason.BLOCK_LIST, enforced = true),
    )
    private val contacts = listOf(
        Contact(1, "Mom", starred = true, phones = listOf(PhoneEntry("5550123456", "Mobile"))),
        Contact(2, "Mona's bakery", starred = false, phones = listOf(PhoneEntry("5550129999", "Work"))),
    )

    private fun render(name: String, dark: Boolean, fontScale: Float = 1f, terminal: Boolean = false, content: @Composable () -> Unit) =
        composeRule.renderScreen(name, dark, fontScale, terminal, content = content)

    @Composable
    private fun Recents(
        hasAccess: Boolean = true,
        roleHeld: Boolean = true,
        onCall: (String) -> Unit = {},
        onNumberAction: (NumberAction, String) -> Unit = { _, _ -> },
    ) =
        Scaffold(bottomBar = { DialerTabBar(selected = Tab.RECENTS, onSelect = {}) }) { padding ->
            Box(Modifier.padding(padding)) {
                RecentsScreen(
                    groups = CallHistory.group(calls, zone),
                    hasAccess = hasAccess,
                    screened = screened,
                    roleHeld = roleHeld,
                    onOpenSettings = {},
                    onEnableSpamProtection = {},
                    onAllowAccess = {},
                    onCall = onCall,
                    now = now,
                    onNumberAction = onNumberAction,
                    isBlocked = { it == "8005550000" },
                )
            }
        }

    @Composable
    private fun Pad(number: String) = DialpadScreen(number, {}, contacts, onCall = {}, onBack = {})

    /** Black ICE: the colors Newt Home shares with `ice on`. */
    @Test
    fun recentsIce() = composeRule.renderScreen("ice_recents_dark", dark = true, ice = true) { Recents() }

    @Test
    fun recentsIceTerminal() = composeRule.renderScreen("ice_terminal_recents_dark", dark = true, terminal = true, ice = true) { Recents() }

    @Test
    fun recentsIceLargestFont() = composeRule.renderScreen("ice_recents_dark_font200", dark = true, fontScale = 2f, ice = true) { Recents() }

    @Test
    fun dialpadIce() = composeRule.renderScreen("ice_dialpad_dark", dark = true, ice = true) { Pad("5550197731") }

    @Test
    fun recentsTerminalDark() = composeRule.renderScreen("terminal_recents_dark", dark = true, terminal = true) { Recents() }

    @Test
    fun recentsTerminalLight() = composeRule.renderScreen("terminal_recents_light", dark = false, terminal = true) { Recents() }

    @Test
    fun recentsTerminalLargestFont() = composeRule.renderScreen("terminal_recents_dark_font200", dark = true, fontScale = 2f, terminal = true) { Recents() }

    @Test
    fun recentsDark() = composeRule.renderScreen("recents_dark", dark = true) { Recents() }

    @Test
    fun recentsLight() = composeRule.renderScreen("recents_light", dark = false) { Recents() }

    @Test
    fun recentsLargestFont() = composeRule.renderScreen("recents_dark_font200", dark = true, fontScale = 2f) { Recents() }

    @Test
    fun recentsOlderCallsLargestFont() = composeRule.renderScreen(
        "recents_older_dark_font200",
        dark = true,
        fontScale = 2f,
        scrollTo = "Blocked number",
    ) { Recents() }

    @Test
    fun recentsNoAccess() = composeRule.renderScreen("recents_no-access_dark", dark = true) { Recents(hasAccess = false, roleHeld = false) }

    @Test
    fun dialpadEmptyDark() = render("dialpad_empty_dark", dark = true) { Pad("") }

    @Test
    fun dialpadTypingDark() = render("dialpad_typing_dark", dark = true) { Pad("555012") }

    @Test
    fun dialpadLargestFont() = render("dialpad_light_font200", dark = false, fontScale = 2f) { Pad("5550197731") }

    @Test
    fun spamRowHasWordsNotJustColor() {
        composeRule.showScreen { Recents() }
        composeRule.onNode(hasText("Likely spam") and hasClickAction()).assertExists()
    }

    @Test
    fun statusLivesInSettingsNotOnRecents() {
        var enabled = 0
        composeRule.showScreen {
            RecentsScreen(
                groups = CallHistory.group(calls, zone), hasAccess = true, screened = screened, roleHeld = true,
                onOpenSettings = {}, onEnableSpamProtection = { enabled++ },
                onAllowAccess = {}, onCall = {}, now = now,
            )
        }
        composeRule.onNodeWithText("Spam: Watching").assertDoesNotExist()
        composeRule.onNodeWithText("Announce: Always").assertDoesNotExist()
        composeRule.onNodeWithText("Turn on spam protection").assertDoesNotExist()
    }

    @Test
    fun recentsStillAsksToTurnOnSpamProtectionWhenItIsOff() {
        var enabled = 0
        composeRule.showScreen {
            RecentsScreen(
                groups = CallHistory.group(calls, zone), hasAccess = true, screened = screened, roleHeld = false,
                onOpenSettings = {}, onEnableSpamProtection = { enabled++ },
                onAllowAccess = {}, onCall = {}, now = now,
            )
        }
        composeRule.onNodeWithText("Turn on spam protection").performClick()
        assertEquals(1, enabled)
    }

    @Test
    fun numbersAreNeverCutOffAt200pct() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                NewtTheme(darkTheme = true) { Recents() }
            }
        }
        val node = composeRule.onNodeWithText("(555) 019-7731", useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.single()
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
    }

    @Test
    fun callButtonIsBigEnough() {
        composeRule.showScreen { Recents() }
        composeRule.onNodeWithContentDescription("Call Mom").assertHeightIsAtLeast(58.dp)
    }

    @Test
    fun recentsFlagSpamAndCallBack() {
        val called = mutableListOf<String>()
        composeRule.setContent { NewtTheme(darkTheme = true) { Recents(onCall = { called += it }) } }
        composeRule.onNodeWithText("Likely spam").assertIsDisplayed()
        composeRule.onNodeWithText("Incoming · 2 calls", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Call Mom").performClick()
        assertEquals(listOf("5550123456"), called)
    }

    @Test
    fun tappingANumberOffersCopyAddTextEditAndBlock() {
        val actions = mutableListOf<Pair<NumberAction, String>>()
        composeRule.setContent { NewtTheme(darkTheme = true) { Recents(onNumberAction = { a, n -> actions += a to n }) } }
        composeRule.onNodeWithText(formatCaller("5550197731")).performClick()
        listOf("Copy number", "Add to contacts", "Send a text", "Edit before calling", "Block number").forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        composeRule.onNodeWithText("Copy number").performClick()
        composeRule.onNodeWithText("Copy number").assertDoesNotExist()
        assertEquals(listOf(NumberAction.COPY to "5550197731"), actions)
    }

    @Test
    fun holdingAContactOffersNoAdd() {
        composeRule.setContent { NewtTheme(darkTheme = true) { Recents() } }
        composeRule.onNodeWithText("Mom").performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy number").assertIsDisplayed()
        composeRule.onNodeWithText("Add to contacts").assertDoesNotExist()
    }

    @Test
    fun aBlockedNumberIsNotOfferedBlockAgain() {
        assertEquals(
            listOf(NumberAction.COPY, NumberAction.MESSAGE, NumberAction.EDIT),
            numberActions(isContact = true, isBlocked = true),
        )
        assertEquals(
            listOf(NumberAction.COPY, NumberAction.ADD_CONTACT, NumberAction.MESSAGE, NumberAction.EDIT, NumberAction.BLOCK),
            numberActions(isContact = false, isBlocked = false),
        )
    }

    @Test
    fun theDialpadMoreButtonOffersPasteCopyAddAndText() {
        val actions = mutableListOf<Pair<NumberAction, String>>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                DialpadScreen("5550197731", {}, contacts, onCall = {}, onBack = {}, onNumberAction = { a, n -> actions += a to n })
            }
        }
        composeRule.onNodeWithContentDescription("More options").performClick()
        listOf("Paste number", "Copy number", "Add to contacts", "Send a text").forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        composeRule.onNodeWithText("Add to contacts").performClick()
        assertEquals(listOf(NumberAction.ADD_CONTACT to "5550197731"), actions)
        assertEquals(listOf(NumberAction.PASTE), dialpadActions(hasNumber = false))
    }

    @Test
    fun theDialpadNumberIsATextFieldShownFormatted() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) { DialpadScreen("5550197731", {}, contacts, onCall = {}, onBack = {}) }
        }
        composeRule.onNode(hasSetTextAction()).assertTextEquals(formatCaller("5550197731"), includeEditableText = true)
    }

    @Test
    fun keysTypeAndDeleteAtTheCursor() {
        var number by mutableStateOf("555197")
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                DialpadScreen(number, { number = it }, contacts, onCall = {}, onBack = {})
            }
        }
        val field = composeRule.onNode(hasSetTextAction())
        field.performTextInputSelection(TextRange(3))
        composeRule.onNodeWithContentDescription("0, hold for plus").performClick()
        assertEquals("5550197", number)
        composeRule.onNodeWithContentDescription("Delete last digit").performClick()
        assertEquals("555197", number)
        // Select "51" and type over it.
        field.performTextInputSelection(TextRange(2, 4))
        composeRule.onNodeWithContentDescription("8, T U V").performClick()
        assertEquals("55897", number)
    }

    @Test
    fun dialpadTypesHoldsForPlusDeletesAndCalls() {
        var number by mutableStateOf("")
        val called = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                DialpadScreen(number, { number = it }, contacts, onCall = { called += it }, onBack = {})
            }
        }
        composeRule.onNodeWithContentDescription("0, hold for plus").performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.onNodeWithContentDescription("1, hold for voicemail").performClick()
        composeRule.onNodeWithContentDescription("5, J K L").performClick()
        composeRule.onNodeWithContentDescription("5, J K L").performClick()
        assertEquals("+155", number)
        composeRule.onNodeWithContentDescription("Delete last digit").performClick()
        assertEquals("+15", number)
        composeRule.onNodeWithContentDescription("Call").performClick()
        assertEquals(listOf("+15"), called)
    }

    @Test
    fun holdingOneCallsVoicemail() {
        var voicemail = 0
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                DialpadScreen("", {}, contacts, onCall = {}, onBack = {}, onVoicemail = { voicemail++ })
            }
        }
        composeRule.onNodeWithContentDescription("1, hold for voicemail").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(1, voicemail)
    }

    @Test
    fun eachKeyPlaysItsTone() {
        val tones = mutableListOf<Char>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                DialpadScreen("", {}, contacts, onCall = {}, onBack = {}, onKeyTone = { tones += it })
            }
        }
        composeRule.onNodeWithContentDescription("5, J K L").performClick()
        composeRule.onNodeWithContentDescription("Pound").performClick()
        assertEquals(listOf('5', '#'), tones)
    }

    @Test
    fun dialpadStartsWithFavorites() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) { DialpadScreen("", {}, contacts, onCall = {}, onBack = {}) }
        }
        composeRule.onNodeWithText("Favorites").assertIsDisplayed()
        composeRule.onNodeWithText("Mom").assertIsDisplayed()
        composeRule.onNodeWithText("Mona's bakery").assertDoesNotExist()
    }

    @Test
    fun dialpadCallsAMatchDirectly() {
        val called = mutableListOf<String>()
        composeRule.setContent {
            NewtTheme(darkTheme = true) { DialpadScreen("555012", {}, contacts, onCall = { called += it }, onBack = {}) }
        }
        composeRule.onNodeWithContentDescription("Call Mona's bakery, (555) 012-9999").performClick()
        assertEquals(listOf("5550129999"), called)
    }

    @Test
    fun dialpadSuggestsMatchingContacts() {
        var number by mutableStateOf("555012")
        composeRule.setContent {
            NewtTheme(darkTheme = true) { DialpadScreen(number, { number = it }, contacts, onCall = {}, onBack = {}) }
        }
        composeRule.onNodeWithText("Mom").assertIsDisplayed()
        composeRule.onNodeWithText("Mona's bakery").performClick()
        assertEquals("5550129999", number)
    }
}
