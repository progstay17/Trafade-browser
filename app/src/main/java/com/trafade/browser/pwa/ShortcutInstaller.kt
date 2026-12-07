package com.trafade.browser.pwa

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.trafade.browser.MainActivity
import com.trafade.browser.data.SpaceEntity
import kotlin.math.min

/**
 * "Install situs" versi Trafade: satu ikon di home screen untuk satu situs.
 * Tap ikon -> MainActivity dibuka lewat deep link trafade://open?space=<id>
 * dan situs langsung tampil di profil terakhir yang dipakai.
 */
object ShortcutInstaller {

    fun pin(context: Context, space: SpaceEntity, icon: Bitmap?): Boolean {
        val bitmap = icon ?: monogram(space.name, space.themeColor ?: DEFAULT_COLOR)
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("trafade://open?space=${space.id}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val shortcut = ShortcutInfoCompat.Builder(context, "space_${space.id}")
            .setShortLabel(space.name.take(24))
            .setLongLabel(space.name)
            .setIcon(IconCompat.createWithBitmap(bitmap))
            .setIntent(intent)
            .build()

        return runCatching {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }.getOrDefault(false)
    }

    fun unpin(context: Context, spaceId: Long) {
        runCatching {
            val id = "space_$spaceId"
            ShortcutManagerCompat.removeLongLivedShortcuts(context, listOf(id))
            val remaining = ShortcutManagerCompat.getDynamicShortcuts(context)
                .filterNot { it.id == id }
            ShortcutManagerCompat.setDynamicShortcuts(context, remaining)
        }
    }

    private const val DEFAULT_COLOR = 0xFF0F766E.toInt()

    /** Ikon cadangan kalau situs tidak punya manifest/ikon: huruf pertama + warna tema. */
    fun monogram(name: String, color: Int): Bitmap {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            textSize = size * 0.52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val letter = name.trim().firstOrNull()?.uppercase() ?: "T"
        val metrics = paint.fontMetrics
        val baseline = size / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(letter, size / 2f, baseline, paint)
        return bitmap
    }

    fun downsample(bitmap: Bitmap, max: Int = 192): Bitmap {
        val largest = min(bitmap.width, bitmap.height)
        if (largest <= max) return bitmap
        val scale = max.toFloat() / largest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true
        )
    }
}
