package com.livenews.phone

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.util.Log
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.livenews.core.data.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * Channel shortcuts on the launcher:
 * - Long-pressing the app icon lists the most recently watched channels.
 * - Any channel can be pinned to the home screen as its own icon (swipe its guide row).
 *
 * Both open the app on that channel. A pinned channel that leaves the lineup is disabled, and
 * enabled again if it comes back.
 */
class ChannelShortcuts(private val context: Context) {

    private val manager: ShortcutManager? = context.getSystemService(ShortcutManager::class.java)

    enum class PinResult { Requested, AlreadyPinned, Unsupported }

    /** Long-press menu: [recent] channels, most recent first. Also checks pins against [lineup]. */
    suspend fun update(recent: List<Channel>, lineup: List<Channel>) {
        val manager = manager ?: return
        val count = min(manager.maxShortcutCountPerActivity, MAX_RECENT)
        val infos = recent.take(count).mapIndexed { rank, ch -> shortcut(ch, rank) }
        val available = lineup.map { shortcutId(it) }.toSet()
        try {
            val pinned = manager.pinnedShortcuts
            pinned.filter { !it.isEnabled && it.id in available }.map { it.id }
                .takeIf { it.isNotEmpty() }?.let(manager::enableShortcuts)
            manager.dynamicShortcuts = infos
            pinned.filter { it.isEnabled && it.id !in available }.map { it.id }
                .takeIf { it.isNotEmpty() }
                ?.let { manager.disableShortcuts(it, context.getString(R.string.shortcut_disabled)) }
        } catch (e: IllegalStateException) {
            // Rate limited (only possible while the app is in the background); the next change retries.
            Log.w(TAG, "Couldn't update shortcuts", e)
        }
    }

    /** Ask the launcher to put [ch] on the home screen; it shows its own confirmation. */
    suspend fun requestPin(ch: Channel): PinResult {
        val manager = manager ?: return PinResult.Unsupported
        if (!manager.isRequestPinShortcutSupported) return PinResult.Unsupported
        if (manager.pinnedShortcuts.any { it.id == shortcutId(ch) && it.isEnabled }) return PinResult.AlreadyPinned
        val info = shortcut(ch, rank = 0)
        return try {
            if (manager.requestPinShortcut(info, null)) PinResult.Requested else PinResult.Unsupported
        } catch (e: IllegalStateException) {
            // The app must be in the foreground to ask.
            Log.w(TAG, "Couldn't request pin", e)
            PinResult.Unsupported
        }
    }

    /** The user opened [channelId] from a shortcut: helps the launcher rank its suggestions. */
    fun reportUsed(channelId: String) {
        manager?.reportShortcutUsed(SHORTCUT_PREFIX + channelId)
    }

    private suspend fun shortcut(ch: Channel, rank: Int): ShortcutInfo =
        ShortcutInfo.Builder(context, shortcutId(ch))
            .setShortLabel(ch.name)
            .setLongLabel(ch.name)
            .setIcon(Icon.createWithAdaptiveBitmap(icon(ch)))
            .setRank(rank)
            .setIntent(
                Intent(Intent.ACTION_VIEW)
                    .setClass(context, MainActivity::class.java)
                    .putExtra(EXTRA_CHANNEL_ID, ch.id)
            )
            .build()

    /**
     * The channel logo on the same light tile the guide uses. Launchers mask adaptive icons to
     * their own shape and show only the middle 66 of 108 units, so the logo stays inside that.
     */
    private suspend fun icon(ch: Channel): Bitmap {
        val logo = ch.logo?.let { loadLogo(it) }
        return withContext(Dispatchers.Default) {
            val bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(TILE_COLOR)
            if (logo != null) {
                val scale = min(ICON_PX * 0.56f / logo.width, ICON_PX * 0.40f / logo.height)
                val w = logo.width * scale
                val h = logo.height * scale
                val left = (ICON_PX - w) / 2
                val top = (ICON_PX - h) / 2
                canvas.drawBitmap(logo, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
            } else {
                // Same fallback as the guide: the first letters of the first two words.
                val text = ch.name.split(' ').take(2).joinToString("") { it.take(1) }.uppercase()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = TEXT_COLOR
                    typeface = Typeface.DEFAULT_BOLD
                    textAlign = Paint.Align.CENTER
                    textSize = ICON_PX * 0.22f
                }
                canvas.drawText(text, ICON_PX / 2f, ICON_PX / 2f - (paint.descent() + paint.ascent()) / 2, paint)
            }
            bitmap
        }
    }

    private suspend fun loadLogo(url: String): Bitmap? = try {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(LOGO_PX)
            .allowHardware(false) // drawn into a software canvas
            .build()
        (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        const val EXTRA_CHANNEL_ID = "com.livenews.phone.CHANNEL_ID"
        /** How many recent channels the long-press menu shows. */
        const val MAX_RECENT = 3
        private const val TAG = "ChannelShortcuts"
        private const val SHORTCUT_PREFIX = "channel:"
        /** 108dp at the highest launcher density (xxxhdpi). */
        private const val ICON_PX = 432
        private const val LOGO_PX = 320
        private const val TILE_COLOR = 0xFFF2F4F7.toInt()
        private const val TEXT_COLOR = 0xFF0B0F17.toInt()

        private fun shortcutId(ch: Channel) = SHORTCUT_PREFIX + ch.id
    }
}
