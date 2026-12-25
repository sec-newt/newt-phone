package io.github.secnewt.dialer.voicemail

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.PhoneAccountHandle

/**
 * Our own voicemail notification, in place of the one Android's phone service would post.
 * Android's has a made-up time (when it last heard from the carrier) and comes back after
 * every reboot or signal drop, even after you swipe it away.
 *
 * What we remember is kept in device storage that's readable before the phone is unlocked,
 * since the broadcast can arrive then. It holds only counts, never a number.
 */
class VoicemailNotifier(context: Context) {

    private val context = context.applicationContext
    private val manager = this.context.getSystemService(NotificationManager::class.java)
    private val prefs: SharedPreferences = this.context.createDeviceProtectedStorageContext()
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        val channel = NotificationChannel(CHANNEL, "Voicemail", NotificationManager.IMPORTANCE_LOW)
        channel.description = "New voicemail waiting"
        manager.createNotificationChannel(channel)
    }

    /**
     * Handles one broadcast from Android. [simKey] tells SIMs apart; [setupNeeded] means the
     * phone has no voicemail number yet, so a tap opens voicemail settings instead of calling.
     */
    fun update(simKey: String, account: PhoneAccountHandle?, count: Int?, isRefresh: Boolean, setupNeeded: Boolean) {
        val outcome = synchronized(LOCK) {
            val outcome = VoicemailRules.decide(count, isRefresh, load(simKey))
            // With notifications off nothing can show, so don't remember it as shown: once
            // they're back on, the next broadcast still counts as news and alerts.
            if (outcome.decision is VoicemailDecision.Show && !canNotify()) return
            save(simKey, outcome.memory)
            outcome
        }
        when (val decision = outcome.decision) {
            is VoicemailDecision.Show -> post(simKey, account, decision, setupNeeded)
            VoicemailDecision.StayHidden -> Unit
            VoicemailDecision.Clear -> manager.cancel(simKey, NOTIFICATION_ID)
        }
    }

    /** Swiped away, or tapped: don't bring it back until there's more voicemail. */
    fun dismissed(simKey: String) {
        synchronized(LOCK) { save(simKey, VoicemailRules.dismiss(load(simKey))) }
        manager.cancel(simKey, NOTIFICATION_ID)
    }

    private fun post(simKey: String, account: PhoneAccountHandle?, show: VoicemailDecision.Show, setupNeeded: Boolean) {
        if (!canNotify()) return
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_voicemail)
            .setContentTitle(VoicemailRules.title(show.count))
            .setContentText(if (setupNeeded) "Tap to set up your voicemail number" else "Tap to call voicemail")
            // The carrier doesn't say when it was left, so show no time rather than a wrong one.
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(tapIntent(simKey, account, setupNeeded))
            .setDeleteIntent(dismissIntent(simKey))
        if (show.count != null) builder.setNumber(show.count)
        if (!show.alert) {
            // Post without sound or buzz (what NotificationCompat's setSilent does): a group
            // that only alerts for its summary, and this isn't one.
            builder.setGroup(SILENT_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        }
        try {
            manager.notify(simKey, NOTIFICATION_ID, builder.build())
        } catch (e: SecurityException) {
            // Notifications were turned off.
        }
    }

    /**
     * Opens the app through an alias only this app can start, so no other app can make Newt
     * Phone dial voicemail. The tap never runs the PendingIntent that came with the broadcast:
     * we call voicemail ourselves, on the SIM [account] it was left on.
     */
    private fun tapIntent(simKey: String, account: PhoneAccountHandle?, setupNeeded: Boolean): PendingIntent {
        val intent = Intent()
            .setComponent(ComponentName(context.packageName, TAP_ALIAS))
            .putExtra(EXTRA_SIM_KEY, simKey)
            .putExtra(EXTRA_ACCOUNT, account)
            .putExtra(EXTRA_SETUP_NEEDED, setupNeeded)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            simKey.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun dismissIntent(simKey: String): PendingIntent {
        val intent = Intent(context, VoicemailDismissReceiver::class.java).putExtra(EXTRA_SIM_KEY, simKey)
        return PendingIntent.getBroadcast(
            context,
            simKey.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun canNotify(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else {
        manager.areNotificationsEnabled()
    }

    private fun load(key: String) = VoicemailMemory(
        showing = prefs.getBoolean("$key.showing", false),
        shownCount = prefs.getInt("$key.shownCount", UNKNOWN).takeIf { it != UNKNOWN },
        dismissed = prefs.getBoolean("$key.dismissed", false),
        dismissedCount = prefs.getInt("$key.dismissedCount", UNKNOWN).takeIf { it != UNKNOWN },
    )

    private fun save(key: String, memory: VoicemailMemory) {
        prefs.edit()
            .putBoolean("$key.showing", memory.showing)
            .putInt("$key.shownCount", memory.shownCount ?: UNKNOWN)
            .putBoolean("$key.dismissed", memory.dismissed)
            .putInt("$key.dismissedCount", memory.dismissedCount ?: UNKNOWN)
            .apply() // Android finishes these writes before a broadcast receiver is let go.
    }

    companion object {
        const val EXTRA_SIM_KEY = "io.github.secnewt.dialer.extra.VOICEMAIL_SIM"
        const val EXTRA_ACCOUNT = "io.github.secnewt.dialer.extra.VOICEMAIL_ACCOUNT"
        const val EXTRA_SETUP_NEEDED = "io.github.secnewt.dialer.extra.VOICEMAIL_SETUP"

        /** The not-exported alias of MainActivity that the notification opens (see the manifest). */
        const val TAP_ALIAS = "io.github.secnewt.dialer.CallVoicemail"

        /** A SIM's key from its phone account id, hashed so the SIM's id isn't stored as is. */
        fun simKey(accountId: String?): String =
            if (accountId == null) "sim-default" else "sim-" + Integer.toHexString(accountId.hashCode())

        private const val CHANNEL = "voicemail"
        private const val NOTIFICATION_ID = 2
        private const val PREFS = "voicemail"
        private const val UNKNOWN = -1
        private const val SILENT_GROUP = "voicemail_silent"
        private val LOCK = Any()
    }
}
