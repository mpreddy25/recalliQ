package app.recalliq.data.files

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import app.recalliq.data.image.ImageSource
import app.recalliq.data.ocr.MlKitOcrEngine
import app.recalliq.domain.port.DocumentParser
import app.recalliq.domain.port.OcrEngine
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import java.io.File

private fun RawItem.file() = File(requireNotNull(Uri.parse(uri).path))

class ImageParser(private val ocr: OcrEngine) : DocumentParser {
    override fun supports(mimeType: String) = mimeType.startsWith("image/")
    override suspend fun parse(item: RawItem): OcrResult = ocr.recognize(item.uri)
}

class PlainTextParser : DocumentParser {
    override fun supports(mimeType: String) = mimeType.startsWith("text/")
    override suspend fun parse(item: RawItem): OcrResult = item.file().inputStream().use { input ->
        val buffer = ByteArray(MAX_BYTES)
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) break
            read += n
        }
        OcrResult(String(buffer, 0, read), emptyList())
    }

    private companion object { const val MAX_BYTES = 64 * 1024 }
}

/** The PDF's own text where Android can read it (API 35+); scanned pages and older phones go through OCR. */
class PdfParser(private val ocr: MlKitOcrEngine) : DocumentParser {
    override fun supports(mimeType: String) = mimeType == SharedStorageConnector.PDF

    override suspend fun parse(item: RawItem): OcrResult =
        ParcelFileDescriptor.open(item.file(), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { pdf ->
                val pages = (0 until minOf(pdf.pageCount, MAX_PAGES)).map { i -> pdf.openPage(i).use { readPage(it) } }
                // No word boxes: the item screen shows a PDF's text, not a page image.
                OcrResult(pages.joinToString("\n"), emptyList())
            }
        }

    private suspend fun readPage(page: PdfRenderer.Page): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val text = page.textContents.joinToString("\n") { it.text }
            if (text.isNotBlank()) return text
        }
        val scale = ImageSource.OCR_LONG_EDGE.toFloat() / maxOf(page.width, page.height)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        try {
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return ocr.recognize(bitmap).text
        } finally {
            bitmap.recycle()
        }
    }

    private companion object { const val MAX_PAGES = 5 }
}
