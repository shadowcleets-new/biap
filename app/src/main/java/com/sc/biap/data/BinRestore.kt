/**
 * @file BinRestore.kt
 * @description When something in the bin may come back, and why not. Pure, so the phone's own
 * restore and the company transaction follow the same rules.
 */
package com.sc.biap.data

import com.sc.biap.util.SizeUtils

/** A design as far as restoring into it goes: whether it is binned, and its sizes' stock. */
data class StockedDesign(val name: String, val binned: Boolean, val stock: Map<String, Int>)

object BinRestore {
    const val GONE = "That is no longer in the bin"
    const val DESIGN_FIRST = "Restore the design first"
    const val DESIGN_GONE = "That design no longer exists"

    /**
     * Why a cancelled order cannot come back, or null. [designs] holds every design its lines
     * name; a missing or null one has been deleted.
     */
    fun orderRefusal(lines: List<OrderLine>, designs: Map<String, StockedDesign?>): String? {
        for ((key, pieces) in lines.groupBy { it.designId to it.size }.mapValues { (_, l) -> l.sumOf { it.quantity } }) {
            val (designId, size) = key
            val design = designs[designId] ?: return "A design on this order no longer exists"
            val name = design.name
            if (design.binned) return "$name is in the bin. Restore the design first."
            val left = design.stock[size] ?: return "$name no longer has size ${SizeUtils.label(size)}"
            if (left < pieces) return "$name has $left left in size ${SizeUtils.label(size)}, and the order needs $pieces"
        }
        return null
    }

    /**
     * A purge on another phone beats a restore still waiting to be sent, and it cannot be
     * undone. So once the company holds an entry ([BinEntry.serverAt] is set) these come back
     * only online. Orders and sizes are server transactions already.
     */
    fun needsServer(entry: BinEntry): Boolean = entry.serverAt > 0L && entry.type in PURGE_DESTROYS

    private val PURGE_DESTROYS = setOf(BinType.DESIGN, BinType.PHOTO, BinType.KARIGAR, BinType.ACTIVITY)

    fun sizeAddedAgain(size: String) = "Size ${SizeUtils.label(size)} was added again, so this one stays in the bin"

    /** The design with a removed photo back in its old place, or last. */
    fun withPhoto(design: Design, entry: BinEntry, now: Long): Design {
        val payload = Bin.payloadOf(entry)
        val photo = DesignPhoto(Bin.text(payload, "localPath"), Bin.text(payload, "ref"), Bin.text(payload, "uploadedBy"))
        val photos = design.photos.toMutableList()
        if (photos.none { Bin.photoKey(it) == Bin.photoKey(photo) }) {
            photos.add(Bin.number(payload, "position").toInt().coerceIn(0, photos.size), photo)
        }
        return design.withPhotos(photos, now).copy(updatedAt = now)
    }

    /** Why a removed photo cannot go back on [design], or null. */
    fun photoRefusal(design: Design, entry: BinEntry): String? {
        val key = entry.itemId
        val full = design.photos.size >= Design.MAX_PHOTOS && design.photos.none { Bin.photoKey(it) == key }
        return if (full) "This design already has ${Design.MAX_PHOTOS} photos. Remove one first." else null
    }
}
