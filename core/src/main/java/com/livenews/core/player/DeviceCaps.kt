package com.livenews.core.player

import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import androidx.media3.common.MimeTypes

object DeviceCaps {
    private const val TAG = "DeviceCaps"

    val isEmulator: Boolean =
        Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish" || Build.PRODUCT.startsWith("sdk_")

    /**
     * How many H.264 streams this device can decode at once, according to the decoder the
     * player will actually use (hardware first; on the emulator, the software decoder).
     * Logged with the decoder name and its performance points so real-device limits are visible.
     */
    fun maxConcurrentVideoDecoders(mime: String = MimeTypes.VIDEO_H264): Int {
        return try {
            val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
            val usable = if (isEmulator) decoders.filterNot { it.name.contains("goldfish") } else decoders
            val info = usable.firstOrNull() ?: return 0
            val caps = info.getCapabilitiesForType(mime)
            val instances = caps.maxSupportedInstances
            val perf = if (Build.VERSION.SDK_INT >= 29) {
                caps.videoCapabilities?.supportedPerformancePoints?.joinToString() ?: "none"
            } else "n/a"
            Log.i(TAG, "Video decoder ${info.name}: maxSupportedInstances=$instances, performancePoints=[$perf]")
            instances
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't query decoder capabilities", e)
            1
        }
    }
}
