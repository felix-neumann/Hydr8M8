package de.felixneumann.hydr8m8.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import de.felixneumann.hydr8m8.container
import de.felixneumann.hydr8m8.domain.Profiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles "+amount" and "Snooze" buttons on reminder notifications (for the reminder's profile). */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pending = goAsync()
        val actions = context.container.actions
        val profileId = intent.getLongExtra(Notifications.EXTRA_PROFILE_ID, Profiles.MAIN_ID)
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    ACTION_LOG -> {
                        Notifications.cancelReminder(context, profileId)
                        actions.logPreset(profileId, intent.getLongExtra(EXTRA_PRESET_ID, -1))
                    }

                    ACTION_SNOOZE -> {
                        actions.snoozeReminder(profileId)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_LOG = "de.felixneumann.hydr8m8.LOG"
        private const val ACTION_SNOOZE = "de.felixneumann.hydr8m8.SNOOZE"
        private const val EXTRA_PRESET_ID = "preset_id"
        private const val SNOOZE_REQUEST = 100
        private const val CODES_PER_PROFILE = 10

        fun logIntent(
            context: Context,
            profileId: Long,
            presetId: Long,
            index: Int,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                profileId.toInt() * CODES_PER_PROFILE + index + 1,
                Intent(context, NotificationActionReceiver::class.java)
                    .setAction(ACTION_LOG)
                    .setData(Uri.parse("hydr8m8://log/$profileId/$index"))
                    .putExtra(EXTRA_PRESET_ID, presetId)
                    .putExtra(Notifications.EXTRA_PROFILE_ID, profileId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        fun snoozeIntent(
            context: Context,
            profileId: Long,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                SNOOZE_REQUEST + profileId.toInt(),
                Intent(context, NotificationActionReceiver::class.java)
                    .setAction(ACTION_SNOOZE)
                    .setData(Uri.parse("hydr8m8://snooze/$profileId"))
                    .putExtra(Notifications.EXTRA_PROFILE_ID, profileId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }
}
