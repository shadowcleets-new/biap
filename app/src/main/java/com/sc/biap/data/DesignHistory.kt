package com.sc.biap.data

import androidx.compose.runtime.Immutable
import com.sc.biap.ui.main.rupees
import com.sc.biap.util.SizeUtils
import kotlinx.serialization.Serializable

/**
 * One saved change to a design: when, who, and what - in words, already written out, so an
 * older entry still reads correctly after the design has changed again.
 *
 * Covers what the owner edits (name, category, sizes, prices, stock typed in edit mode,
 * attributes, karigars, photos) plus archive and restore. Stock moved by orders and batches
 * is not repeated here: the batch ledger and the orders are that record already.
 */
@Serializable
@Immutable
data class DesignChange(
    val id: String,
    val designId: String,
    val at: Long,
    val by: String? = null,
    /** One line per change, newline-separated. */
    val summary: String
)

object DesignHistory {

    /** Keep the most recent entries per design; older ones are dropped at merge. */
    const val MAX_PER_DESIGN = 100

    /** What changed between [old] and [new], one readable line each. Empty when nothing did. */
    fun describe(old: Design?, new: Design): List<String> {
        if (old == null) return listOf("Created")
        val lines = mutableListOf<String>()
        if (old.name != new.name) lines += "Name: ${old.name} → ${new.name}"
        if (old.category != new.category) lines += "Category: ${old.category.ifBlank { "—" }} → ${new.category.ifBlank { "—" }}"

        val before = old.sizeInventories.associateBy { it.size }
        val after = new.sizeInventories.associateBy { it.size }
        SizeUtils.sortSizes(after.keys - before.keys).forEach { lines += "Size added: $it" }
        SizeUtils.sortSizes(before.keys - after.keys).forEach { lines += "Size removed: $it" }
        SizeUtils.sortSizes(before.keys intersect after.keys).forEach { size ->
            val a = before.getValue(size)
            val b = after.getValue(size)
            if (a.price != b.price) lines += "Price $size: ${price(a.price)} → ${price(b.price)}"
            if (a.stock != b.stock) lines += "Stock $size: ${a.stock} → ${b.stock}"
        }

        (old.customFields.keys + new.customFields.keys).sorted().forEach { key ->
            val a = old.customFields[key].orEmpty()
            val b = new.customFields[key].orEmpty()
            if (a != b) lines += "$key: ${a.ifBlank { "—" }} → ${b.ifBlank { "—" }}"
        }

        (new.karigars - old.karigars.toSet()).forEach { lines += "Karigar added: $it" }
        (old.karigars - new.karigars.toSet()).forEach { lines += "Karigar removed: $it" }

        // Compared by local file: an upload finishing only fills in the storage key, and does
        // not come through a design save anyway.
        if (old.photos.size != new.photos.size) {
            lines += "Photos: ${old.photos.size} → ${new.photos.size}"
        } else if (old.photos.map { it.localPath } != new.photos.map { it.localPath }) {
            lines += "Photos changed"
        }

        if (old.isArchived != new.isArchived) lines += if (new.isArchived) "Archived" else "Restored"
        return lines
    }

    private fun price(paise: Long) = if (paise <= 0L) "no price" else rupees(paise)

    /** Union by id, newest first, at most [MAX_PER_DESIGN] per design, none for deleted designs. */
    fun merge(local: List<DesignChange>, remote: List<DesignChange>, deletedDesigns: Map<String, Long>): List<DesignChange> = (local + remote).distinctBy { it.id }
        // Same rule as batches: dropped with a deleted design, unless written after it.
        .filter { change -> (deletedDesigns[change.designId] ?: -1L) < change.at }
        .groupBy { it.designId }
        .flatMap { (_, changes) -> changes.sortedByDescending { it.at }.take(MAX_PER_DESIGN) }
}
