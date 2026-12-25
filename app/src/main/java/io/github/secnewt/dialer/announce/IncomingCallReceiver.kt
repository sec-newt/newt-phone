package io.github.secnewt.dialer.announce

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.PhoneLookup
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import io.github.secnewt.dialer.calls.RingRules
import io.github.secnewt.dialer.incall.RingThrough
import io.github.secnewt.dialer.screening.PhoneNumbers
import io.github.secnewt.dialer.screening.ScreenedCall
import io.github.secnewt.dialer.screening.ScreeningLog
import io.github.secnewt.dialer.screening.SpamSettingsStore
import java.time.LocalTime

/**
 * Hears when the phone starts ringing (including calls from contacts, which never
 * reach the spam screening service) and announces the caller if that is turned on.
 */
class IncomingCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) {
            // Answered, declined or ended: stop talking and ringing right away.
            CallAnnouncer.stop()
            RingThrough.stop()
            return
        }

        // Android sends the ringing broadcast twice; only the second one carries the number.
        if (!intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)) return
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)

        val settings = SpamSettingsStore(context).announceSettings()
        if (settings.mode == AnnounceMode.OFF) return

        // Defense in depth: make sure Android really has a call ringing, so a made-up
        // "ringing" broadcast from another app can't make the phone speak.
        if (!androidSaysRinging(context)) {
            Log.i(TAG, "Ignoring a ringing broadcast with no ringing call")
            return
        }

        if (Announcement.isAppCall(number, phoneCallRinging(context))) {
            Log.i(TAG, "Not announcing a call from a calling app")
            return
        }

        val screening = recentScreening(context, number)
        if (!Announcement.shouldSpeak(settings, audioSituation(context), screening)) return

        val (contact, starred) = contactLookup(context, number)
        // Quiet hours: only callers who still ring (starred contacts, when "Starred contacts
        // ring through" is on) are announced.
        val now = LocalTime.now()
        val ringSettings = SpamSettingsStore(context).ringSettings()
        val ringsThrough = starred && ringSettings.starredRingThrough
        if (!ringsThrough && RingRules.inQuietHours(ringSettings.quietHours, now.hour * 60 + now.minute)) return
        // Never log the number or name.
        Log.i(TAG, "Announcing incoming call (contact: ${contact != null})")

        // As the phone app, ring in turns with the voice so the ringtone can't drown it out.
        // The voice waits until that's decided, so it never starts on top of the ringtone.
        val text = Announcement.text(contact, number, screening)
        val pending = goAsync()
        RingThrough.whenCallArrives(context, stillRinging = { androidSaysRinging(context) }) { turns ->
            if (turns == null) {
                pending.finish() // Answered or hung up while waiting: nothing to say.
                return@whenCallArrives
            }
            CallAnnouncer.speak(
                context,
                text,
                repeat = settings.repeat,
                onSpeaking = { speaking ->
                    if (turns && speaking) RingThrough.pause()
                    if (turns && !speaking) RingThrough.resume()
                },
            ) {
                pending.finish()
            }
        }
    }

    /** The spam decision made for this call a moment ago, if it came from an unknown number. */
    private fun recentScreening(context: Context, number: String?): ScreenedCall? {
        val target = PhoneNumbers.normalize(number)
        val cutoff = System.currentTimeMillis() - 60_000
        return ScreeningLog(context).read().firstOrNull {
            it.timeMillis >= cutoff && PhoneNumbers.normalize(it.number) == target
        }
    }

    /** Asks Android directly whether any call is ringing right now. */
    private fun androidSaysRinging(context: Context): Boolean {
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        return try {
            val telephony = context.getSystemService(TelephonyManager::class.java)
            val state = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephony.callStateForSubscription
            } else {
                @Suppress("DEPRECATION")
                telephony.callState
            }
            state == TelephonyManager.CALL_STATE_RINGING
        } catch (e: SecurityException) {
            false
        }
    }

    /** True when a call from the mobile network (not a calling app) is in progress or ringing. */
    private fun phoneCallRinging(context: Context): Boolean = try {
        context.getSystemService(TelecomManager::class.java).isInManagedCall
    } catch (e: SecurityException) {
        // Without Phone access we can't tell, so treat it as a phone call like before.
        true
    }

    /** The contact's name and whether they're starred, if the number is saved. */
    private fun contactLookup(context: Context, number: String?): Pair<String?, Boolean> {
        if (number.isNullOrBlank()) return null to false
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null to false
        }
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.STARRED), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) to (it.getInt(1) == 1) else null }
                ?: (null to false)
        } catch (e: Exception) {
            null to false
        }
    }

    private fun audioSituation(context: Context): AudioSituation {
        val audio = context.getSystemService(AudioManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val headphones = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONE_TYPES }
        return AudioSituation(
            headphonesConnected = headphones,
            ringerAudible = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL,
            doNotDisturbOn = notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL,
            // A second phone call ringing while you talk: the audio is already set up for a call.
            // (Only phone calls: another app can leave its own call mode stuck on afterwards.)
            onAnotherCall = audio.mode == AudioManager.MODE_IN_CALL,
        )
    }

    private companion object {
        const val TAG = "CallAnnouncer"
        val HEADPHONE_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
