package de.felixneumann.hydr8m8.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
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
import androidx.glance.appwidget.action.actionStartActivity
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
import de.felixneumann.hydr8m8.domain.MateMood
import de.felixneumann.hydr8m8.domain.Preset
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.domain.Surfaces
import de.felixneumann.hydr8m8.notifications.Notifications
import de.felixneumann.hydr8m8.ui.BrandColors
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.drawable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

internal data class WidgetData(
    val config: WidgetConfig,
    /** Name of an additional profile (shown as a tag); null for the main profile. */
    val profileLabel: String?,
    val profileColor: Int,
    /** The widget's profile was deleted: show a hint instead of data. */
    val profileMissing: Boolean,
    val presets: List<Preset>,
    val waterMl: Int,
    val goalMl: Int,
    val percent: Int,
    val mood: MateMood,
    val streakDays: Int,
    val jokers: Int,
    val nextReminder: Instant?,
) {
    val fraction: Float get() = if (goalMl > 0) waterMl.toFloat() / goalMl else 0f
}

internal data class Palette(
    val background: Color?,
    val text: Color,
    val muted: Color,
    val button: Color,
    val track: Int,
)

internal fun paletteFor(config: WidgetConfig): Palette {
    val alpha = config.opacityPercent / 100f
    return when (config.background) {
        WidgetBackground.DARK -> {
            Palette(
                Color(BrandColors.NIGHT).copy(alpha = alpha),
                Color(BrandColors.TEXT),
                Color(BrandColors.MUTED),
                Color(0xFF173F63),
                BrandColors.TRACK,
            )
        }

        WidgetBackground.LIGHT -> {
            Palette(
                Color(0xFFF4F8FC).copy(alpha = alpha),
                Color(0xFF0F1D2A),
                Color(0xFF53606C),
                Color(0xFFD3E7FB),
                0xFFD9E6F2.toInt(),
            )
        }

        WidgetBackground.TRANSPARENT -> {
            Palette(null, Color.White, Color(0xFFDDE8F2), Color(0x33FFFFFF), 0x55FFFFFF)
        }
    }
}

@Composable
internal fun WidgetContent(data: WidgetData) {
    val size = LocalSize.current
    val palette = paletteFor(data.config)
    var modifier = GlanceModifier.fillMaxSize().cornerRadius(26.dp)
    palette.background?.let { modifier = modifier.background(ColorProvider(it)) }
    Box(modifier = modifier.padding(8.dp), contentAlignment = Alignment.Center) {
        when {
            data.profileMissing -> {
                MissingProfile(data, palette)
            }

            size.height >= HydrationWidget.SQUARE.height && size.width >= HydrationWidget.LARGE.width -> {
                Large(
                    data,
                    palette,
                )
            }

            size.height >= HydrationWidget.SQUARE.height -> {
                Square(data, palette)
            }

            size.width >= HydrationWidget.WIDE.width -> {
                Wide(data, palette)
            }

            size.width >= HydrationWidget.WIDE_SHORT.width -> {
                WideShort(data, palette)
            }

            else -> {
                Tiny(data)
            }
        }
    }
}

/** Opens the app, for an additional profile directly in that profile. */
@Composable
private fun openApp(data: WidgetData): Action {
    val context = LocalContext.current
    val profileId = data.config.profileId
    if (profileId == Profiles.MAIN_ID) return actionStartActivity<MainActivity>()
    return actionStartActivity(
        Intent(context, MainActivity::class.java)
            .putExtra(Notifications.EXTRA_PROFILE_ID, profileId)
            .setData(Uri.parse("hydr8m8://profile/$profileId")),
    )
}

/** "● Oma" in the profile color, for widgets of additional profiles. */
@Composable
private fun ProfileTag(
    data: WidgetData,
    sizeSp: Int = 11,
) {
    val label = data.profileLabel ?: return
    Text(
        text = "● $label",
        style =
            TextStyle(
                color = ColorProvider(Color(data.profileColor)),
                fontSize = sizeSp.sp,
                fontWeight = FontWeight.Bold,
            ),
        maxLines = 1,
    )
}

