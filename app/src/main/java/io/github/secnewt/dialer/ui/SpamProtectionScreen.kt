package io.github.secnewt.dialer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.secnewt.dialer.screening.BlockList
import io.github.secnewt.dialer.screening.BlockRule
import io.github.secnewt.dialer.screening.CallAction
import io.github.secnewt.dialer.screening.Reason
import io.github.secnewt.dialer.screening.ScreenedCall
import io.github.secnewt.dialer.screening.Verification
import io.github.secnewt.ui.NewtFonts
import io.github.secnewt.ui.NewtPrimaryButton
import io.github.secnewt.ui.NewtRuleHeading
import io.github.secnewt.ui.NewtStateChip
import io.github.secnewt.ui.NewtSummary
import io.github.secnewt.ui.NewtTone
import io.github.secnewt.ui.ScreenHeader
import io.github.secnewt.ui.TabHeader
import io.github.secnewt.ui.color
import io.github.secnewt.ui.newtContainerColor
import io.github.secnewt.ui.newtStripe
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Every call spam protection checked, by day. Tap or hold a call to block, unblock, copy, text
 * or save its number. The status paragraph shows until "Got it", then it's a one-line chip.
 */
@Composable
fun SpamProtectionScreen(
    roleHeld: Boolean,
    recentCalls: List<ScreenedCall>,
    onEnable: () -> Unit,
    now: ZonedDateTime = ZonedDateTime.now(),
    observeOnly: Boolean = true,
    blockRules: List<BlockRule> = emptyList(),
    onOpenSettings: () -> Unit = {},
    onBlock: (String) -> Unit = {},
    onUnblock: (String) -> Unit = {},
    /** Set when opened from Settings: shows a back arrow instead of the tab title. */
    onBack: (() -> Unit)? = null,
    /** Copy, text or save a number; block and unblock go through [onBlock] and [onUnblock]. */
    onNumberAction: (NumberAction, String) -> Unit = { _, _ -> },
    statusExplained: Boolean = false,
    onStatusExplained: () -> Unit = {},
) {
    val days = recentCalls.groupBy { Instant.ofEpochMilli(it.timeMillis).atZone(now.zone).toLocalDate() }
    var statusOpen by remember { mutableStateOf(false) }
    if (statusOpen) {
        val (title, text) = statusText(roleHeld, observeOnly)
        TipDialog(title = title, text = text, onClose = { statusOpen = false })
    }
    Surface(modifier = Modifier.fillMaxSize(), color = newtContainerColor()) {
        LazyColumn(
            modifier = Modifier.safeDrawingPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                if (onBack != null) ScreenHeader("Checked calls", onBack) else TabHeader("Calls", onOpenSettings)
            }
            item {
                when {
                    // Off is a problem to fix, not a tip: it stays until spam protection is on.
                    !roleHeld -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Status(roleHeld, observeOnly)
                        NewtPrimaryButton("Turn on spam protection", onClick = onEnable, modifier = Modifier.fillMaxWidth())
                    }
                    statusExplained -> TipChip(
                        "Spam protection: ${if (observeOnly) "Watching" else "On"}",
                        Icons.Filled.Warning,
                        onClick = { statusOpen = true },
                    )
                    else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Status(roleHeld, observeOnly)
                        TextButton(
                            onClick = onStatusExplained,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp),
                        ) {
                            Text("Got it", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            if (recentCalls.isEmpty()) {
                item {
                    Text(
                        text = if (roleHeld) {
                            "No calls yet. Calls you receive will show up here."
                        } else {
                            "Calls will show up here once spam protection is on."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                days.forEach { (day, calls) ->
                    item(key = day.toString()) { NewtRuleHeading(dayTitle(day, now)) }
                    calls.forEachIndexed { index, call ->
                        item(key = "$day-${call.timeMillis}-$index") {
                            val blockedBy = call.number?.let { BlockList.match(blockRules, it) }
                            CallRow(
                                call,
                                now,
                                onBlockList = blockedBy is BlockRule.Number,
                                onAction = { action, number ->
                                    when (action) {
                                        NumberAction.BLOCK -> onBlock(number)
                                        NumberAction.UNBLOCK -> onUnblock(number)
                                        else -> onNumberAction(action, number)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "Today", "Yesterday", or "Tuesday, Oct 6". */
private fun dayTitle(day: LocalDate, now: ZonedDateTime): String = when (ChronoUnit.DAYS.between(day, now.toLocalDate())) {
    0L -> "Today"
    1L -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
}

/** The status heading and its one-paragraph explanation. */
private fun statusText(roleHeld: Boolean, observeOnly: Boolean): Pair<String, String> = when {
    !roleHeld -> "Spam protection · Off" to "Every call rings. Turn it on to check calls before they ring."
    observeOnly -> "Spam protection · Watching" to "Every call rings. Below is what would have been silenced."
    else -> "Spam protection · On" to "Calls from unknown numbers are checked against your rules before they ring."
}

@Composable
private fun Status(roleHeld: Boolean, observeOnly: Boolean) {
    val (title, text) = statusText(roleHeld, observeOnly)
    val tone = when {
        !roleHeld -> NewtTone.Danger
        observeOnly -> NewtTone.Info
        else -> NewtTone.Good
    }
    NewtSummary(title, text, tone = tone)
}

/** What happened, as a chip: "Would silence", "Silenced", "Blocked", "Verified". */
private data class Verdict(val word: String, val tone: NewtTone)

private fun verdictOf(call: ScreenedCall): Verdict? = when (call.action) {
    CallAction.SILENCE -> Verdict(if (call.enforced) "Silenced" else "Would silence", NewtTone.Danger)
    CallAction.BLOCK -> Verdict(if (call.enforced) "Blocked" else "Would block", NewtTone.Danger)
    CallAction.RING -> if (call.verification == Verification.PASSED) Verdict("Verified", NewtTone.Good) else null
}

/** Why, in a few words: "Failed carrier check", "Hidden number". */
private fun reasonOf(call: ScreenedCall): String? = when (call.reason) {
    Reason.BLOCK_LIST -> "On your block list"
    Reason.HIDDEN_NUMBER -> "Hidden number"
    Reason.COPYCAT -> "Copies your number"
    Reason.FAILED_VERIFICATION -> "Failed carrier check"
    Reason.NEW_NUMBER -> "New number"
    Reason.FAKE_NUMBER -> "Made-up number"
    Reason.NONE -> if (call.verification == Verification.FAILED) "Failed carrier check" else null
}

/** What the menu offers for one checked call. Hidden numbers have nothing to act on. */
fun checkedCallActions(onBlockList: Boolean): List<NumberAction> = listOf(
    if (onBlockList) NumberAction.UNBLOCK else NumberAction.BLOCK,
    NumberAction.COPY,
    NumberAction.MESSAGE,
    NumberAction.ADD_CONTACT,
)

/** One checked call. Tap or hold it for its menu; TalkBack offers the same choices as actions. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun CallRow(
    call: ScreenedCall,
    now: ZonedDateTime,
    onBlockList: Boolean,
    onAction: (NumberAction, String) -> Unit,
) {
    val verdict = verdictOf(call)
    val number = call.number?.takeUnless { it.isBlank() }
    val actions = if (number != null) checkedCallActions(onBlockList) else emptyList()
    var menuOpen by remember { mutableStateOf(false) }
    if (menuOpen && number != null) {
        NumberActionsDialog(
            title = formatCaller(number),
            number = null,
            actions = actions,
            onAction = { action ->
                menuOpen = false
                onAction(action, number)
            },
            onDismiss = { menuOpen = false },
        )
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (number != null) {
                    Modifier
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = "More options",
                            onLongClickLabel = "More options",
                            onLongClick = { menuOpen = true },
                            onClick = { menuOpen = true },
                        )
                        .semantics {
                            customActions = actions.map { action ->
                                CustomAccessibilityAction(action.label) {
                                    onAction(action, number)
                                    true
                                }
                            }
                        }
                } else {
                    Modifier
                },
            )
            .then(if (verdict != null) Modifier.newtStripe(verdict.tone.color()) else Modifier)
            .padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Text(
            text = if (number == null) "Hidden number" else formatCaller(number),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = if (number == null) bodyFont() else NewtFonts.Mono,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = formatCallTime(call.timeMillis, now),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            verdict?.let { NewtStateChip(it.word, it.tone) }
            if (onBlockList && call.action != CallAction.BLOCK) NewtStateChip("On block list", NewtTone.Danger)
            if (onBlockList && call.action == CallAction.BLOCK) NewtStateChip("On block list", NewtTone.Neutral)
        }
        reasonOf(call)?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
