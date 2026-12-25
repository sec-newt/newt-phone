package io.github.secnewt.dialer.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityCheckOptions
import com.github.takahirom.roborazzi.RoborazziATFAccessibilityChecker
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.checkRoboAccessibility
import io.github.secnewt.dialer.announce.AnnounceMode
import io.github.secnewt.dialer.screening.BlockRule
import io.github.secnewt.dialer.screening.CallAction
import io.github.secnewt.dialer.screening.Reason
import io.github.secnewt.dialer.screening.ScreenedCall
import io.github.secnewt.dialer.screening.Verification
import io.github.secnewt.ui.NewtTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Draws each screen in light and dark themes and at the largest font size,
 * saves a screenshot for review, and fails on accessibility problems
 * (low contrast, small touch targets, missing labels).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7)
@OptIn(ExperimentalRoborazziApi::class)
class SpamProtectionScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = ZonedDateTime.of(2026, 10, 1, 18, 0, 0, 0, ZoneId.of("America/Chicago"))

    private fun at(hoursAgo: Long) = now.minusHours(hoursAgo).toInstant().toEpochMilli()

    private val sampleCalls = listOf(
        ScreenedCall(at(1), "5550197731", Verification.FAILED, CallAction.SILENCE, Reason.FAILED_VERIFICATION),
        ScreenedCall(at(3), "+15550142290", Verification.PASSED),
        ScreenedCall(at(20), null, Verification.NONE, CallAction.SILENCE, Reason.HIDDEN_NUMBER),
        ScreenedCall(at(30), "8005550000", Verification.NONE, CallAction.BLOCK, Reason.BLOCK_LIST, enforced = true),
    )

    private fun render(
        name: String,
        roleHeld: Boolean,
        calls: List<ScreenedCall>,
        dark: Boolean,
        fontScale: Float = 1f,
        statusExplained: Boolean = false,
    ) = composeRule.renderScreen(name, dark, fontScale) {
        SpamProtectionScreen(
            roleHeld = roleHeld,
            recentCalls = calls,
            onEnable = {},
            now = now,
            blockRules = listOf(BlockRule.Number("8005550000")),
            onBack = {},
            statusExplained = statusExplained,
        )
    }

    @Test
    fun offLight() = render("spam-protection_off_light", roleHeld = false, calls = emptyList(), dark = false)

    @Test
    fun offDark() = render("spam-protection_off_dark", roleHeld = false, calls = emptyList(), dark = true)

    @Test
    fun onNoCallsLight() =
        render("spam-protection_on_no-calls_light", roleHeld = true, calls = emptyList(), dark = false)

    @Test
    fun onWithCallsLight() =
        render("spam-protection_on_calls_light", roleHeld = true, calls = sampleCalls, dark = false)

    @Test
    fun onWithCallsDark() =
        render("spam-protection_on_calls_dark", roleHeld = true, calls = sampleCalls, dark = true)

    @Test
    fun offLargestFont() = render(
        "spam-protection_off_light_font200",
        roleHeld = false,
        calls = emptyList(),
        dark = false,
        fontScale = 2f,
    )

    @Test
    fun onWithCallsDarkLargestFont() = render(
        "spam-protection_on_calls_dark_font200",
        roleHeld = true,
        calls = sampleCalls,
        dark = true,
        fontScale = 2f,
    )

    @Test
    fun onExplainedDark() = render(
        "spam-protection_on_chip_dark",
        roleHeld = true,
        calls = sampleCalls,
        dark = true,
        statusExplained = true,
    )

    @Test
    fun onExplainedDarkLargestFont() = render(
        // One call, so no row is cut off by the bottom edge (the checker can't read a sliver's colors).
        "spam-protection_on_chip_dark_font200",
        roleHeld = true,
        calls = sampleCalls.take(1),
        dark = true,
        fontScale = 2f,
        statusExplained = true,
    )

    @Test
    fun theStatusExplanationShowsOnceThenBecomesAChip() {
        var explained by mutableStateOf(false)
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                SpamProtectionScreen(
                    roleHeld = true,
                    recentCalls = sampleCalls,
                    onEnable = {},
                    now = now,
                    onBack = {},
                    statusExplained = explained,
                    onStatusExplained = { explained = true },
                )
            }
        }
        composeRule.onNodeWithText("Got it").performClick()
        assertTrue(explained)
        composeRule.onNodeWithText("Got it").assertDoesNotExist()
        composeRule.onNodeWithText("Spam protection: Watching").performClick()
        composeRule.onNodeWithText("Every call rings. Below is what would have been silenced.").assertIsDisplayed()
    }

    @Test
    fun offStaysAWarningWithItsButton() {
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                SpamProtectionScreen(roleHeld = false, recentCalls = emptyList(), onEnable = {}, now = now, statusExplained = true)
            }
        }
        composeRule.onNodeWithText("Turn on spam protection").assertIsDisplayed()
        composeRule.onNodeWithText("Got it").assertDoesNotExist()
    }

    private fun show(
        calls: List<ScreenedCall> = sampleCalls,
        onBlock: (String) -> Unit = {},
        onUnblock: (String) -> Unit = {},
        onNumberAction: (NumberAction, String) -> Unit = { _, _ -> },
    ) =
        composeRule.setContent {
            NewtTheme(darkTheme = true) {
                SpamProtectionScreen(
                    roleHeld = true,
                    recentCalls = calls,
                    onEnable = {},
                    now = now,
                    blockRules = listOf(BlockRule.Number("8005550000")),
                    onBlock = onBlock,
                    onUnblock = onUnblock,
                    onNumberAction = onNumberAction,
                )
            }
        }

    @Test
    fun statusIsOneSentenceSummary() {
        show()
        composeRule.onNodeWithContentDescription("Spam protection · Watching. Every call rings. Below is what would have been silenced.")
            .assertExists()
    }

    @Test
    fun callsAreGroupedByDay() {
        show()
        // Plain "TODAY ———" headings, read out as "Today".
        composeRule.onNodeWithContentDescription("Today").assertExists()
        composeRule.onNodeWithContentDescription("Yesterday").assertExists()
    }

    @Test
    fun verdictChipsAreWords() {
        show()
        composeRule.onAllNodesWithText("Would silence").assertCountEquals(2)
        composeRule.onNodeWithText("Verified").assertExists()
    }

    @Test
    fun noBlockButtonOnEachRow() {
        show()
        composeRule.onAllNodesWithText("Block").assertCountEquals(0)
    }

    @Test
    fun tappingACallOffersBlockAndTheOtherNumberActions() {
        val blocked = mutableListOf<String>()
        val other = mutableListOf<Pair<NumberAction, String>>()
        show(onBlock = { blocked += it }, onNumberAction = { a, n -> other += a to n })
        composeRule.onNodeWithText("(555) 019-7731").performClick()
        listOf("Copy number", "Send a text", "Add to contacts").forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        composeRule.onNodeWithText("Block number").performClick()
        assertEquals(listOf("5550197731"), blocked)
        composeRule.onNodeWithText("(555) 019-7731").performTouchInput { longClick() }
        composeRule.onNodeWithText("Copy number").performClick()
        assertEquals(listOf(NumberAction.COPY to "5550197731"), other)
    }

    @Test
    fun aBlockedNumberSaysSoAndCanBeUnblocked() {
        val unblocked = mutableListOf<String>()
        show(onUnblock = { unblocked += it })
        composeRule.onNodeWithText("On block list").assertExists()
        composeRule.onNodeWithText("(800) 555-0000").performScrollTo().performClick()
        composeRule.onNodeWithText("Block number").assertDoesNotExist()
        composeRule.onNodeWithText("Unblock number").performClick()
        assertEquals(listOf("8005550000"), unblocked)
    }

    @Test
    fun talkBackOffersTheMenuAsActions() {
        val blocked = mutableListOf<String>()
        show(onBlock = { blocked += it })
        val row = composeRule.onNode(hasText("(555) 019-7731") and hasClickAction())
        val actions = row.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Block number", "Copy number", "Send a text", "Add to contacts"), actions.map { it.label })
        composeRule.runOnUiThread { actions.first().action() }
        assertEquals(listOf("5550197731"), blocked)
    }

    @Test
    fun aHiddenNumberHasNoMenu() {
        show(calls = listOf(sampleCalls[2]))
        composeRule.onNode(hasText("Hidden number") and hasClickAction()).assertDoesNotExist()
    }
}
