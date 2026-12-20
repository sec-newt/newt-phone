package io.github.secnewt.dialer.voicemail

/**
 * What we remember about one SIM's voicemail notification between broadcasts. A count of null
 * means the carrier didn't say how many (many only send "there's voicemail" and nothing else).
 */
data class VoicemailMemory(
    /** We've put the notification up and it hasn't been swiped or tapped away. */
    val showing: Boolean = false,
    val shownCount: Int? = null,
    /** It was swiped or tapped away, and at what count. */
    val dismissed: Boolean = false,
    val dismissedCount: Int? = null,
)

sealed interface VoicemailDecision {
    /** Post (or update) the notification. [alert] is false when it's not news. */
    data class Show(val count: Int?, val alert: Boolean) : VoicemailDecision

    /** It was swiped away and nothing new has come in: leave it gone. */
    data object StayHidden : VoicemailDecision

    /** No voicemail waiting: take it down and forget the swipe. */
    data object Clear : VoicemailDecision
}

data class VoicemailOutcome(val decision: VoicemailDecision, val memory: VoicemailMemory)

/**
 * Decides what to do with Android's "show voicemail notification" broadcast. Kept free of
 * Android types so it can be tested.
 *
 * Android sends this broadcast again on every reboot, radio reconnect and SIM reload, with the
 * same count (or none). Those repeats must not bring back a notification that was swiped away,
 * and must not buzz again for a voicemail that was already announced.
 */
object VoicemailRules {

    /**
     * [count] is what Android sent: null or negative (Android uses -1) means the carrier didn't
     * say how many, 0 means none are waiting.
     */
    fun decide(count: Int?, isRefresh: Boolean, memory: VoicemailMemory): VoicemailOutcome {
        if (count == 0) return VoicemailOutcome(VoicemailDecision.Clear, VoicemailMemory())
        return decideWaiting(count?.takeIf { it > 0 }, isRefresh, memory)
    }

    private fun decideWaiting(count: Int?, isRefresh: Boolean, memory: VoicemailMemory): VoicemailOutcome {
        if (memory.dismissed) {
            if (isHigher(count, memory.dismissedCount)) {
                return VoicemailOutcome(
                    VoicemailDecision.Show(count, alert = !isRefresh),
                    VoicemailMemory(showing = true, shownCount = count),
                )
            }
            // Fewer than when it was swiped means some were listened to; remember the lower count
            // so the next new one counts as new. A first real count after a swipe with none is
            // remembered the same way, so the one after it shows.
            val lowered = if (count != null) memory.copy(dismissedCount = count) else memory
            return VoicemailOutcome(VoicemailDecision.StayHidden, lowered)
        }

        val isNews = !memory.showing || isHigher(count, memory.shownCount)
        return VoicemailOutcome(
            VoicemailDecision.Show(count, alert = !isRefresh && isNews),
            VoicemailMemory(showing = true, shownCount = count),
        )
    }

    /** Swiped away, or tapped to call voicemail: stays gone until the count goes up. */
    fun dismiss(memory: VoicemailMemory): VoicemailMemory =
        VoicemailMemory(dismissed = true, dismissedCount = memory.shownCount)

    /** "1 new voicemail", "3 new voicemails", or "New voicemail" when the carrier didn't say. */
    fun title(count: Int?): String = when {
        count == null -> "New voicemail"
        count == 1 -> "1 new voicemail"
        else -> "$count new voicemails"
    }

    /** Only a known count that went up is news; with no count we can't tell a repeat from a new one. */
    private fun isHigher(count: Int?, before: Int?): Boolean =
        count != null && before != null && count > before
}
