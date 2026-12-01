package de.felixneumann.hydr8m8.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import de.felixneumann.hydr8m8.MainActivity
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.container
import de.felixneumann.hydr8m8.data.WidgetBackground
import de.felixneumann.hydr8m8.data.WidgetConfig
import de.felixneumann.hydr8m8.domain.History
import de.felixneumann.hydr8m8.domain.MateMood
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.ProfileColor
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.domain.WakeSchedule
import de.felixneumann.hydr8m8.ui.BrandColors
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.drawable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

object WidgetUpdater {
    suspend fun updateAll(context: Context) {
        HydrationWidget().updateAll(context)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HydrationWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val c = context.container
        c.repository.ensureSeeded()
        c.repository.ensureWidgetDefaults(appWidgetId)
        // Glance keeps a session alive between updates, so the content must observe the data
        // instead of capturing a snapshot. The widget follows the profile of its configuration.
        val dataFlow =
            c.repository
                .widgetConfigFlow(appWidgetId)
                .flatMapLatest { config ->
                    combine(
                        c.repository.history(config.profileId),
                        c.repository.profileFlow(config.profileId),
                        c.repository.surface(Surfaces.widget(appWidgetId)),
                    ) { history, profile, presets ->
                        widgetData(context, config, profile, history, presets)
                    }
                }
        val initial = dataFlow.first()
        provideContent {
            val data by dataFlow.collectAsState(initial)
            WidgetContent(data)
        }
    }

    private suspend fun widgetData(
        context: Context,
        config: WidgetConfig,
        profile: Profile?,
        history: History,
        presets: List<Preset>,
    ): WidgetData {
        val today = history.todaySummary
        val schedule = profile?.settings?.schedule ?: WakeSchedule.DEFAULT
        val color = profile?.color ?: ProfileColor.BLUE
        return WidgetData(
            config = config,
            profileLabel = profile?.takeUnless { it.isMain }?.displayName(context),
            profileColor = if (config.background == WidgetBackground.LIGHT) color.light else color.dark,
            profileMissing = profile == null,
            presets = presets,
            waterMl = today.waterMl,
            goalMl = today.goalMl,
            percent = today.percent,
            mood =
                MateMood.of(
                    Instant.now(),
                    schedule.windowFor(history.today, ZoneId.systemDefault()),
                    today.waterMl,
                    today.goalMl,
                    today.hasAlcohol,
                ),
            streakDays = history.streak.currentDays,
            jokers = history.streak.jokers,
            nextReminder = profile?.let { context.container.reminderScheduler.nextReminderAt(it, history) },
        )
    }

    companion object {
        val TINY = DpSize(50.dp, 50.dp)
        val WIDE_SHORT = DpSize(110.dp, 50.dp)
        val WIDE = DpSize(240.dp, 50.dp)
        val SQUARE = DpSize(110.dp, 110.dp)
        val LARGE = DpSize(240.dp, 110.dp)
    }
}

private val PresetKey = ActionParameters.Key<Long>("preset_id")
private val ProfileKey = ActionParameters.Key<Long>("profile_id")

internal fun logAction(
    profileId: Long,
    presetId: Long,
) = actionRunCallback<LogPresetCallback>(actionParametersOf(PresetKey to presetId, ProfileKey to profileId))

internal fun undoAction(profileId: Long) = actionRunCallback<UndoCallback>(actionParametersOf(ProfileKey to profileId))

class LogPresetCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val id = parameters[PresetKey] ?: return
        context.container.actions.logPreset(parameters[ProfileKey] ?: Profiles.MAIN_ID, id)
    }
}

/** Undoes the last entry of the widget's profile. */
class UndoCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        context.container.actions.undoLast(parameters[ProfileKey] ?: Profiles.MAIN_ID)
    }
}

class HydrationWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HydrationWidget()

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        super.onDeleted(context, appWidgetIds)
        val c = context.container
        c.appScope.launch { appWidgetIds.forEach { c.repository.deleteWidget(it) } }
    }
}
