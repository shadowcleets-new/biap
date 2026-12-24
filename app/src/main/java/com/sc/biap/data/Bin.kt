/**
 * @file Bin.kt
 * @description The bin's records and the pure rules around them: what goes in, what "binned"
 *   means, restoring, and merging two copies. One entry per removal, under an id both phones
 *   can work out for themselves, so the same removal is never listed twice.
 *
 * [TABLE OF CONTENTS]
 * 1. MODEL
 * 2. IDS
 * 3. MOVING IN AND OUT
 * 4. PARTS OF A DESIGN
 * 5. MERGING TWO COPIES
 * 6. THE 30 DAYS
 */
package com.sc.biap.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

// #region 1. Model

/** Strings, not an enum: a type written by a newer build must not break this one. */
object BinType {
    const val DESIGN = "design"
    const val ORDER = "order"
    const val KARIGAR = "karigar"
    const val ACTIVITY = "activity"
    const val PHOTO = "photo"
    const val SIZE = "size"
    const val ATTRIBUTE = "attribute"
    const val HOUSE_SIZE = "houseSize"

    /** What this build knows how to strip, and so may delete forever. */
    val ALL = setOf(DESIGN, ORDER, KARIGAR, ACTIVITY, PHOTO, SIZE, ATTRIBUTE, HOUSE_SIZE)
}

@Serializable
@Immutable
data class BinEntry(
    val id: String,
    val type: String,
    /** The design, order or karigar id; the activity name; or the removed size, photo or field. */
    val itemId: String,
    /** The design a removed photo, size or attribute belonged to. */
    val parentId: String = "",
    /** JSON of what was removed. Empty for a design, whose row is kept as it is. */
    val payload: String = "",
    /** When it was moved in, or 0 once restored. */
    val binnedAt: Long = 0L,
    val lastBinnedAt: Long = 0L,
    val restoredAt: Long = 0L,
    val purgedAt: Long = 0L,
    /** The server's time when the company first saw it, for the 30 days. */
    val serverAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val isPurged: Boolean get() = purgedAt > 0L
    val isBinned: Boolean get() = binnedAt > 0L && purgedAt == 0L
}

// #endregion

object Bin {
    // #region 2. Ids

    /** Designs, orders and karigars: their own ids are already unique. */
    fun itemEntryId(itemId: String) = "bin-$itemId"

    fun activityEntryId(name: String) = "bin-activity-${clean(name)}"

    fun houseSizeEntryId(size: String) = "bin-size-${clean(size)}"

    fun partEntryId(designId: String, type: String, key: String) = "bin-$designId-$type-${clean(key)}"

    /**
     * A size or value removed again while an earlier removal is still binned gets its own
     * entry, or the earlier one would be written over before its 30 days are up. [at] is the
     * saved design's updatedAt, so every phone works out the same id.
     */
    fun laterEntryId(id: String, at: Long) = "$id~$at"

    // A company record id may not contain "/".
    private fun clean(key: String) = key.replace('/', '_')

    // #endregion

    // #region 3. Moving in and out

    /** A fresh stay in the bin. [previous] is this item's earlier entry, if it has been here. */
    fun moveIn(
        previous: BinEntry?,
        id: String,
        type: String,
        itemId: String,
        now: Long,
        parentId: String = "",
        payload: String = ""
    ) = BinEntry(
        id = id,
        type = type,
        itemId = itemId,
        parentId = parentId,
        payload = payload,
        binnedAt = now,
        lastBinnedAt = now,
        restoredAt = previous?.restoredAt ?: 0L,
        updatedAt = now
    )

    fun restore(entry: BinEntry, now: Long) = entry.copy(binnedAt = 0L, restoredAt = now, updatedAt = now)

    /** Live designs and binned ones. A purged design is in neither. */
    fun split(all: List<Design>, bin: List<BinEntry>): Pair<List<Design>, List<Design>> {
        val entries = bin.filter { it.type == BinType.DESIGN }.associateBy { it.itemId }
        val live = all.filter { entries[it.id].let { e -> e == null || (!e.isBinned && !e.isPurged) } }
        return live to all.filter { entries[it.id]?.isBinned == true }
    }

    // #endregion

    // #region 4. Parts of a design

    /** What saving [after] over [before] takes off the design: photos, sizes and attribute values. */
    fun removedParts(before: Design, after: Design, now: Long, existing: Map<String, BinEntry> = emptyMap()): List<BinEntry> {
        fun part(type: String, key: String, itemId: String, payload: JsonObject): BinEntry {
            var id = partEntryId(before.id, type, key)
            val earlier = existing[id]
            if (type != BinType.PHOTO && earlier?.isBinned == true && earlier.payload != payload.toString()) id = laterEntryId(id, now)
            return moveIn(existing[id], id, type, itemId, now, before.id, payload.toString())
        }
        val out = mutableListOf<BinEntry>()

        before.photos.forEachIndexed { position, photo ->
            val kept = after.photos.any {
                (photo.ref != null && it.ref == photo.ref) || (photo.localPath != null && it.localPath == photo.localPath)
            }
            if (!kept) {
                val key = photoKey(photo)
                out += part(BinType.PHOTO, key, key, photoPayload(photo, position))
            }
        }
        val sizes = after.sizeInventories.map { it.size }.toSet()
        before.sizeInventories.filter { it.size !in sizes }.forEach {
            out += part(BinType.SIZE, it.size, it.size, sizePayload(it.size, it.stock, it.price))
        }
        before.customFields.forEach { (field, value) ->
            if (value.isNotBlank() && after.customFields[field].isNullOrBlank()) {
                out += part(BinType.ATTRIBUTE, field, field, JsonObject(mapOf("field" to JsonPrimitive(field), "value" to JsonPrimitive(value))))
            }
        }
        return out
    }

