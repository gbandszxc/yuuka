package com.github.gbandszxc.yuuka.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import kotlin.math.roundToInt

internal fun decodeScaledBitmap(source: ImageDecoder.Source, maxEdge: Int): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val width = info.size.width
        val height = info.size.height
        val longest = maxOf(width, height)
        if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest
            decoder.setTargetSize(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }
