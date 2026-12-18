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

/**
 * Word, Excel and PowerPoint files (.docx, .xlsx, .pptx): their text is XML inside a zip, read with the
 * platform's own parser. Spreadsheet cells keep their row order; at most 64 KB of text is kept.
 */
class OfficeParser : DocumentParser {
    override fun supports(mimeType: String) = mimeType in SharedStorageConnector.OFFICE_TYPES

    override suspend fun parse(item: RawItem): OcrResult {
        val shared = mutableListOf<String>()
        val parts = sortedMapOf<String, List<Cell>>(compareBy({ it.length }, { it }))
        java.util.zip.ZipInputStream(item.file().inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                val input = Limited(zip, MAX_ENTRY_BYTES)
                when {
                    name == "xl/sharedStrings.xml" -> shared += readCells(input, rowTag = "si").map { it.text }
                    name == "word/document.xml" || name.isSlide() || name.isSheet() -> parts[name] = readCells(input, rowTag = null)
                }
                entry = zip.nextEntry
            }
        }
        val text = StringBuilder()
        for (cell in parts.values.flatten()) {
            if (text.length >= MAX_CHARS) break
            text.append(cell.sharedIndex?.let { shared.getOrNull(it) } ?: cell.text).append(cell.end)
        }
        return OcrResult(text.take(MAX_CHARS).toString().trim(), emptyList())
    }

    private class Cell(val text: String, val end: Char, val sharedIndex: Int? = null)

    /** Text of `t` (and spreadsheet `v`) nodes; a paragraph, slide line or sheet row ends with a newline. */
    private fun readCells(input: java.io.InputStream, rowTag: String?): List<Cell> {
        val parser = android.util.Xml.newPullParser()
        parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(input, null)
        val cells = mutableListOf<Cell>()
        val current = StringBuilder()
        var inText = false
        var cellType: String? = null
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (event) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> when (parser.name) {
                    "t", "v" -> { inText = true; current.clear() }
                    "c" -> cellType = parser.getAttributeValue(null, "t")
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> if (inText) current.append(parser.text)
                org.xmlpull.v1.XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> { inText = false; cells += Cell(current.toString(), ' ') }
                    "v" -> {
                        inText = false
                        val value = current.toString()
                        cells += if (cellType == "s") Cell("", ' ', value.toIntOrNull()) else Cell(value, ' ')
                    }
                    "p", "row", "br", rowTag -> if (cells.isNotEmpty()) cells[cells.lastIndex] = cells.last().let { Cell(it.text, '\n', it.sharedIndex) }
                }
            }
            event = parser.next()
        }
        // Shared strings are one entry per `si`, however many runs it has.
        if (rowTag == "si") return cells.joinToString("") { it.text + if (it.end == '\n') "\u0000" else "" }
            .split('\u0000').dropLast(1).map { Cell(it, '\n') }
        return cells
    }

    private fun String.isSlide() = startsWith("ppt/slides/slide") && endsWith(".xml")
    private fun String.isSheet() = startsWith("xl/worksheets/sheet") && endsWith(".xml")

    /** Reads at most [limit] bytes of the current zip entry and never closes the zip. */
    private class Limited(private val input: java.io.InputStream, private var limit: Long) : java.io.InputStream() {
        override fun read(): Int = if (limit <= 0) -1 else input.read().also { if (it >= 0) limit-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (limit <= 0) return -1
            return input.read(b, off, minOf(len.toLong(), limit).toInt()).also { if (it > 0) limit -= it }
        }
        override fun close() = Unit
    }

    private companion object {
        const val MAX_CHARS = 64 * 1024
        const val MAX_ENTRY_BYTES = 8L * 1024 * 1024
    }
}
