package com.edgemind.recalliq.data.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import java.io.File

/**
 * Decodes images at a bounded size. OCR does not need 50 MP: ~1280 px on the long edge reads
 * receipts just as well for a fraction of the CPU, memory and heat.
 * Supports content://, file:// and asset://path URIs.
 */
object ImageSource {
    const val OCR_LONG_EDGE = 1280

    data class Decoded(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int)

    fun decode(context: Context, uri: String, maxLongEdge: Int): Decoded {
        val source = when {
            uri.startsWith(ASSET) -> ImageDecoder.createSource(context.assets, uri.removePrefix(ASSET))
            uri.startsWith("file://") -> ImageDecoder.createSource(File(Uri.parse(uri).path!!))
            else -> ImageDecoder.createSource(context.contentResolver, Uri.parse(uri))
        }
        var original = Size(0, 0)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            original = info.size
            val longEdge = maxOf(info.size.width, info.size.height)
            if (longEdge > maxLongEdge) {
                val scale = maxLongEdge.toFloat() / longEdge
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        return Decoded(bitmap, original.width, original.height)
    }

    const val ASSET = "asset://"
}
