package de.felixneumann.hydr8m8.shortcuts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.container
import de.felixneumann.hydr8m8.data.HydrationRepository
import de.felixneumann.hydr8m8.domain.Profile
import de.felixneumann.hydr8m8.domain.Profiles
import de.felixneumann.hydr8m8.ui.BrandColors
import de.felixneumann.hydr8m8.ui.Format
import de.felixneumann.hydr8m8.ui.displayName
import de.felixneumann.hydr8m8.ui.drawable
import kotlinx.coroutines.launch

/**
 * Publishes the user's launcher shortcuts: up to 3 presets plus "Undo last entry". A shortcut for
 * an additional profile is labelled "Oma: +200 ml" and gets a dot in the profile color.
 */
class ShortcutPublisher(
    private val context: Context,
) {
    private var lastSignature: String? = null

    suspend fun publish(
        repository: HydrationRepository,
        profiles: List<Profile>,
    ) {
        val byId = profiles.associateBy { it.id }
        val slots = repository.shortcutSlotsNow().filter { byId[it.profileId]?.selectable == true }
        val signature =
            slots.joinToString { s ->
                val p = byId.getValue(s.profileId)
                "${s.preset.id}:${s.preset.volumeMl}:${s.preset.abvPercent}:${s.preset.icon}:${p.id}:${p.name}:${p.color}"
            }
        if (signature == lastSignature) return
        lastSignature = signature

        val shortcuts =
            slots.mapIndexed { index, slot ->
                val preset = slot.preset
                val profile = byId.getValue(slot.profileId)
                val short = "+" + Format.presetTitle(preset)
                val long = "+" + Format.presetDisplay(preset)
                ShortcutInfoCompat
                    .Builder(context, "preset_${slot.profileId}_${preset.id}")
                    .setShortLabel(prefixed(profile, short))
                    .setLongLabel(prefixed(profile, long))
                    .setRank(index)
                    .setIcon(
                        iconBitmap(
                            preset.icon.drawable(),
                            BrandColors.forKind(preset.kind),
                            dot = profile.color.dark.takeUnless { profile.isMain },
                        ),
                    )
                    .setIntent(ShortcutActivity.logIntent(context, slot.profileId, preset.id))
                    .build()
            } +
                ShortcutInfoCompat
                    .Builder(context, "undo")
                    .setShortLabel(context.getString(R.string.shortcut_undo))
                    .setRank(slots.size)
                    .setIcon(iconBitmap(R.drawable.ic_undo, BrandColors.TEXT))
                    .setIntent(ShortcutActivity.undoIntent(context))
                    .build()
        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    private fun prefixed(
        profile: Profile,
        label: String,
    ): String =
        if (profile.isMain) {
            label
        } else {
            context.getString(
                R.string.shortcut_profile_label,
                profile.displayName(context),
                label,
            )
        }

    /**
     * Adaptive icon: dark full-bleed background with the colored line icon inside the safe zone,
     * so the white line icons stay visible and large in the launcher menu. [dot] adds a small
     * profile-colored dot at the lower right (still inside the safe zone).
     */
    private fun iconBitmap(
        drawableRes: Int,
        color: Int,
        dot: Int? = null,
    ): IconCompat {
        val size = ICON_PX
        val bitmap = createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BrandColors.CARD)
        val icon = context.getDrawable(drawableRes)!!.mutate()
        icon.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val inset = (size * ICON_INSET).toInt()
        icon.setBounds(inset, inset, size - inset, size - inset)
        icon.draw(canvas)
        if (dot != null) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val center = size * DOT_CENTER
            paint.color = BrandColors.CARD
            canvas.drawCircle(center, center, size * (DOT_RADIUS + DOT_RING), paint)
            paint.color = dot
            canvas.drawCircle(center, center, size * DOT_RADIUS, paint)
        }
        return IconCompat.createWithAdaptiveBitmap(bitmap)
    }

    private companion object {
        const val ICON_PX = 216
        const val ICON_INSET = 0.3f
        const val DOT_CENTER = 0.66f
        const val DOT_RADIUS = 0.075f
        const val DOT_RING = 0.025f
    }
}

/** Invisible activity that performs a shortcut action, shows a toast and finishes. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = container
        val presetId = intent.getLongExtra(EXTRA_PRESET_ID, -1)
        val profileId = intent.getLongExtra(EXTRA_PROFILE_ID, Profiles.MAIN_ID)
        val action = intent.action
        c.appScope.launch {
            c.repository.ensureSeeded()
            val message =
                when (action) {
                    ACTION_UNDO -> {
                        c.actions.undoLast()?.let {
                            val text = getString(R.string.undo_done, Format.volume(it.volumeMl), Format.time(it.at))
                            withProfile(c.repository.profile(it.profileId), text)
                        } ?: getString(R.string.undo_nothing)
                    }

                    else -> {
                        c.actions.logPreset(profileId, presetId)?.let { result ->
                            val today = result.history.todaySummary
                            val text =
                                getString(
                                    R.string.logged_toast,
                                    Format.volume(result.entry.volumeMl),
                                    Format.litres(today.waterMl),
                                    Format.litres(today.goalMl),
                                )
                            withProfile(c.repository.profile(profileId), text)
                        } ?: getString(R.string.preset_missing)
                    }
                }
            runOnUiThread { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
        }
        finish()
    }

    /** "Oma · text" for additional profiles. */
    private fun withProfile(
        profile: Profile?,
        text: String,
    ): String =
        if (profile == null ||
            profile.isMain
        ) {
            text
        } else {
            getString(R.string.profile_prefixed, profile.displayName(this), text)
        }

    companion object {
        private const val ACTION_LOG = "de.felixneumann.hydr8m8.shortcut.LOG"
        private const val ACTION_UNDO = "de.felixneumann.hydr8m8.shortcut.UNDO"
        private const val EXTRA_PRESET_ID = "preset_id"
        private const val EXTRA_PROFILE_ID = "profile_id"

        fun logIntent(
            context: Context,
            profileId: Long,
            presetId: Long,
        ): Intent =
            Intent(context, ShortcutActivity::class.java)
                .setAction(ACTION_LOG)
                .putExtra(EXTRA_PRESET_ID, presetId)
                .putExtra(EXTRA_PROFILE_ID, profileId)

        fun undoIntent(context: Context): Intent = Intent(context, ShortcutActivity::class.java).setAction(ACTION_UNDO)
    }
}
