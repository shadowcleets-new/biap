/**
 * @file QrLabels.kt
 * @description QR labels for designs and their sizes: what a code says, reading it back, and
 *   an A4 sheet laid out for standard 21-up sticker paper (3 x 7, 63.5 x 38.1 mm).
 *
 *   A code holds only `biap://design/<id>` or `biap://design/<id>?size=<size>` - an opaque id,
 *   no name, stock or price - so a label photographed by someone else reveals nothing.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS & CONFIG
 * 3. PAYLOAD (pure)
 * 4. RENDERING
 */
package com.sc.biap.util

// #region Imports
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.sc.biap.data.Design
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
// #endregion

object QrLabels {

    // #region Constants
    private const val MM = 72f / 25.4f
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val COLS = 3
    private const val ROWS = 7
    private val LABEL_W = 63.5f * MM
    private val LABEL_H = 38.1f * MM
    private val PITCH_X = 66.0f * MM
    private val LEFT = 7.2f * MM
    private val TOP = 15.15f * MM
    // #endregion

    // #region Payload

    /** What a label's code says. */
    fun payload(designId: String, size: String? = null): String = "biap://design/" + URLEncoder.encode(designId, "UTF-8") + (size?.let { "?size=" + URLEncoder.encode(it, "UTF-8") } ?: "")

    /** Design id and optional size from a scanned code, or null if it is not a BIAP label. */
    fun parse(text: String): Pair<String, String?>? {
        val prefix = "biap://design/"
        if (!text.startsWith(prefix)) return null
        val rest = text.removePrefix(prefix)
        val id = URLDecoder.decode(rest.substringBefore('?'), "UTF-8").takeIf { it.isNotBlank() } ?: return null
        val size = rest.substringAfter("?size=", "").takeIf { it.isNotBlank() }?.let { URLDecoder.decode(it, "UTF-8") }
            ?.let { SizeUtils.stored(it) }
        return id to size
    }
    // #endregion

    // #region Rendering

    /** What goes on the sheet: one for the design (null), then [perSize] of each size, smallest first. */
    fun labelsFor(design: Design, perSize: Int = 1): List<String?> = listOf<String?>(null) +
        SizeUtils.sortSizes(design.sizeInventories.map { it.size }).flatMap { size -> List(perSize) { size } }

    /** Sheets of sticker paper [count] labels take. */
    fun pagesFor(count: Int): Int = (count + COLS * ROWS - 1) / (COLS * ROWS)

    /** One label as it will print, to look at first. */
    fun preview(design: Design, size: String?): Bitmap {
        val scale = 4
        val bmp = Bitmap.createBitmap((LABEL_W * scale).toInt(), (LABEL_H * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        canvas.scale(scale.toFloat(), scale.toFloat())
        drawLabel(canvas, RectF(0f, 0f, LABEL_W, LABEL_H), design, size)
        return bmp
    }

    /** A crisp black-on-white QR bitmap, [px] square. */
    fun qrBitmap(text: String, px: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.MARGIN to 1))
        val pixels = IntArray(px * px) { i -> if (matrix[i % px, i / px]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, px, px, Bitmap.Config.ARGB_8888)
    }

    /** [labelsFor], over as many sheets as needed. */
    suspend fun sheetPdf(context: Context, design: Design, perSize: Int = 1): File = withContext(Dispatchers.IO) {
        val labels = labelsFor(design, perSize)
        val doc = PdfDocument()
        try {
            labels.chunked(COLS * ROWS).forEachIndexed { pageIndex, chunk ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageIndex + 1).create())
                chunk.forEachIndexed { i, size ->
                    val x = LEFT + (i % COLS) * PITCH_X
                    val y = TOP + (i / COLS) * LABEL_H
                    drawLabel(page.canvas, RectF(x, y, x + LABEL_W, y + LABEL_H), design, size)
                }
                doc.finishPage(page)
            }
            DesignShare.shareDir(context).resolve(DesignShare.fileName("${design.name} labels", "pdf")).also { out -> out.outputStream().use { doc.writeTo(it) } }
        } finally {
            doc.close()
        }
    }

    private fun drawLabel(c: Canvas, box: RectF, design: Design, size: String?) {
        val pad = 3f * MM
        val qrSide = box.height() - 2 * pad
        val qr = qrBitmap(payload(design.id, size), 300)
        c.drawBitmap(qr, null, RectF(box.left + pad, box.top + pad, box.left + pad + qrSide, box.top + pad + qrSide), null)
        qr.recycle()

        val textLeft = box.left + pad * 2 + qrSide
        val textWidth = box.right - pad - textLeft
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val big = Paint(ink).apply {
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }
        val small = Paint(ink).apply { textSize = 8f }
        c.drawText(DesignShare.ellipsize(size?.let { SizeUtils.label(it) } ?: "ALL", big, textWidth), textLeft, box.top + pad + 22f, big)
        // The name over two lines at most; enough to tell labels apart on a rack.
        val words = design.name.split(' ')
        var line = ""
        val lines = mutableListOf<String>()
        for (w in words) {
            val next = if (line.isEmpty()) w else "$line $w"
            if (small.measureText(next) <= textWidth) {
                line = next
            } else {
                lines += line
                line = w
            }
        }
        lines += line
        lines.take(2).forEachIndexed { i, l ->
            val shown = if (i == 1 && lines.size > 2) DesignShare.ellipsize("$l…", small, textWidth) else l
            c.drawText(DesignShare.ellipsize(shown, small, textWidth), textLeft, box.top + pad + 38f + i * 10f, small)
        }
    }
    // #endregion
}
