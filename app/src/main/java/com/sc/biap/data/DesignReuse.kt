/**
 * @file DesignReuse.kt
 * @description What happens to an existing design when the one being typed turns out to be it. Pure.
 */
package com.sc.biap.data

import com.sc.biap.util.SizeUtils

/** Which way the typed details are applied to the design that already exists. */
sealed interface ReuseMode {
    /** Add what was typed. [newPrices] are the sizes whose typed price replaces the saved one. */
    data class Update(val newPrices: Set<String> = emptySet()) : ReuseMode

    /** Photos only. [replace] is the photo that makes room on a design that is already full. */
    data class Photo(val makeMain: Boolean = true, val replace: DesignPhoto? = null) : ReuseMode
}

/** A size that already exists and would gain [typed] pieces. */
data class StockSum(val size: String, val have: Int, val typed: Int)

/** A size priced on both sides, differently. */
data class PriceClash(val size: String, val old: Long, val typed: Long)

enum class DesignPlace { IN_STOCK, OUT_OF_STOCK, ARCHIVED, BIN }

object DesignReuse {

    fun place(design: Design, inBin: Boolean = false): DesignPlace = when {
        inBin -> DesignPlace.BIN
        design.isArchived -> DesignPlace.ARCHIVED
        design.sizeInventories.any { it.stock > 0 } -> DesignPlace.IN_STOCK
        else -> DesignPlace.OUT_OF_STOCK
    }

    fun photoRoom(existing: Design): Int = (Design.MAX_PHOTOS - existing.photos.size).coerceAtLeast(0)

    /** How many of [draft]'s photos a photo-only reuse drops: a full design takes one, in place of another. */
    fun photosLeftOut(existing: Design, draft: Design): Int = (draft.photos.size - photoRoom(existing).coerceAtLeast(1)).coerceAtLeast(0)

    fun stockSums(existing: Design, draft: Design): List<StockSum> = draft.sizeInventories.mapNotNull { typed ->
        val saved = existing.size(typed.size) ?: return@mapNotNull null
        if (typed.stock > 0) StockSum(saved.size, saved.stock, typed.stock) else null
    }

    fun priceClashes(existing: Design, draft: Design): List<PriceClash> = draft.sizeInventories.mapNotNull { typed ->
        val saved = existing.size(typed.size) ?: return@mapNotNull null
        if (saved.price > 0L && typed.price > 0L && saved.price != typed.price) PriceClash(saved.size, saved.price, typed.price) else null
    }

    /**
     * [existing] with [draft] applied, or null when [mode] cannot be carried out: no photo to use,
     * or a full design with no (or a vanished) photo to replace. An archived design comes back.
     */
    fun apply(existing: Design, draft: Design, mode: ReuseMode, now: Long): Design? {
        val merged = when (mode) {
            is ReuseMode.Update -> update(existing, draft, mode.newPrices, now)
            is ReuseMode.Photo -> usePhoto(existing, draft.photos, mode, now) ?: return null
        }
        return if (merged.isArchived) merged.copy(archivedAt = 0L, archiveUpdatedAt = now) else merged
    }

    /** Whether updating could change anything besides bringing the design back from the archive. */
    fun hasSomethingToAdd(existing: Design, draft: Design): Boolean {
        val allNew = priceClashes(existing, draft).map { it.size }.toSet()
        return update(existing, draft, allNew, now = existing.updatedAt) != existing
    }

    /** The snackbar after a reuse, from what actually changed. */
    fun notice(before: Design, after: Design): String {
        val parts = mutableListOf(if (before.isArchived && !after.isArchived) "Design restored" else "Design updated")
        val pieces = after.sizeInventories.sumOf { it.stock } - before.sizeInventories.sumOf { it.stock }
        if (pieces > 0) parts += if (pieces == 1) "1 piece added" else "$pieces pieces added"
        val photos = after.photos.size - before.photos.size
        when {
            photos == 1 -> parts += "1 photo added"
            photos > 1 -> parts += "$photos photos added"
            after.photos.map { it.localPath to it.ref } != before.photos.map { it.localPath to it.ref } -> parts += "photo changed"
        }
        return parts.joinToString(" · ")
    }

    /** Nothing saved is lowered or overwritten, except a price the person picked. */
    private fun update(existing: Design, draft: Design, newPrices: Set<String>, now: Long): Design {
        val typed = draft.sizeInventories.associateBy { SizeUtils.stored(it.size) }
        val sizes = existing.sizeInventories.map { saved ->
            val add = typed[SizeUtils.stored(saved.size)] ?: return@map saved
            val takeTyped = add.price > 0L && (saved.price == 0L || saved.size in newPrices)
            saved.copy(
                stock = saved.stock + add.stock.coerceAtLeast(0),
                price = if (takeTyped) add.price else saved.price
            )
        } + draft.sizeInventories.filter { existing.size(it.size) == null }

        val fields = existing.customFields.toMutableMap()
        draft.customFields.forEach { (key, value) ->
            if (value.isNotBlank() && fields[key].isNullOrBlank()) fields[key] = value
        }
        val karigars = existing.karigars + draft.karigars.filterNot { name -> existing.karigars.any { it.equals(name, ignoreCase = true) } }

        val merged = existing.copy(
            category = existing.category.ifBlank { draft.category },
            sizeInventories = sizes,
            customFields = fields,
            karigars = karigars
        )
        // After the saved photos, so the main photo stays; what does not fit is left out.
        return if (draft.photos.isEmpty() || photoRoom(existing) == 0) merged else merged.withPhotos(existing.photos + draft.photos, now)
    }

    private fun usePhoto(existing: Design, added: List<DesignPhoto>, mode: ReuseMode.Photo, now: Long): Design? {
        if (added.isEmpty()) return null
        val saved = existing.photos
        val room = photoRoom(existing)
        val photos = if (room > 0) {
            val fitting = added.take(room)
            if (mode.makeMain) fitting.take(1) + saved + fitting.drop(1) else saved + fitting
        } else {
            val gone = mode.replace ?: return null
            // By file or key, not equality: an upload finishing meanwhile fills the key in.
            val at = saved.indexOfFirst {
                (gone.localPath != null && it.localPath == gone.localPath) || (gone.ref != null && it.ref == gone.ref)
            }
            if (at < 0) return null
            val rest = saved.filterIndexed { i, _ -> i != at }
            val slot = if (mode.makeMain) 0 else at
            rest.take(slot) + added.first() + rest.drop(slot)
        }
        return existing.withPhotos(photos, now)
    }

    private fun Design.size(label: String): SizeInventory? = sizeInventories.firstOrNull { SizeUtils.stored(it.size) == SizeUtils.stored(label) }
}
