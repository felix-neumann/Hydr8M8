package de.felixneumann.hydr8m8.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.felixneumann.hydr8m8.MainActivity
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.Milestone
import de.felixneumann.hydr8m8.domain.MilestoneType
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.displayName
import java.time.Duration
import java.time.Instant
import kotlin.math.max

object Notifications {
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_MILESTONES = "milestones"
    const val CHANNEL_PROGRESS = "progress"

    private const val GROUP_GENERAL = "general"
    private const val GROUP_PROFILE_PREFIX = "profile_"
    private const val CHANNEL_REMINDERS_PREFIX = "reminders_p"
    private const val CHANNEL_MILESTONES_PREFIX = "milestones_p"

    const val ID_REMINDER = 1
    const val ID_PROGRESS = 2
    const val ID_MILESTONE = 3

    /** Notification ids of additional profiles start here (two per profile). */
    private const val ID_PROFILE_BASE = 100

    /** Extra carrying the profile a notification/intent belongs to. */
    const val EXTRA_PROFILE_ID = "de.felixneumann.hydr8m8.PROFILE_ID"

    private const val LITRES_PER_BUCKET = 10
    private const val LITRES_PER_BATHTUB = 150
    private const val ML_PER_LITRE = 1000

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannelGroup(
            NotificationChannelGroup(GROUP_GENERAL, context.getString(R.string.channel_group_general)),
        )
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CHANNEL_REMINDERS,
                    context.getString(R.string.channel_reminders),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.channel_reminders_desc)
                    group = GROUP_GENERAL
                },
                NotificationChannel(
                    CHANNEL_MILESTONES,
                    context.getString(R.string.channel_milestones),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.channel_milestones_desc)
                    group = GROUP_GENERAL
                },
                NotificationChannel(
                    CHANNEL_PROGRESS,
                    context.getString(R.string.channel_progress),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.channel_progress_desc)
                    setShowBadge(false)
                    group = GROUP_GENERAL
                },
            ),
        )
    }

    /**
     * Gives every additional profile its own channel group ("Oma") with reminder and milestone
     * channels, so sound and importance can be set per person in the system settings. Groups of
     * deleted profiles are removed together with their channels. Re-creating keeps user changes and
     * only updates the names.
     */
    fun syncProfileChannels(
        context: Context,
        profiles: List<Profile>,
    ) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val extras = profiles.filterNot { it.isMain }
        extras.forEach { p ->
            val name = p.displayName(context)
            val group = GROUP_PROFILE_PREFIX + p.id
            nm.createNotificationChannelGroup(NotificationChannelGroup(group, name))
            nm.createNotificationChannels(
                listOf(
                    NotificationChannel(
                        reminderChannel(p),
                        context.getString(R.string.channel_reminders_profile, name),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = context.getString(R.string.channel_reminders_profile_desc, name)
                        this.group = group
                    },
                    NotificationChannel(
                        milestoneChannel(p),
                        context.getString(R.string.channel_milestones_profile, name),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = context.getString(R.string.channel_milestones_desc)
                        this.group = group
                    },
                ),
            )
        }
        val keep = extras.map { GROUP_PROFILE_PREFIX + it.id }.toSet()
        nm.notificationChannelGroups
            .filter { it.id.startsWith(GROUP_PROFILE_PREFIX) && it.id !in keep }
            .forEach { nm.deleteNotificationChannelGroup(it.id) }
    }

    fun reminderChannel(profile: Profile): String =
        if (profile.isMain) CHANNEL_REMINDERS else CHANNEL_REMINDERS_PREFIX + profile.id

    private fun milestoneChannel(profile: Profile): String =
        if (profile.isMain) CHANNEL_MILESTONES else CHANNEL_MILESTONES_PREFIX + profile.id

    private fun reminderId(profileId: Long): Int =
        if (profileId == Profiles.MAIN_ID) ID_REMINDER else ID_PROFILE_BASE + profileId.toInt() * 2

    private fun milestoneId(profileId: Long): Int =
        if (profileId == Profiles.MAIN_ID) ID_MILESTONE else ID_PROFILE_BASE + profileId.toInt() * 2 + 1

    /** System settings page of a profile's reminder channel (sound, vibration, importance). */
    fun channelSettingsIntent(
        context: Context,
        profile: Profile,
    ): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, reminderChannel(profile))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun canPost(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Opens the app; for an additional profile directly in that profile. */
    fun openAppIntent(
        context: Context,
        profileId: Long = Profiles.MAIN_ID,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (profileId != Profiles.MAIN_ID) {
            intent.putExtra(EXTRA_PROFILE_ID, profileId).setData(Uri.parse("hydr8m8://profile/$profileId"))
        }
        return PendingIntent.getActivity(
            context,
            profileId.toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** "Oma · title" for additional profiles, the plain title for the main profile. */
    private fun titleFor(
        context: Context,
        profile: Profile,
        title: String,
    ): String =
        if (profile.isMain) {
            title
        } else {
            context.getString(
                R.string.profile_prefixed,
                profile.displayName(context),
                title,
            )
        }

    @SuppressLint("MissingPermission") // checked via canPost()
    fun postReminder(
        context: Context,
        profile: Profile,
        history: History,
        lastEntryAt: Instant?,
        now: Instant,
        actions: List<Preset>,
    ) {
        if (!canPost(context)) return
        val today = history.todaySummary
        val remaining = max(0, today.goalMl - today.waterMl)
        val titles = context.resources.getStringArray(R.array.reminder_titles)
        val title = titles[(now.epochSecond / SECONDS_PER_HOUR % titles.size).toInt()]
        val text =
            if (lastEntryAt == null || history.todaySummary.entries.isEmpty()) {
                context.getString(R.string.reminder_text_nothing_yet, Format.litres(remaining))
            } else {
                context.getString(
                    R.string.reminder_text,
                    durationText(context, Duration.between(lastEntryAt, now)),
                    Format.litres(remaining),
                )
            }
        val builder =
            NotificationCompat
                .Builder(context, reminderChannel(profile))
                .setSmallIcon(R.drawable.ic_stat_drop)
                .setColor(profile.color.dark)
                .setContentTitle(titleFor(context, profile, title))
                .setContentText(text)
                .setContentIntent(openAppIntent(context, profile.id))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
        actions.forEachIndexed { index, preset ->
            builder.addAction(
                0,
                "+" + Format.presetTitle(preset),
                NotificationActionReceiver.logIntent(context, profile.id, preset.id, index),
            )
        }
        builder.addAction(
            0,
            context.getString(R.string.action_snooze),
            NotificationActionReceiver.snoozeIntent(context, profile.id),
        )
        NotificationManagerCompat.from(context).notify(reminderId(profile.id), builder.build())
    }

    fun cancelReminder(
        context: Context,
        profileId: Long,
    ) {
        NotificationManagerCompat.from(context).cancel(reminderId(profileId))
    }

    /** Removes everything posted for a deleted profile. */
    fun cancelAll(
        context: Context,
        profileId: Long,
    ) {
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(reminderId(profileId))
        nm.cancel(milestoneId(profileId))
    }

    @SuppressLint("MissingPermission") // checked via canPost()
    fun postMilestone(
        context: Context,
        profile: Profile,
        milestone: Milestone,
        history: History,
    ) {
        if (!canPost(context)) return
        val streakMl =
            history
                .days(milestone.streakStart, history.today)
                .sumOf { it.waterMl.toLong() }
        val litres = Format.litres(streakMl, decimals = 0)
        val res = context.resources
        val (title, text) =
            when (milestone.type) {
                MilestoneType.WEEK -> {
                    context.getString(R.string.milestone_week_title) to context.getString(R.string.milestone_week_text)
                }

                MilestoneType.MONTH -> {
                    res.getQuantityString(R.plurals.milestone_month_title, milestone.months, milestone.months) to
                        context.getString(
                            R.string.milestone_month_text,
                            litres,
                            (streakMl / ML_PER_LITRE / LITRES_PER_BUCKET).toInt(),
                        )
                }

                MilestoneType.HALF_YEAR -> {
                    context.getString(R.string.milestone_half_year_title) to
                        context.getString(
                            R.string.milestone_half_year_text,
                            litres,
                            Format.number(streakMl.toDouble() / ML_PER_LITRE / LITRES_PER_BATHTUB, maxDecimals = 1),
                        )
                }

                MilestoneType.YEAR -> {
                    val years = milestone.months / MONTHS_PER_YEAR
                    res.getQuantityString(R.plurals.milestone_year_title, years, years) to
                        context.getString(R.string.milestone_year_text, litres)
                }
            }
        val notification =
            NotificationCompat
                .Builder(context, milestoneChannel(profile))
                .setSmallIcon(R.drawable.ic_stat_drop)
                .setColor(profile.color.dark)
                .setContentTitle(titleFor(context, profile, title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openAppIntent(context, profile.id))
                .setAutoCancel(true)
                .build()
        NotificationManagerCompat.from(context).notify(milestoneId(profile.id), notification)
    }

    private fun durationText(
        context: Context,
        d: Duration,
    ): String {
        val hours = d.toHours()
        val minutes = d.toMinutesPart()
        return if (hours > 0) {
            context.getString(R.string.duration_hours_minutes, hours, minutes)
        } else {
            context.getString(R.string.duration_minutes, d.toMinutes())
        }
    }

    private const val SECONDS_PER_HOUR = 3600L
    private const val MONTHS_PER_YEAR = 12
}
