/**
 * @file DesignShare.kt
 * @description Turning designs into things that leave the app: a picture card for WhatsApp,
 *   and the shared plumbing (photo lookup, stock text, share sheet) the catalogue PDF and
 *   label sheets also use.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. PURE TEXT RULES
 * 3. PHOTO + CARD RENDERING
 * 4. SHARE SHEET
 */
package com.sc.biap.util

// #region Imports
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.FileProvider
import com.sc.biap.data.Design
import com.sc.biap.ui.main.rupees
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
// #endregion

/** What a buyer is shown. Stock counts are internal by default; sizes still show. */
data class ShareOptions(val prices: Boolean = true, val stockCounts: Boolean = false)

object DesignShare {

    // #region Pure text rules
    /** "L 8 · XL 6 · 3XL 4" - only sizes with stock, smallest first. Empty when nothing is in stock. */
    fun sizesInStock(design: Design, withCounts: Boolean = true): String = design.sizeInventories
        .filter { it.stock > 0 }
        .sortedBy { SizeUtils.getSizeSortWeight(it.size) }
        .joinToString(" · ") { if (withCounts) "${com.sc.biap.util.SizeUtils.label(it.size)} ${it.stock}" else com.sc.biap.util.SizeUtils.label(it.size) }

    /** "₹1,150" or "₹1,150 – ₹1,275", over sizes in stock; null when none is priced. */
    fun priceRange(design: Design): String? {
        val prices = design.sizeInventories.filter { it.stock > 0 && it.price > 0 }.map { it.price }
        if (prices.isEmpty()) return null
        val lo = prices.min()
        val hi = prices.max()
        return if (lo == hi) rupees(lo) else "${rupees(lo)} – ${rupees(hi)}"
    }

    /** The message that travels with the card, so it still reads if the image is not opened. */
    fun caption(design: Design, options: ShareOptions): String = buildList {
        add(design.name)
        sizesInStock(design, options.stockCounts).ifBlank { "Currently out of stock" }.let { add("Sizes: $it") }
        if (options.prices) priceRange(design)?.let { add("Price: $it") }
    }.joinToString("\n")
    // #endregion

    // #region Photo + card rendering

    /** The cover photo as a local file, fetching it from Drive once if needed. */
    suspend fun coverFile(context: Context, design: Design): File? = FileUtils.resolveExistingImageFile(context, design.imagePath)
        ?: design.imageRef?.takeIf { it.isNotBlank() }?.let { DriveImageStore.ensureLocal(context, it) }

    /** Decoded no wider than [maxWidth], upright (camera EXIF rotation applied on API 28+). */
    fun decode(file: File, maxWidth: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val scale = (maxWidth.toFloat() / info.size.width).coerceAtMost(1f)
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()

    /** 1080 × 1350 (WhatsApp's 4:5): photo on top, name, sizes and optional price below. */
    fun renderCard(design: Design, photo: Bitmap?, options: ShareOptions): Bitmap {
        val w = 1080
        val h = 1350
        val photoH = 960
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        if (photo != null) {
            // Centre-crop to fill the photo area.
            val scale = maxOf(w.toFloat() / photo.width, photoH.toFloat() / photo.height)
            val sw = (w / scale).toInt()
            val sh = (photoH / scale).toInt()
            val sx = (photo.width - sw) / 2
            // Biased towards the top: catalogue shots are portraits, and a centred crop cuts
            // the model's face off while keeping floor.
            val sy = ((photo.height - sh) * 0.15f).toInt()
            c.drawBitmap(photo, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, photoH), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            c.drawRect(0f, 0f, w.toFloat(), photoH.toFloat(), Paint().apply { color = 0xFFEDE7F0.toInt() })
        }

        val pad = 64f
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1F.toInt() }
        val title = Paint(ink).apply {
            textSize = 60f
            typeface = Typeface.DEFAULT_BOLD
        }
        val meta = Paint(ink).apply {
            textSize = 34f
            color = 0xFF5E5E66.toInt()
            letterSpacing = 0.08f
        }
        val body = Paint(ink).apply { textSize = 42f }

        var y = photoH + 96f
        c.drawText(ellipsize(design.name, title, w - 2 * pad), pad, y, title)
        y += 56f
        c.drawText(design.category.uppercase(), pad, y, meta)
        y += 104f
        c.drawText(if (options.stockCounts) "IN STOCK" else "AVAILABLE SIZES", pad, y, meta)
        y += 64f
        c.drawText(ellipsize(sizesInStock(design, options.stockCounts).ifBlank { "Currently out of stock" }, body, w - 2 * pad), pad, y, body)
        if (options.prices) {
            priceRange(design)?.let { price ->
                val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1B1F.toInt() }
                val text = Paint(body).apply {
                    color = Color.WHITE
                    typeface = Typeface.DEFAULT_BOLD
                }
                val tw = text.measureText(price)
                val top = photoH - 120f
                c.drawRoundRect(RectF(pad - 8, top, pad + tw + 56, top + 84), 42f, 42f, pill)
                c.drawText(price, pad + 24, top + 58, text)
            }
        }
        return bmp
    }

    internal fun ellipsize(text: String, paint: Paint, max: Float): String {
        if (paint.measureText(text) <= max) return text
        var end = text.length
        while (end > 0 && paint.measureText(text, 0, end) + paint.measureText("…") > max) end--
        return text.substring(0, end) + "…"
    }

    /** Writes the card for [design] and returns the file, ready to share. */
    suspend fun cardFile(context: Context, design: Design, options: ShareOptions): File = withContext(Dispatchers.IO) {
        val photo = coverFile(context, design)?.let { decode(it, 1080) }
        val card = renderCard(design, photo, options)
        shareDir(context).resolve("design-card.png").also { out ->
            out.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    // #endregion

    // #region Share sheet

    /** A clean folder that only ever holds what is being shared right now. */
    fun shareDir(context: Context): File = context.cacheDir.resolve("share").apply {
        deleteRecursively()
        mkdirs()
    }

    /** Opens Android's share sheet (WhatsApp, Gmail, Drive...) for [file]. */
    fun share(context: Context, file: File, mime: String, text: String? = null, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    // #endregion
}
