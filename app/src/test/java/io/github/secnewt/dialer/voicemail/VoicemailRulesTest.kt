package io.github.secnewt.dialer.voicemail

import io.github.secnewt.dialer.voicemail.VoicemailDecision.Clear
import io.github.secnewt.dialer.voicemail.VoicemailDecision.Show
import io.github.secnewt.dialer.voicemail.VoicemailDecision.StayHidden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VoicemailRulesTest {

    private val nothing = VoicemailMemory()

    @Test
    fun aFirstVoicemailShowsAndAlerts() {
        val out = VoicemailRules.decide(count = 1, isRefresh = false, memory = nothing)
        assertEquals(Show(1, alert = true), out.decision)
        assertEquals(VoicemailMemory(showing = true, shownCount = 1), out.memory)
    }

    @Test
    fun aFlagWithNoCountShowsAsNewVoicemail() {
        val out = VoicemailRules.decide(count = null, isRefresh = false, memory = nothing)
        assertEquals(Show(null, alert = true), out.decision)
    }

    @Test
    fun aRefreshOfAShowingNotificationDoesNotAlertAgain() {
        val showing = VoicemailMemory(showing = true, shownCount = 2)
        assertEquals(Show(2, alert = false), VoicemailRules.decide(2, isRefresh = true, memory = showing).decision)
        // A repeat that isn't marked as a refresh (radio reconnect) is still not news.
        assertEquals(Show(2, alert = false), VoicemailRules.decide(2, isRefresh = false, memory = showing).decision)
        assertEquals(Show(null, alert = false), VoicemailRules.decide(null, isRefresh = false, memory = VoicemailMemory(showing = true)).decision)
    }

    @Test
    fun aHigherCountWhileShowingAlerts() {
        val showing = VoicemailMemory(showing = true, shownCount = 1)
        assertEquals(Show(2, alert = true), VoicemailRules.decide(2, isRefresh = false, memory = showing).decision)
    }

    @Test
    fun aRefreshNeverAlertsEvenTheFirstTime() {
        // After a reboot Android refreshes; that's not a new voicemail arriving.
        assertEquals(Show(1, alert = false), VoicemailRules.decide(1, isRefresh = true, memory = nothing).decision)
    }

    @Test
    fun swipedAwayStaysAwayForTheSameOrLowerCount() {
        val swiped = VoicemailRules.dismiss(VoicemailMemory(showing = true, shownCount = 2))
        assertEquals(VoicemailMemory(dismissed = true, dismissedCount = 2), swiped)
        assertEquals(StayHidden, VoicemailRules.decide(2, isRefresh = true, memory = swiped).decision)
        assertEquals(StayHidden, VoicemailRules.decide(2, isRefresh = false, memory = swiped).decision)
        assertEquals(StayHidden, VoicemailRules.decide(1, isRefresh = true, memory = swiped).decision)
    }

    @Test
    fun swipedAwayWithNoCountStaysAwayUntilCleared() {
        val swiped = VoicemailRules.dismiss(VoicemailMemory(showing = true, shownCount = null))
        assertEquals(StayHidden, VoicemailRules.decide(null, isRefresh = true, memory = swiped).decision)
        assertEquals(StayHidden, VoicemailRules.decide(null, isRefresh = false, memory = swiped).decision)
    }

    @Test
    fun aHigherCountBringsItBackAfterASwipe() {
        val swiped = VoicemailMemory(dismissed = true, dismissedCount = 1)
        val out = VoicemailRules.decide(2, isRefresh = false, memory = swiped)
        assertEquals(Show(2, alert = true), out.decision)
        assertEquals(VoicemailMemory(showing = true, shownCount = 2), out.memory)
    }

    @Test
    fun aLowerCountAfterASwipeIsRememberedSoTheNextOneIsNew() {
        val swiped = VoicemailMemory(dismissed = true, dismissedCount = 3)
        val lowered = VoicemailRules.decide(1, isRefresh = false, memory = swiped)
        assertEquals(StayHidden, lowered.decision)
        assertEquals(VoicemailMemory(dismissed = true, dismissedCount = 1), lowered.memory)
        assertEquals(Show(2, alert = true), VoicemailRules.decide(2, isRefresh = false, memory = lowered.memory).decision)
    }

    @Test
    fun zeroClearsTheNotificationAndTheSwipe() {
        val swiped = VoicemailMemory(dismissed = true, dismissedCount = 2)
        val out = VoicemailRules.decide(0, isRefresh = false, memory = swiped)
        assertEquals(Clear, out.decision)
        assertEquals(nothing, out.memory)
        // So the next voicemail shows again, even with no count.
        assertEquals(Show(null, alert = true), VoicemailRules.decide(null, isRefresh = false, memory = out.memory).decision)
        assertEquals(Clear, VoicemailRules.decide(0, isRefresh = true, memory = VoicemailMemory(showing = true, shownCount = 1)).decision)
    }

    @Test
    fun androidsMinusOneMeansUnknownNotNone() {
        // Android sends -1 when the carrier only says voicemail is waiting.
        assertEquals(Show(null, alert = true), VoicemailRules.decide(-1, isRefresh = false, memory = nothing).decision)
        val swiped = VoicemailRules.dismiss(VoicemailMemory(showing = true))
        assertEquals(StayHidden, VoicemailRules.decide(-1, isRefresh = false, memory = swiped).decision)
    }

    @Test
    fun aFirstRealCountAfterAnUnknownSwipeIsRememberedSoTheNextOneShows() {
        val swiped = VoicemailRules.dismiss(VoicemailMemory(showing = true, shownCount = null))
        val first = VoicemailRules.decide(3, isRefresh = false, memory = swiped)
        assertEquals(StayHidden, first.decision)
        assertEquals(Show(4, alert = true), VoicemailRules.decide(4, isRefresh = false, memory = first.memory).decision)
    }

    @Test
    fun titlesSayHowMany() {
        assertEquals("New voicemail", VoicemailRules.title(null))
        assertEquals("1 new voicemail", VoicemailRules.title(1))
        assertEquals("3 new voicemails", VoicemailRules.title(3))
    }

    @Test
    fun simKeysAreHashedAndStable() {
        val key = VoicemailNotifier.simKey("8901555000000000001")
        assertEquals(key, VoicemailNotifier.simKey("8901555000000000001"))
        assertNotEquals(VoicemailNotifier.simKey("8901555000000000002"), key)
        assertEquals(false, key.contains("8901555"))
        assertEquals("sim-default", VoicemailNotifier.simKey(null))
    }
}