/** The widget's profile was deleted: Android does not let apps remove widgets, so explain and offer re-assigning. */
@Composable
private fun MissingProfile(
    data: WidgetData,
    palette: Palette,
) {
    val context = LocalContext.current
    val configure =
        actionStartActivity(
            Intent(context, WidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, data.config.appWidgetId)
                .setData(Uri.parse("hydr8m8://widget/${data.config.appWidgetId}")),
        )
    val big = LocalSize.current.height >= HydrationWidget.SQUARE.height
    Column(
        modifier = GlanceModifier.fillMaxSize().clickable(configure),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = context.getString(R.string.widget_profile_deleted),
            style = TextStyle(color = ColorProvider(palette.text), fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        if (big || LocalSize.current.width >= HydrationWidget.WIDE.width) {
            Text(
                text = context.getString(R.string.widget_profile_deleted_hint),
                style = TextStyle(color = ColorProvider(palette.muted), fontSize = 11.sp),
                maxLines = if (big) 3 else 1,
            )
        }
    }
}

@Composable
private fun AmountText(
    data: WidgetData,
    palette: Palette,
    sizeSp: Int = 13,
) {
    Text(
        text = "${Format.litres(data.waterMl)} / ${Format.litres(data.goalMl)}",
        style = TextStyle(color = ColorProvider(palette.text), fontSize = sizeSp.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
    )
}

@Composable
private fun Tiny(data: WidgetData) {
    val tapPreset = data.config.tapPresetId ?: data.presets.firstOrNull()?.id
    val action = tapPreset?.let { logAction(data.config.profileId, it) } ?: openApp(data)
    Box(modifier = GlanceModifier.fillMaxSize().clickable(action), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(WidgetBitmaps.ring(data.fraction, RING_PX, RING_PX * 0.1f)),
            contentDescription = null,
            modifier = GlanceModifier.fillMaxSize(),
        )
        Text(
            text = "${data.percent}%",
            style =
                TextStyle(
                    color = ColorProvider(Color(BrandColors.TEXT)),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                ),
        )
    }
}

@Composable
private fun WideShort(
    data: WidgetData,
    palette: Palette,
) {
    Column(
        modifier = GlanceModifier.fillMaxSize().clickable(openApp(data)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileTag(data)
        Text(
            text = "${Format.litres(data.waterMl)} · ${data.percent}%",
            style = TextStyle(color = ColorProvider(palette.text), fontSize = 13.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(GlanceModifier.height(6.dp))
        ProgressBar(data, palette)
    }
}

@Composable
private fun ProgressBar(
    data: WidgetData,
    palette: Palette,
) {
    Image(
        provider = ImageProvider(WidgetBitmaps.bar(data.fraction, BAR_W_PX, BAR_H_PX, palette.track)),
        contentDescription = null,
        modifier = GlanceModifier.fillMaxWidth().height(10.dp),
    )
}

@Composable
private fun Wide(
    data: WidgetData,
    palette: Palette,
) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        if (data.config.showMate) {
            Image(
                provider = ImageProvider(data.mood.drawable()),
                contentDescription = null,
                modifier = GlanceModifier.size(40.dp).clickable(openApp(data)),
            )
            Spacer(GlanceModifier.width(8.dp))
        }
        Column(modifier = GlanceModifier.defaultWeight().clickable(openApp(data))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (data.profileLabel != null) {
                    ProfileTag(data, sizeSp = 13)
                    Spacer(GlanceModifier.width(6.dp))
                }
                AmountText(data, palette)
                Text(
                    text = "  ${data.percent}%",
                    style = TextStyle(color = ColorProvider(palette.muted), fontSize = 12.sp),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(5.dp))
            ProgressBar(data, palette)
        }
        Spacer(GlanceModifier.width(8.dp))
        // Buttons get a fixed share so the progress column keeps its space.
        val mateWidth = if (data.config.showMate) 48.dp else 0.dp
        val buttonsWidth = (LocalSize.current.width - mateWidth - 24.dp) * WIDE_BUTTONS_SHARE
        Buttons(data, palette, maxButtons = 3, compact = true, modifier = GlanceModifier.width(buttonsWidth))
    }
}

@Composable
private fun Square(
    data: WidgetData,
    palette: Palette,
) {
    Column(modifier = GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ProfileTag(data)
        Box(
            modifier = GlanceModifier.defaultWeight().fillMaxWidth().clickable(openApp(data)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(WidgetBitmaps.ring(data.fraction, RING_PX, RING_PX * 0.09f, palette.track)),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxHeight(),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (data.config.showMate) {
                    Image(
                        provider = ImageProvider(data.mood.drawable()),
                        contentDescription = null,
                        modifier = GlanceModifier.size(32.dp),
                    )
                }
                Text(
                    text = Format.litres(data.waterMl),
                    style =
                        TextStyle(
                            color = ColorProvider(palette.text),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                )
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        Buttons(data, palette, maxButtons = 2, compact = true)
    }
}

@Composable
private fun Large(
    data: WidgetData,
    palette: Palette,
) {
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(WidgetBitmaps.glass(data.fraction, GLASS_W_PX, GLASS_H_PX)),
            contentDescription = null,
            modifier = GlanceModifier.width(70.dp).fillMaxHeight().clickable(openApp(data)),
        )
        Spacer(GlanceModifier.width(10.dp))
        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().clickable(openApp(data)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    ProfileTag(data)
                    AmountText(data, palette, sizeSp = 16)
                    Text(
                        text = "${data.percent}%",
                        style = TextStyle(color = ColorProvider(palette.muted), fontSize = 12.sp),
                    )
                }
                if (data.config.showMate) {
                    Image(
                        provider = ImageProvider(data.mood.drawable()),
                        contentDescription = null,
                        modifier = GlanceModifier.size(36.dp),
                    )
                }
            }
            if (data.config.showInfo) {
                val info =
                    buildList {
                        add("🔥 ${data.streakDays}")
                        if (data.jokers > 0) add("🛡 ${data.jokers}")
                        data.nextReminder?.let { add("🔔 ${Format.time(it)}") }
                    }.joinToString("   ")
                Text(
                    text = info,
                    style = TextStyle(color = ColorProvider(palette.muted), fontSize = 11.sp),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Buttons(data, palette, maxButtons = 4, compact = false)
        }
    }
}

@Composable
private fun Buttons(
    data: WidgetData,
    palette: Palette,
    maxButtons: Int,
    compact: Boolean,
    modifier: GlanceModifier = GlanceModifier.fillMaxWidth(),
) {
    val presets = data.presets.take(if (data.config.showUndo) maxButtons - 1 else maxButtons)
    Row(modifier = modifier) {
        presets.forEachIndexed { index, preset ->
            if (index > 0) Spacer(GlanceModifier.width(5.dp))
            Button(
                icon = preset.icon.drawable(),
                tint = BrandColors.forKind(preset.kind),
                label = if (compact) shortLabel(preset) else Format.presetTitle(preset),
                palette = palette,
                action = logAction(data.config.profileId, preset.id),
                compact = compact,
            )
        }
        if (data.config.showUndo) {
            if (presets.isNotEmpty()) Spacer(GlanceModifier.width(5.dp))
            Button(
                R.drawable.ic_undo,
                palette.muted.toArgbInt(),
                "",
                palette,
                undoAction(data.config.profileId),
                compact,
            )
        }
    }
}

private fun Color.toArgbInt(): Int =
    android.graphics.Color.argb(alpha, red, green, blue)

private fun shortLabel(preset: Preset): String =
    if (preset.volumeMl <
        ML_PER_LITRE
    ) {
        "${preset.volumeMl}"
    } else {
        Format.volume(preset.volumeMl).removeSuffix(" L") + "L"
    }

@Composable
private fun androidx.glance.layout.RowScope.Button(
    icon: Int,
    tint: Int,
    label: String,
    palette: Palette,
    action: androidx.glance.action.Action,
    compact: Boolean,
) {
    Row(
        modifier =
            GlanceModifier
                .defaultWeight()
                .height(if (compact) 36.dp else 40.dp)
                .cornerRadius(14.dp)
                .background(ColorProvider(palette.button))
                .clickable(action),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = label,
            colorFilter = ColorFilter.tint(ColorProvider(Color(tint))),
            modifier = GlanceModifier.size(18.dp),
        )
        if (label.isNotEmpty()) {
            Text(
                text = label,
                style = TextStyle(color = ColorProvider(palette.text), fontSize = 11.sp),
                maxLines = 1,
            )
        }
    }
}

private const val RING_PX = 240
private const val WIDE_BUTTONS_SHARE = 0.55f
private const val BAR_W_PX = 600
private const val BAR_H_PX = 24
private const val GLASS_W_PX = 180
private const val GLASS_H_PX = 260
private const val ML_PER_LITRE = 1000
