package com.offai.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** A photo or document the user attached, already turned into text. */
data class Attachment(
    val name: String,
    /** "photo" or "pdf" */
    val kind: String,
    /** Short description, e.g. "3 pages · 1,240 words". */
    val info: String,
    /** The text the model will read (may be cut short to fit its memory). */
    val text: String,
    /** How much of the model's memory this uses, 0–100. */
    val memoryPercent: Int = 0,
    /** Set when the file was too long and only part of it is used. */
    val warning: String? = null,
)

/**
 * Turns photos and PDFs into text, fully on the phone.
 * Photos: Google ML Kit text recognition (Latin + Devanagari models are bundled in the app).
 * PDFs: the text inside the file, and scanned pages go through the photo reader.
 */
class DocReader(private val context: Context) {
    private val latin by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val devanagari by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }
    private var pdfReady = false

    /** Call off the main thread. */
    fun readPhoto(uri: Uri): Attachment {
        val bitmap = loadBitmap(uri)
        val text = try { ocr(bitmap) } finally { bitmap.recycle() }
        if (text.isBlank()) throw FriendlyException("I couldn't find any text in that photo. Try a sharper, well-lit photo, held straight.")
        return Attachment(displayName(uri, "Photo"), "photo", "${words(text)} words", text)
    }

    /** Call off the main thread. [progress] gets (page, pageCount). */
    fun readPdf(uri: Uri, tokenBudget: Int, progress: (Int, Int) -> Unit): Attachment {
        if (!pdfReady) { PDFBoxResourceLoader.init(context.applicationContext); pdfReady = true }
        val name = displayName(uri, "Document.pdf")
        val file = File(context.cacheDir, "reading.pdf")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                ?: throw FriendlyException("Couldn't open that file.")

            val pages = ArrayList<String>()
            var pageCount = 0
            var scanned = 0
            var skipped = 0
            val doc = try {
                PDDocument.load(file)
            } catch (e: InvalidPasswordException) {
                throw FriendlyException("This PDF is password-protected. Open it in another app, save an unlocked copy, and try again.")
            } catch (e: Exception) {
                throw FriendlyException("Couldn't read this PDF: ${e.message ?: "it may be damaged"}")
            }
            doc.use { d ->
                pageCount = d.numberOfPages
                val stripper = PDFTextStripper()
                stripper.setSortByPosition(true)
                var tokens = 0
                val renderer = try {
                    PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
                } catch (_: Exception) { null }
                try {
                    for (i in 1..min(pageCount, MAX_PAGES)) {
                        progress(i, pageCount)
                        stripper.setStartPage(i)
                        stripper.setEndPage(i)
                        var text = (try { stripper.getText(d) } catch (_: Exception) { "" }).trim()
                        if (looksEmpty(text)) {
                            // A scanned page: read it like a photo, but only while it will still fit.
                            if (renderer != null && tokens < tokenBudget && scanned < MAX_SCANNED_PAGES) {
                                val ocrText = renderPage(renderer, i - 1)?.let { bmp -> try { ocr(bmp) } finally { bmp.recycle() } }.orEmpty()
                                if (ocrText.isNotBlank()) { text = ocrText.trim(); scanned++ }
                            } else if (renderer != null) skipped++
                        }
                        pages.add(text)
                        tokens += estimateTokens(text)
                        // Way past what the model can hold: stop early so big books stay quick.
                        if (tokens > tokenBudget * 4) break
                    }
                } finally {
                    renderer?.close()
                }
            }
            val readPages = pages.size
            val joined = pages.mapIndexed { i, t -> if (t.isBlank()) "" else "[Page ${i + 1}]\n$t" }
                .filter { it.isNotEmpty() }.joinToString("\n\n")
            if (joined.isBlank()) throw FriendlyException("I couldn't find any text in this PDF.")
            val info = buildString {
                append(if (pageCount == 1) "1 page" else "$pageCount pages")
                append(" · ").append("%,d".format(words(joined))).append(if (readPages < pageCount) "+ words" else " words")
                if (scanned > 0) append(" · $scanned scanned")
            }
            val att = Attachment(name, "pdf", info, joined)
            return if (skipped > 0 || readPages < pageCount) att.copy(warning = "Only part of this PDF fits.") else att
        } finally {
            file.delete()
        }
    }

    private fun looksEmpty(text: String): Boolean {
        if (text.length < 25) return true
        // Some PDFs (often Hindi ones) have broken text inside: mostly symbols, not letters.
        val letters = text.count { it.isLetterOrDigit() }
        return letters * 2 < text.count { !it.isWhitespace() }
    }

    private fun renderPage(renderer: PdfRenderer, index: Int): Bitmap? = try {
        val page = renderer.openPage(index)
        try {
            val scale = 2200f / max(page.width, page.height)
            val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        } finally {
            page.close()
        }
    } catch (_: Exception) { null }

    /** Reads both scripts; if the Hindi/Marathi/Nepali reader found Devanagari, it wins (it also reads English). */
    private fun ocr(bitmap: Bitmap): String {
        val image = InputImage.fromBitmap(bitmap, 0)
        val english = try { Tasks.await(latin.process(image)).text } catch (_: Exception) { "" }
        val indic = try { Tasks.await(devanagari.process(image)).text } catch (_: Exception) { "" }
        val devCount = indic.count { it in 'ऀ'..'ॿ' }
        return if (devCount >= 5) indic else english.ifBlank { indic }
    }

    private fun loadBitmap(uri: Uri): Bitmap {
        val maxSide = 3000
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val s = min(1f, maxSide.toFloat() / max(w, h))
                    if (s < 1f) decoder.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: throw FriendlyException("Couldn't open that photo.")
        } catch (e: FriendlyException) {
            throw e
        } catch (e: Exception) {
            throw FriendlyException("Couldn't open that photo: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun displayName(uri: Uri, fallback: String): String = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: fallback
    } catch (_: Exception) {
        fallback
    }

    fun close() {
        try { latin.close() } catch (_: Throwable) {}
        try { devanagari.close() } catch (_: Throwable) {}
    }

    companion object {
        private const val MAX_PAGES = 300
        private const val MAX_SCANNED_PAGES = 25

        fun words(text: String) = text.split(Regex("\\s+")).count { it.isNotBlank() }

        /**
         * Rough token count. English is about 3–4 letters per token; Hindi and other
         * scripts use far more tokens per letter, so they count heavier.
         */
        fun estimateTokens(text: String): Int {
            var ascii = 0
            var other = 0
            for (c in text) if (c.code < 128) ascii++ else other++
            return ascii / 3 + (other * 10) / 12 + 8
        }

        /**
         * Cuts [att] down to [tokenBudget] tokens if needed, and works out the memory
         * use and a friendly warning. [maxTokens] is the model's whole memory.
         */
        fun fit(att: Attachment, tokenBudget: Int, maxTokens: Int, modelName: String): Attachment {
            val total = estimateTokens(att.text)
            if (total <= tokenBudget && att.warning == null) {
                return att.copy(memoryPercent = (total * 100 / maxTokens).coerceIn(1, 100))
            }
            var text = att.text
            if (total > tokenBudget) {
                // Find where the budget runs out, then end on a paragraph or sentence.
                var tokens = 8
                var cut = text.length
                for (i in text.indices) {
                    tokens += if (text[i].code < 128) 1 else 3 // ~1/3 and ~10/12 tokens, in thirds
                    if (tokens / 3 > tokenBudget) { cut = i; break }
                }
                val para = text.lastIndexOf("\n\n", cut)
                val sentence = text.lastIndexOf(". ", cut)
                val end = when {
                    para > cut * 0.8 -> para
                    sentence > cut * 0.8 -> sentence + 1
                    else -> cut
                }
                text = text.substring(0, end).trimEnd()
            }
            val usedPct = (estimateTokens(text).toLong() * 100 / max(total, 1)).toInt().coerceIn(1, 99)
            val lastPage = Regex("\\[Page (\\d+)]").findAll(text).lastOrNull()?.groupValues?.get(1)
            val fitsWords = words(text)
            val warning = buildString {
                append("Too long for $modelName's memory. ")
                append("Using the first ~$usedPct%")
                if (lastPage != null) append(" (up to page $lastPage)")
                append(", about ${"%,d".format(fitsWords)} words. Ask about that part, or try a bigger model.")
            }
            return att.copy(
                text = text,
                memoryPercent = (estimateTokens(text) * 100 / maxTokens).coerceIn(1, 100),
                warning = warning,
            )
        }
    }
}
