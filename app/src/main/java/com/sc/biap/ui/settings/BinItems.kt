/**
 * @file BinItems.kt
 * @description What the Bin screen lists: each thing in the bin in words. Pure, so it can be
 * tested. An order's value is only there when asked for, for roles that may see prices.
 */
package com.sc.biap.ui.settings

import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.DiscardedData
import com.sc.biap.data.Order
import com.sc.biap.ui.main.rupees
import com.sc.biap.util.SizeUtils
import com.sc.biap.util.dateText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/** The filter chips. */
enum class BinKind(val label: String) { DESIGNS("Designs"), ORDERS("Orders"), WORKSHOP("Workshop"), PARTS("Parts"), OFFLINE("Offline data") }

/** Not a synced entry: discarded offline data stays on this phone, listed like the rest. */
const val OFFLINE_TYPE = "offline"

fun offlineItem(file: DiscardedData.Item) = BinItem(
    BinEntry(file.file, OFFLINE_TYPE, file.file, binnedAt = file.at, serverAt = file.at),
    BinKind.OFFLINE,
    "Offline data discarded on ${dateText(file.at)}",
    if (file.designs == 1) "1 design" else "${file.designs} designs"
)

/** What emptying the bin destroys besides whole designs and records, in words. */
fun partLosses(items: List<BinItem>, data: BusinessIntelligenceData): String {
    val designs = (data.designs + data.binned).associateBy { it.id }
    // A size added again keeps its count; two removals of one size share the company's count.
    val pieces = items.filter { it.entry.type == BinType.SIZE }
        .filter { item -> designs[item.entry.parentId]?.sizeInventories?.none { it.size == item.entry.itemId } != false }
        .sortedByDescending { it.entry.binnedAt }
        .distinctBy { it.entry.parentId to it.entry.itemId }
        .sumOf { Bin.number(Bin.payloadOf(it.entry), "stock").toInt() }
    val photos = items.count { it.entry.type == BinType.PHOTO }
    return buildString {
        if (pieces > 0) append(" Removed sizes lose ${piecesText(pieces)} of stock.")
        if (photos > 0) append(if (photos == 1) " 1 removed photo is deleted." else " $photos removed photos are deleted.")
    }
}

private const val NAMED = 3

/** The first few by name, then a count: "A, B, C and 4 more". */
fun namesText(names: List<String>): String = when {
    names.size > NAMED -> names.take(NAMED).joinToString(", ") + " and ${names.size - NAMED} more"
    names.size > 1 -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    else -> names.joinToString("")
}

/** What emptying the bin deletes, by name, before what goes with it. */
fun emptyBinText(items: List<BinItem>): String = (if (items.size == 1) "1 item is" else "${items.size} items are") + " deleted forever: ${namesText(items.map { it.title })}."

data class BinItem(
    val entry: BinEntry,
    val kind: BinKind,
    val title: String,
    val detail: String,
    /** Set for a binned design, which is shown with the shared design row. */
    val design: Design? = null
)

private val json = Json { ignoreUnknownKeys = true }

fun piecesText(pieces: Int): String = if (pieces == 1) "1 piece" else "$pieces pieces"

/**
 * Newest removal first. Parts of a design that is gone for good are left out.
 * [prices] adds an order's value, only for a role that may see prices.
 */
fun binItems(data: BusinessIntelligenceData, prices: Boolean = false): List<BinItem> {
    val binned = data.binned.associateBy { it.id }
    val designs = data.designs.associateBy { it.id } + binned

    fun item(e: BinEntry): BinItem? {
        val payload = Bin.payloadOf(e)

        fun part(title: (String) -> String, detail: String): BinItem? {
            val design = designs[e.parentId] ?: return null
            val note = listOfNotNull(detail.ifEmpty { null }, "Restore the design first".takeIf { e.parentId in binned })
            return BinItem(e, BinKind.PARTS, title(design.name), note.joinToString(" · "))
        }
        return when (e.type) {
            BinType.DESIGN -> binned[e.itemId]?.let { d ->
                val detail = listOfNotNull(piecesText(d.sizeInventories.sumOf { it.stock }), "Archived".takeIf { d.isArchived })
                BinItem(e, BinKind.DESIGNS, d.name, detail.joinToString(" · "), d)
            }

            BinType.ORDER -> runCatching { json.decodeFromString(Order.serializer(), e.payload) }.getOrNull().let { order ->
                val names = order?.lines?.mapNotNull { designs[it.designId]?.name }?.distinct().orEmpty()
                BinItem(
                    e,
                    BinKind.ORDERS,
                    order?.let { "Order of ${dateText(it.createdAt)}" } ?: "Cancelled order",
                    listOfNotNull(
                        order?.let { piecesText(it.pieces) },
                        order?.total?.takeIf { prices && it > 0 }?.let(::rupees),
                        namesText(names).ifEmpty { null }
                    ).joinToString(" · ")
                )
            }

            BinType.KARIGAR -> BinItem(e, BinKind.WORKSHOP, Bin.text(payload, "name") ?: "Karigar", "Karigar")

            BinType.ACTIVITY -> {
                val did = (payload["karigarIds"] as? JsonArray)?.size ?: 0
                BinItem(e, BinKind.WORKSHOP, e.itemId, if (did == 1) "Activity · 1 karigar" else "Activity · $did karigars")
            }

            BinType.PHOTO -> part({ "Photo of $it" }, "")

            BinType.SIZE -> part({ "Size ${SizeUtils.label(e.itemId)} of $it" }, piecesText(Bin.number(payload, "stock").toInt()))

            BinType.ATTRIBUTE -> part({ "${e.itemId} of $it" }, Bin.text(payload, "value").orEmpty())

            BinType.HOUSE_SIZE -> BinItem(e, BinKind.PARTS, "Size ${SizeUtils.label(e.itemId)}", "From the sizes list")

            // A type written by a newer build: nothing here can restore it.
            else -> null
        }
    }
    return data.bin.filter { it.isBinned }.mapNotNull(::item).sortedByDescending { it.entry.binnedAt }
}
