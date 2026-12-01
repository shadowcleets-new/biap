/**
 * @file CataloguePdf.kt
 * @description A4 lookbook for buyers: a cover page, then four designs to a page with photo,
 *   name, category, sizes in stock and (optionally) prices. Built with Android's own
 *   PdfDocument, so there is no PDF library to ship or keep updated.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS & CONFIG
 * 3. MAIN EXPORT
 * 4. HELPER UTILITIES
 */
package com.sc.biap.util

// #region Imports
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.sc.biap.data.Design
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
// #endregion

object CataloguePdf {

    // #region Constants
    // A4 in PDF points (1/72 inch).
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 36f
    private const val GAP = 16f
    private const val PER_PAGE = 4
    // #endregion

    // #region Main export

    /** What a buyer is shown: active designs with something to sell, by name. */
    fun designsFor(all: List<Design>): List<Design> = all.filter { !it.isArchived && it.sizeInventories.any { s -> s.stock > 0 } }
        .sortedBy { it.name.lowercase() }

    /** Writes the catalogue and returns the file, ready to share. */
    suspend fun build(context: Context, designs: List<Design>, options: ShareOptions): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        try {
            var pageNo = 1
            doc.page(pageNo++) { coverPage(it, designs.size, options.prices) }
            designs.chunked(PER_PAGE).forEach { chunk ->
                doc.page(pageNo++) { canvas ->
                    chunk.forEachIndexed { i, design -> cell(context, canvas, i, design, options) }
                }
            }
            DesignShare.shareDir(context).resolve("catalogue.pdf").also { out ->
                out.outputStream().use { doc.writeTo(it) }
            }
        } finally {
            doc.close()
        }
    }
    // #endregion

    // #region Helper utilities
    private inline fun PdfDocument.page(number: Int, draw: (Canvas) -> Unit) {
        val page = startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, number).create())
        draw(page.canvas)
        finishPage(page)
    }

    private fun coverPage(c: Canvas, count: Int, withPrices: Boolean) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1F.toInt() }
        val meta = Paint(ink).apply {
            textSize = 12f
            color = 0xFF5E5E66.toInt()
            letterSpacing = 0.1f
        }
        c.drawText("CATALOGUE", MARGIN, 330f, meta)
        c.drawText(
            "Collection",
            MARGIN,
            380f,
            Paint(ink).apply {
                textSize = 44f
                typeface = Typeface.DEFAULT_BOLD
            }
        )
        val date = DateFormat.getDateInstance(DateFormat.LONG).format(Date())
        c.drawText("$count designs · $date", MARGIN, 410f, Paint(ink).apply { textSize = 14f })
        if (!withPrices) c.drawText("Prices on request", MARGIN, 432f, Paint(ink).apply { textSize = 14f })
    }

    /** One design in a 2 x 2 grid. Index 0..3, left to right then down. */
    private suspend fun cell(context: Context, c: Canvas, index: Int, d: Design, options: ShareOptions) {
        val cellW = (PAGE_W - 2 * MARGIN - GAP) / 2
        val cellH = (PAGE_H - 2 * MARGIN - GAP) / 2
        val left = MARGIN + (index % 2) * (cellW + GAP)
        val top = MARGIN + (index / 2) * (cellH + GAP)
        val photoH = cellH - 96f
        val photoRect = RectF(left, top, left + cellW, top + photoH)

        // Android's PDF writer stores pictures uncompressed, so the photo is cut to exactly
        // what shows and sized at 1.5 px per point - sharp on a phone screen, and a 25-design
        // catalogue stays a WhatsApp-friendly few MB instead of tens.
        val photo = DesignShare.coverFile(context, d)?.let { DesignShare.decode(it, (cellW * 3).toInt()) }
        if (photo != null) {
            val scale = maxOf(photoRect.width() / photo.width, photoRect.height() / photo.height)
            val sw = (photoRect.width() / scale).toInt().coerceAtMost(photo.width)
            val sh = (photoRect.height() / scale).toInt().coerceAtMost(photo.height)
            val sx = (photo.width - sw) / 2
            // Biased towards the top: catalogue shots are portraits, and a centred crop cuts
            // the model's face off while keeping floor.
            val sy = ((photo.height - sh) * 0.15f).toInt()
            val cropped = android.graphics.Bitmap.createBitmap(photo, sx, sy, sw, sh)
            val visible = android.graphics.Bitmap.createScaledBitmap(
                cropped,
                (photoRect.width() * 1.5f).toInt(),
                (photoRect.height() * 1.5f).toInt(),
                true
            )
            if (cropped !== photo && cropped !== visible) cropped.recycle()
            if (photo !== visible) photo.recycle()
            c.drawBitmap(visible, null, photoRect, Paint(Paint.FILTER_BITMAP_FLAG))
            visible.recycle()
        } else {
            c.drawRect(photoRect, Paint().apply { color = 0xFFEDE7F0.toInt() })
        }

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1F.toInt() }
        val name = Paint(ink).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
        }
        val meta = Paint(ink).apply {
            textSize = 9f
            color = 0xFF5E5E66.toInt()
            letterSpacing = 0.1f
        }
        val body = Paint(ink).apply { textSize = 11f }
        var y = top + photoH + 22f
        c.drawText(DesignShare.ellipsize(d.name, name, cellW), left, y, name)
        y += 16f
        c.drawText(d.category.uppercase(), left, y, meta)
        y += 20f
        c.drawText(DesignShare.ellipsize(DesignShare.sizesInStock(d, options.stockCounts), body, cellW), left, y, body)
        if (options.prices) {
            DesignShare.priceRange(d)?.let {
                y += 18f
                c.drawText(it, left, y, Paint(body).apply { typeface = Typeface.DEFAULT_BOLD })
            }
        }
    }
    // #endregion
}
