package io.github.secnewt.dialer.incall

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.CallLog
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.TelecomManager
import io.github.secnewt.dialer.announce.CallAnnouncer
import io.github.secnewt.dialer.calls.CallPhase
import io.github.secnewt.dialer.calls.LiveCall
import io.github.secnewt.dialer.calls.LiveCalls
import io.github.secnewt.dialer.calls.RingAction
import io.github.secnewt.dialer.calls.RingRules
import io.github.secnewt.dialer.calls.RingSituation
import io.github.secnewt.dialer.screening.SilencedCalls
import io.github.secnewt.dialer.screening.SpamSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime

/**
 * Android hands every phone call to this service once the app is the default phone app.
 * It keeps [CallManager] up to date, opens the call screen and shows the call notification.
 * Android plays the ringtone, except when [RingThrough] takes over.
 */
class DialerInCallService : InCallService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var notifier: CallNotifier

    /** Calls that rang in during another call and so didn't open the call screen. */
    private val waitingCalls = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        notifier = CallNotifier(this)
        CallManager.service = this
        // The ring-through ringtone stops as soon as nothing is ringing any more.
        scope.launch {
            CallManager.calls.collect { calls ->
                if (calls.none { it.phase == CallPhase.RINGING }) RingThrough.stop()
                openScreenForFormerlyWaiting(calls)
            }
        }
        scope.launch {
            combine(CallManager.calls, CallManager.screenShowing) { calls, showing -> calls to showing }
                .collectLatest { (calls, showing) ->
                    // Give the call screen a moment to open, so the banner doesn't pop up over it.
                    // A silenced call opens no screen, so its notification goes up straight away.
                    // A call waiting behind the one you're on opens no screen either.
                    val primary = LiveCalls.primary(calls)
                    val ringing = primary?.phase == CallPhase.RINGING
                    val opensScreen = primary != null && primary.silenced != true &&
                        !LiveCalls.otherCallInProgress(calls, primary.id)
                    if (ringing && !showing && opensScreen) delay(BANNER_DELAY_MILLIS)
                    notifier.update(calls, screenShowing = showing)
                }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val id = CallManager.add(call)
        val number = CallManager.numberOf(call)
        val incoming = CallManager.calls.value.firstOrNull { it.id == id }?.phase == CallPhase.RINGING
        // Without a notification to answer from, a silenced call still opens the call screen.
        val silenced = incoming && SilencedCalls.take(number, System.currentTimeMillis()) &&
            notifier.canShowQuietCall()
        if (silenced) CallManager.markSilenced(id)
        scope.launch {
            val (info, earlierCalls) = withContext(Dispatchers.IO) {
                CallerLookup(this@DialerInCallService).lookup(number) to
                    if (incoming) recentCalls() else emptyList()
            }
            CallManager.setCallerInfo(id, info)
            if (silenced) {
                CallManager.rememberIncoming(number)
            } else if (incoming) {
                applyRingRules(id, info, RingRules.isRepeat(number, System.currentTimeMillis(), earlierCalls))
                CallManager.rememberIncoming(number)
            }
        }
        // A silenced call only goes in the notification shade; it's still answerable from there.
        // A second call while you're on one gets a banner with Answer and Decline instead of
        // taking over the screen, so you can stay on the call you're in.
        // Allowed from here: Android lets a bound in-call service open its call screen.
        // Without a banner to answer from, it opens the call screen as before.
        val waiting = incoming && !silenced && LiveCalls.isWaiting(CallManager.calls.value, id) &&
            notifier.canShowIncomingCall()
        if (waiting) waitingCalls += id
        if (!silenced && !waiting) startActivity(InCallActivity.intent(this))
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        CallManager.remove(call)
    }

    /**
     * A call that rang in during another one opened no call screen. If that other call ends
     * while it still rings, it's an ordinary incoming call now, so the screen opens for it.
     */
    private fun openScreenForFormerlyWaiting(calls: List<LiveCall>) {
        if (waitingCalls.isEmpty()) return
        val ringing = waitingCalls.filter { LiveCalls.isRinging(calls, it) }
        waitingCalls.retainAll(ringing.toSet())
        val nowAlone = ringing.filter { !LiveCalls.otherCallInProgress(calls, it) }
        if (nowAlone.isEmpty()) return
        waitingCalls.removeAll(nowAlone.toSet())
        if (!CallManager.screenShowing.value) startActivity(InCallActivity.intent(this))
    }

    /** A volume or power button press silences the call, including this app's ringtone and voice. */
    override fun onSilenceRinger() {
        super.onSilenceRinger()
        if (RingThrough.silencedByUser()) CallAnnouncer.stop()
    }

    @Deprecated("Replaced by onCallEndpointChanged on Android 14; still called there.")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        CallManager.updateAudio(audioState)
    }

    /**
     * Starred contacts and repeat callers ring even on silent; during quiet hours everyone
     * else rings silently (the call still shows on screen).
     */
    private suspend fun applyRingRules(id: String, info: CallerInfo, repeatCaller: Boolean) {
        // Looking up the caller takes a moment; if the call was answered or ended meanwhile,
        // there's nothing left to ring. (Telecom also runs on this thread, so nothing changes
        // between this check and acting on it.)
        val calls = CallManager.calls.value
        if (!LiveCalls.isRinging(calls, id)) return
        val settings = SpamSettingsStore(this).ringSettings()
        val now = LocalTime.now()
        val situation = RingSituation(
            ringerAudible = getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL,
            starred = info.starred,
            repeatCaller = repeatCaller,
            flagged = info.spamLabel != null,
            minutesAfterMidnight = now.hour * 60 + now.minute,
            otherCallInProgress = LiveCalls.otherCallInProgress(calls, id),
        )
        when (RingRules.decide(settings, situation)) {
            RingAction.RING_THROUGH -> RingThrough.start(this)
            RingAction.SILENCE -> {
                CallAnnouncer.stop()
                RingThrough.stop()
                silenceRinger()
                // The ringtone may not have started yet; make sure once it has.
                delay(SILENCE_RETRY_MILLIS)
                if (CallManager.calls.value.any { it.phase == CallPhase.RINGING }) silenceRinger()
            }
            RingAction.NORMAL -> Unit
        }
    }

    // Allowed for the default phone app, which is the only time this service runs.
    @SuppressLint("MissingPermission")
    private fun silenceRinger() {
        try {
            getSystemService(TelecomManager::class.java).silenceRinger()
        } catch (e: SecurityException) {
            // No longer the phone app: nothing to silence.
        }
    }

    /** Calls from the last few minutes: this app's memory, plus the call log when it's allowed. */
    private fun recentCalls(): List<Pair<String?, Long>> {
        val since = System.currentTimeMillis() - RingRules.REPEAT_WINDOW_MILLIS
        val fromLog = if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            try {
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                    "${CallLog.Calls.DATE} > ?",
                    arrayOf(since.toString()),
                    null,
                )?.use { cursor ->
                    buildList<Pair<String?, Long>> {
                        while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getLong(1))
                    }
                }.orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
        return CallManager.recentIncoming() + fromLog
    }

    private companion object {
        const val SILENCE_RETRY_MILLIS = 1000L
        const val BANNER_DELAY_MILLIS = 1500L
    }

    override fun onDestroy() {
        CallManager.service = null
        waitingCalls.clear()
        CallManager.clear()
        notifier.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
