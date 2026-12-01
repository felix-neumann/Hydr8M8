package de.felixneumann.hydr8m8.notifications

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.data.AppSettings
import de.felixneumann.hydr8m8.domain.DaySummary
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.MateMood
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.ui.BrandColors
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.drawable
import de.felixneumann.hydr8m8.ui.label
import java.time.Instant
import java.time.ZoneId

/**
 * Ongoing progress notification during the main profile's wake window.
 *
 * - Only the main profile: on Android 16+ it requests promotion to a Live Update (status bar chip
 *   and, depending on the device, a lock-screen progress card).
 * - With additional profiles that have notifications on: one combined notification. Collapsed (and
 *   on the lock screen) it shows the main profile's bar plus one line for the others; expanded it
 *   shows one bar per profile. The custom layout rules out Live Update promotion.
 *
 * Once every included profile reached its goal it turns into a short celebration that times out.
 */
class ProgressNotifier(
    private val context: Context,
) {
    @SuppressLint("MissingPermission") // checked via Notifications.canPost()
    fun update(
        main: Profile,
        history: History,
        extras: List<Pair<Profile, History>>,
        settings: AppSettings,
    ) {
        val nm = NotificationManagerCompat.from(context)
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val today = history.todaySummary
        val schedule = main.settings.schedule
        val window = schedule.windowFor(history.today, zone)
        val awake = schedule.isAwake(now, zone)

        if (!settings.liveUpdateEnabled || !awake || !Notifications.canPost(context)) {
            nm.cancel(Notifications.ID_PROGRESS)
            return
        }

        val others = extras.map { (p, h) -> p to h.todaySummary }
        if (today.reached && others.all { it.second.reached }) {
            if (isShowingOngoing()) nm.notify(Notifications.ID_PROGRESS, celebration(today.waterMl))
            return
        }

        val mood = MateMood.of(now, window, today.waterMl, today.goalMl, today.hasAlcohol)
        val notification =
            if (others.isEmpty()) {
                single(today, mood, settings)
            } else {
                combined(main, today, others, settings)
            }
        nm.notify(Notifications.ID_PROGRESS, notification)
    }

    private fun single(
        today: DaySummary,
        mood: MateMood,
        settings: AppSettings,
    ): android.app.Notification {
        val title = amounts(today)
        val builder =
            progressBuilder(
                title,
                "${today.percent} % · ${context.getString(mood.label())}",
                mood,
                today.waterMl,
                today.goalMl,
            )
        if (settings.progressOnLockScreen) {
            // Privacy: the lock screen only gets a neutral version. The mood can reveal alcohol
            // consumption ("Tipsy"), so it is shown only once the phone is unlocked.
            val lockScreenVersion =
                progressBuilder(title, "${today.percent} %", MateMood.HAPPY, today.waterMl, today.goalMl).build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(lockScreenVersion)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_SECRET)
        }
        return builder.build()
    }

    private fun combined(
        main: Profile,
        today: DaySummary,
        others: List<Pair<Profile, DaySummary>>,
        settings: AppSettings,
    ): android.app.Notification {
        val title =
            context.getString(
                R.string.profile_prefixed,
                main.displayName(context),
                "${amounts(today)} · ${today.percent} %",
            )
        val line = others.joinToString(" · ") { (p, day) -> "${p.displayName(context)} ${short(day)}" }

        val big = RemoteViews(context.packageName, R.layout.notification_profiles_big)
        (listOf(main to today) + others).forEach { (p, day) -> big.addView(R.id.profile_rows, row(p, day)) }

        // Collapsed (and lock screen): own compact layout, because the standard template hides the
        // text line as soon as it shows a progress bar.
        fun small() =
            RemoteViews(context.packageName, R.layout.notification_profiles_small).apply {
                setTextViewText(R.id.summary_title, title)
                setTextViewText(R.id.summary_line, line)
                setProgressBar(
                    R.id.summary_bar,
                    today.goalMl.coerceAtLeast(1),
                    today.waterMl.coerceAtMost(today.goalMl),
                    false,
                )
                setColorStateList(R.id.summary_bar, "setProgressTintList", ColorStateList.valueOf(shadeColor(main)))
                setColorStateList(
                    R.id.summary_bar,
                    "setProgressBackgroundTintList",
                    ColorStateList.valueOf(BrandColors.TRACK),
                )
            }

        fun base() =
            NotificationCompat
                .Builder(context, Notifications.CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_stat_drop)
                .setColor(BrandColors.WATER)
                .setContentTitle(title)
                .setContentText(line)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(small())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(Notifications.openAppIntent(context))

        val builder = base().setCustomBigContentView(big)
        if (settings.progressOnLockScreen) {
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(base().build())
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_SECRET)
        }
        return builder.build()
    }

    private fun row(
        profile: Profile,
        day: DaySummary,
    ): RemoteViews =
        RemoteViews(context.packageName, R.layout.notification_profile_row).apply {
            setTextViewText(R.id.profile_name, profile.displayName(context))
            setTextColor(R.id.profile_name, shadeColor(profile))
            setTextViewText(R.id.profile_value, "${amounts(day)} · ${short(day)}")
            setProgressBar(R.id.profile_bar, day.goalMl.coerceAtLeast(1), day.waterMl.coerceAtMost(day.goalMl), false)
            setColorStateList(R.id.profile_bar, "setProgressTintList", ColorStateList.valueOf(shadeColor(profile)))
            setColorStateList(
                R.id.profile_bar,
                "setProgressBackgroundTintList",
                ColorStateList.valueOf(BrandColors.TRACK),
            )
        }

    /** Profile color that stays readable on the (system light or dark) notification shade. */
    private fun shadeColor(profile: Profile): Int {
        val night =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        return if (night) profile.color.dark else profile.color.light
    }

    private fun amounts(day: DaySummary) = "${Format.litres(day.waterMl)} / ${Format.litres(day.goalMl)}"

    private fun short(day: DaySummary) = if (day.reached) "✓" else "${day.percent} %"

    private fun progressBuilder(
        title: String,
        text: String,
        trackerMood: MateMood,
        waterMl: Int,
        goalMl: Int,
    ): NotificationCompat.Builder {
        val style =
            NotificationCompat
                .ProgressStyle()
                .setProgressSegments(
                    listOf(NotificationCompat.ProgressStyle.Segment(goalMl).setColor(BrandColors.WATER)),
                )
                .setProgress(waterMl.coerceAtMost(goalMl))
                .setProgressTrackerIcon(IconCompat.createWithResource(context, trackerMood.drawable()))
        return NotificationCompat
            .Builder(context, Notifications.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_drop)
            .setColor(BrandColors.WATER)
            .setContentTitle(title)
            .setContentText(text)
            .setShortCriticalText(text.substringBefore(" ·").replace(" ", ""))
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setRequestPromotedOngoing(true)
            .setContentIntent(Notifications.openAppIntent(context))
    }

    private fun isShowingOngoing(): Boolean =
        context
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .any { it.id == Notifications.ID_PROGRESS && it.isOngoing }

    private fun celebration(waterMl: Int) =
        NotificationCompat
            .Builder(context, Notifications.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_drop)
            .setColor(BrandColors.WATER)
            .setContentTitle(context.getString(R.string.progress_goal_reached_title))
            .setContentText(context.getString(R.string.progress_goal_reached_text, Format.litres(waterMl)))
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(CELEBRATION_MS)
            .setContentIntent(Notifications.openAppIntent(context))
            .build()

    private companion object {
        const val CELEBRATION_MS = 10 * 60 * 1000L
    }
}
