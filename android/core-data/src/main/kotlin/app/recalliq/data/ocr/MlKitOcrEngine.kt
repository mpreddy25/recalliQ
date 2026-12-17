package app.recalliq.data.ocr

import android.content.Context
import android.graphics.Bitmap
import app.recalliq.data.image.ImageSource
import app.recalliq.domain.model.WordBox
import app.recalliq.domain.port.OcrEngine
import app.recalliq.domain.port.OcrResult
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit Text Recognition v2 with the bundled Latin model: fully offline, no model download.
 * Word boxes are returned in the original image's pixel coordinates so the UI can highlight them.
 * Devanagari (bundled) is added later for Hindi text.
 */
class MlKitOcrEngine(private val context: Context) : OcrEngine {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun recognize(imageUri: String): OcrResult = withContext(Dispatchers.Default) {
        val decoded = ImageSource.decode(context, imageUri, ImageSource.OCR_LONG_EDGE)
        val scale = if (decoded.bitmap.width > 0) decoded.originalWidth.toFloat() / decoded.bitmap.width else 1f
        try {
            recognize(decoded.bitmap, scale)
        } finally {
            decoded.bitmap.recycle()
        }
    }

    /** Reads a bitmap the caller owns, e.g. a rendered PDF page. Boxes are multiplied by [scale]. */
    suspend fun recognize(bitmap: Bitmap, scale: Float = 1f): OcrResult {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        val words = result.textBlocks.flatMap { block -> block.lines.flatMap { it.elements } }.mapNotNull { element ->
            val box = element.boundingBox ?: return@mapNotNull null
            WordBox(
                text = element.text,
                x = (box.left * scale).toInt(),
                y = (box.top * scale).toInt(),
                w = (box.width() * scale).toInt(),
                h = (box.height() * scale).toInt(),
            )
        }
        val text = result.textBlocks.joinToString("\n") { block -> block.lines.joinToString("\n") { it.text } }
        return OcrResult(text, words)
    }

    fun close() = recognizer.close()
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
    addOnCanceledListener { cont.cancel() }
}
