package io.github.secnewt.dialer.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCallsTest {

    private fun call(id: String, phase: CallPhase, connectedAt: Long? = null) =
        LiveCall(id = id, number = "5550197731", name = null, phase = phase, connectedAtMillis = connectedAt)

    @Test
    fun telecomStatesMapToPhases() {
        assertEquals(CallPhase.RINGING, LiveCalls.phaseOf(2))
        assertEquals(CallPhase.RINGING, LiveCalls.phaseOf(13))
        assertEquals(CallPhase.DIALING, LiveCalls.phaseOf(1))
        assertEquals(CallPhase.DIALING, LiveCalls.phaseOf(9))
        assertEquals(CallPhase.ACTIVE, LiveCalls.phaseOf(4))
        assertEquals(CallPhase.ON_HOLD, LiveCalls.phaseOf(3))
        assertEquals(CallPhase.ENDED, LiveCalls.phaseOf(7))
        assertEquals(CallPhase.ENDED, LiveCalls.phaseOf(10))
    }

    @Test
    fun aRingingCallComesFirstSoItCanBeAnswered() {
        val calls = listOf(call("a", CallPhase.ACTIVE), call("b", CallPhase.RINGING))
        assertEquals("b", LiveCalls.primary(calls)?.id)
        assertEquals("a", LiveCalls.secondary(calls)?.id)
    }

    @Test
    fun theCallYouAreOnComesBeforeTheOneOnHold() {
        val calls = listOf(call("held", CallPhase.ON_HOLD), call("talking", CallPhase.ACTIVE))
        assertEquals("talking", LiveCalls.primary(calls)?.id)
        assertEquals("held", LiveCalls.secondary(calls)?.id)
    }

    @Test
    fun noCallsMeansNothingToShow() {
        assertNull(LiveCalls.primary(emptyList()))
        assertNull(LiveCalls.secondary(listOf(call("a", CallPhase.ACTIVE))))
    }

    @Test
    fun timerReadsLikeAClock() {
        assertEquals("0:00", LiveCalls.elapsed(0))
        assertEquals("0:07", LiveCalls.elapsed(7_400))
        assertEquals("12:34", LiveCalls.elapsed((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", LiveCalls.elapsed((3600 + 2 * 60 + 3) * 1000L))
        assertEquals("0:00", LiveCalls.elapsed(-500))
    }

    @Test
    fun statusLine() {
        assertEquals("Incoming call", LiveCalls.status(call("a", CallPhase.RINGING), 0))
        assertEquals("Calling…", LiveCalls.status(call("a", CallPhase.DIALING), 0))
        assertEquals("1:05", LiveCalls.status(call("a", CallPhase.ACTIVE, connectedAt = 1_000), 66_000))
        assertEquals("On hold", LiveCalls.status(call("a", CallPhase.ON_HOLD), 0))
        assertEquals("Call ended", LiveCalls.status(call("a", CallPhase.ENDED), 0))
        val emergency = call("a", CallPhase.DIALING).copy(isEmergency = true)
        assertEquals("Emergency call", LiveCalls.status(emergency, 0))
    }

    @Test
    fun withoutBluetoothTheAudioButtonTogglesTheSpeaker() {
        val audio = AudioState(route = AudioRoute.EARPIECE)
        assertFalse(LiveCalls.audioIsSwitch(audio))
        assertEquals(AudioRoute.SPEAKER, LiveCalls.nextRoute(audio))
        assertEquals(AudioRoute.EARPIECE, LiveCalls.nextRoute(audio.copy(route = AudioRoute.SPEAKER)))
    }

    @Test
    fun withAHeadsetPluggedInSpeakerOffGoesBackToTheHeadset() {
        val audio = AudioState(route = AudioRoute.SPEAKER, available = setOf(AudioRoute.WIRED, AudioRoute.SPEAKER))
        assertEquals(AudioRoute.WIRED, LiveCalls.nextRoute(audio))
    }

    @Test
    fun withBluetoothTheAudioButtonGoesAround() {
        val available = setOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER, AudioRoute.BLUETOOTH)
        val audio = AudioState(route = AudioRoute.BLUETOOTH, available = available)
        assertTrue(LiveCalls.audioIsSwitch(audio))
        assertEquals(AudioRoute.EARPIECE, LiveCalls.nextRoute(audio))
        assertEquals(AudioRoute.SPEAKER, LiveCalls.nextRoute(audio.copy(route = AudioRoute.EARPIECE)))
        assertEquals(AudioRoute.BLUETOOTH, LiveCalls.nextRoute(audio.copy(route = AudioRoute.SPEAKER)))
    }

    @Test
    fun screenTurnsOffAtYourEarOnlyOnTheEarpiece() {
        val talking = listOf(call("a", CallPhase.ACTIVE))
        assertTrue(LiveCalls.wantsProximitySensor(talking, AudioState(route = AudioRoute.EARPIECE)))
        assertFalse(LiveCalls.wantsProximitySensor(talking, AudioState(route = AudioRoute.SPEAKER)))
        assertFalse(LiveCalls.wantsProximitySensor(listOf(call("a", CallPhase.RINGING)), AudioState()))
        assertFalse(LiveCalls.wantsProximitySensor(emptyList(), AudioState()))
    }

    @Test
    fun screenStaysDarkAtYourEarWhenASecondCallRings() {
        val waiting = listOf(call("a", CallPhase.ACTIVE), call("b", CallPhase.RINGING))
        assertTrue(LiveCalls.wantsProximitySensor(waiting, AudioState(route = AudioRoute.EARPIECE)))
        assertFalse(LiveCalls.wantsProximitySensor(waiting, AudioState(route = AudioRoute.SPEAKER)))
    }

    @Test
    fun aCallIsWaitingOnlyWhileItRingsBehindAnotherCall() {
        val ringing = call("b", CallPhase.RINGING)
        assertTrue(LiveCalls.isWaiting(listOf(call("a", CallPhase.ACTIVE), ringing), "b"))
        assertTrue(LiveCalls.isWaiting(listOf(call("a", CallPhase.ON_HOLD), ringing), "b"))
        // Alone, or once the first call ends, it's an ordinary incoming call again.
        assertFalse(LiveCalls.isWaiting(listOf(ringing), "b"))
        assertFalse(LiveCalls.isWaiting(listOf(call("a", CallPhase.ENDED), ringing), "b"))
        // The call you're on is never the waiting one.
        assertFalse(LiveCalls.isWaiting(listOf(call("a", CallPhase.ACTIVE), ringing), "a"))
    }

    @Test
    fun peopleOnAConferenceShowInsideIt() {
        val conference = call("conf", CallPhase.ACTIVE).copy(isConference = true, number = null)
        val calls = LiveCalls.withParticipants(
            listOf(
                call("a", CallPhase.ACTIVE).copy(parentId = "conf", name = "Mom"),
                conference,
                call("b", CallPhase.ACTIVE).copy(parentId = "conf", name = "Alex"),
            ),
        )
        val main = LiveCalls.primary(calls)
        assertEquals("conf", main?.id)
        assertEquals(listOf("Mom", "Alex"), main?.participants?.map { it.name })
        assertNull(LiveCalls.secondary(calls))
    }

    @Test
    fun mergeShowsOnlyWithACallOnHold() {
        val talking = call("a", CallPhase.ACTIVE).copy(canMerge = true)
        assertTrue(LiveCalls.showMerge(talking, call("b", CallPhase.ON_HOLD)))
        assertFalse(LiveCalls.showMerge(talking, null))
        assertFalse(LiveCalls.showMerge(talking, call("b", CallPhase.RINGING)))
        assertFalse(LiveCalls.showMerge(talking.copy(canMerge = false), call("b", CallPhase.ON_HOLD)))
    }

    @Test
    fun aCallAnsweredDuringTheLookupIsNoLongerRinging() {
        assertTrue(LiveCalls.isRinging(listOf(call("a", CallPhase.RINGING)), "a"))
        assertFalse(LiveCalls.isRinging(listOf(call("a", CallPhase.ACTIVE)), "a"))
        assertFalse(LiveCalls.isRinging(emptyList(), "a"))
    }

    @Test
    fun otherCallsInProgressAreTalkingOnHoldOrDialing() {
        val ringing = call("b", CallPhase.RINGING)
        assertFalse(LiveCalls.otherCallInProgress(listOf(ringing), "b"))
        assertTrue(LiveCalls.otherCallInProgress(listOf(call("a", CallPhase.ACTIVE), ringing), "b"))
        assertTrue(LiveCalls.otherCallInProgress(listOf(call("a", CallPhase.ON_HOLD), ringing), "b"))
        assertTrue(LiveCalls.otherCallInProgress(listOf(call("a", CallPhase.DIALING), ringing), "b"))
        assertFalse(LiveCalls.otherCallInProgress(listOf(call("a", CallPhase.ENDED), ringing), "b"))
    }
}
