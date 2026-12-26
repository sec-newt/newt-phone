package io.github.secnewt.dialer.voicemail

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telephony.TelephonyManager

/**
 * Android's phone service sends this to the default phone app whenever the carrier's
 * "voicemail waiting" flag is set, refreshed or cleared. Because we have this receiver, Android
 * leaves the voicemail notification to us instead of posting its own.
 *
 * The manifest only accepts it from senders holding MODIFY_PHONE_STATE, which no ordinary app
 * can have; Android's phone service holds it.
 */
class VoicemailReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_SHOW_VOICEMAIL_NOTIFICATION) return
        val count = if (intent.hasExtra(TelephonyManager.EXTRA_NOTIFICATION_COUNT)) {
            intent.getIntExtra(TelephonyManager.EXTRA_NOTIFICATION_COUNT, 0)
        } else {
            null
        }
        val isRefresh = intent.getBooleanExtra(TelephonyManager.EXTRA_IS_REFRESH, false)
        // We don't run these PendingIntents (see VoicemailNotifier.tapIntent); which one came
        // only tells us whether the phone knows its voicemail number yet.
        val setupNeeded = !intent.hasExtra(TelephonyManager.EXTRA_CALL_VOICEMAIL_INTENT) &&
            intent.hasExtra(TelephonyManager.EXTRA_LAUNCH_VOICEMAIL_SETTINGS_INTENT)
        val account = parcelable(intent, TelephonyManager.EXTRA_PHONE_ACCOUNT_HANDLE, PhoneAccountHandle::class.java)
        VoicemailNotifier(context).update(VoicemailNotifier.simKey(account?.id), account, count, isRefresh, setupNeeded)
    }

    companion object {
        @Suppress("DEPRECATION")
        fun <T> parcelable(intent: Intent, name: String, type: Class<T>): T? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(name, type)
            } else {
                type.cast(intent.getParcelableExtra(name))
            }
        } catch (e: RuntimeException) {
            null // A bad extra from a broken sender: treat it as the default SIM.
        }
    }
}

/** The voicemail notification was swiped away. Only this app's own notification can send it. */
class VoicemailDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(VoicemailNotifier.EXTRA_SIM_KEY) ?: return
        VoicemailNotifier(context).dismissed(key)
    }
}