    /** What names a photo on every phone: its storage key, or the file's name before upload. */
    fun photoKey(photo: DesignPhoto): String = photo.ref?.takeIf { it.isNotBlank() } ?: photo.localPath.orEmpty().substringAfterLast('/').substringAfterLast('\\')

    fun photoPayload(photo: DesignPhoto, position: Int) = JsonObject(
        buildMap {
            photo.localPath?.let { put("localPath", JsonPrimitive(it)) }
            photo.ref?.let { put("ref", JsonPrimitive(it)) }
            photo.uploadedBy?.let { put("uploadedBy", JsonPrimitive(it)) }
            put("position", JsonPrimitive(position))
        }
    )

    fun sizePayload(size: String, stock: Int, price: Long) = JsonObject(
        mapOf("size" to JsonPrimitive(size), "stock" to JsonPrimitive(stock), "price" to JsonPrimitive(price))
    )

    /** [waiting]: karigars who were in the bin when the activity was restored, and get it when they are. */
    fun activityPayload(name: String, karigarIds: List<String>, waiting: List<String> = emptyList()) = JsonObject(
        buildMap {
            put("name", JsonPrimitive(name))
            put("karigarIds", JsonArray(karigarIds.map(::JsonPrimitive)))
            if (waiting.isNotEmpty()) put("waiting", JsonArray(waiting.map(::JsonPrimitive)))
        }
    )

    fun ids(payload: JsonObject, key: String): List<String> = (payload[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** Who an earlier removal of an activity still owes it to, so removing it again loses nobody. */
    fun activityOwed(earlier: BinEntry?): List<String> {
        if (earlier == null || earlier.isPurged) return emptyList()
        val payload = payloadOf(earlier)
        return (if (earlier.isBinned) ids(payload, "karigarIds") else emptyList()) + ids(payload, "waiting")
    }

    fun payloadOf(entry: BinEntry): JsonObject = runCatching { Json.parseToJsonElement(entry.payload) as JsonObject }.getOrDefault(JsonObject(emptyMap()))

    fun text(payload: JsonObject, key: String): String? = (payload[key] as? JsonPrimitive)?.contentOrNull

    fun number(payload: JsonObject, key: String): Long = (payload[key] as? JsonPrimitive)?.longOrNull ?: 0L

    /** Storage keys and file paths of the photos the bin is still holding for [entries]. */
    fun photoRefs(entries: List<BinEntry>): List<String> = heldPhotos(entries).mapNotNull { text(it, "ref") }

    fun photoPaths(entries: List<BinEntry>): List<String> = heldPhotos(entries).mapNotNull { text(it, "localPath") }

    private fun heldPhotos(entries: List<BinEntry>) = entries.filter { it.type == BinType.PHOTO && !it.isPurged }.map(::payloadOf)

    // #endregion

    // #region 5. Merging two copies

    /**
     * Two copies of the bin, entry by entry: the later change wins, a purge is never undone,
     * and the times of earlier stays are kept.
     */
    fun merge(local: List<BinEntry>, other: List<BinEntry>): List<BinEntry> = (local + other).groupBy { it.id }.map { (_, copies) ->
        val winner = copies.maxBy { it.updatedAt }
        // A purge ends that stay, not a later one: an activity's name can be removed again.
        val purgedAt = copies.maxOf { it.purgedAt }.takeIf { it >= winner.binnedAt } ?: 0L
        winner.copy(
            payload = if (purgedAt > 0L && !keepsPayload(winner.type)) {
                ""
            } else {
                winner.payload.ifEmpty { copies.firstOrNull { it.payload.isNotEmpty() }?.payload.orEmpty() }
            },
            lastBinnedAt = copies.maxOf { it.lastBinnedAt },
            restoredAt = copies.maxOf { it.restoredAt },
            purgedAt = purgedAt,
            serverAt = winner.serverAt.takeIf { it > 0L }
                ?: copies.firstOrNull { it.binnedAt == winner.binnedAt && it.serverAt > 0L }?.serverAt ?: 0L
        )
    }

    /** A purged photo keeps its key, so a sweep cut short can still find the file. */
    fun keepsPayload(type: String) = type == BinType.PHOTO

    // #endregion

    // #region 6. The 30 days

    const val KEEP_DAYS = 30
    private const val DAY_MS = 86_400_000L
    const val KEEP_MS = KEEP_DAYS * DAY_MS

    /** For display. The 30 days start when the company first saw the entry, not before. */
    fun daysLeft(serverAt: Long, now: Long): Int = if (serverAt <= 0L) {
        KEEP_DAYS
    } else {
        ((serverAt + KEEP_MS - now + DAY_MS - 1) / DAY_MS).toInt().coerceIn(0, KEEP_DAYS)
    }

    /** Both times are the server's, so a wrong phone clock cannot delete anything early. */
    fun isDue(serverAt: Long, serverNow: Long): Boolean = serverAt > 0L && serverNow - serverAt >= KEEP_MS

    /**
     * Which of the stored [names] belong to the [purged] designs and to nothing else: every
     * version of their own photos and the [theirs] keys they pointed at, less [stillUsed].
     */
    fun photosToDelete(names: Collection<String>, purged: Set<String>, theirs: Set<String>, stillUsed: Set<String>): List<String> = names.filter { name -> name !in stillUsed && (name in theirs || purged.any { name.startsWith("img_${it}_") }) }

    // #endregion
}
