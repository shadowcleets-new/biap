/**
 * @file BinDocs.kt
 * @description The bin's company records. Each entry is its own new record, so an older app
 *   (which never writes a record it only reads) cannot damage one.
 *
 *   catalogue/bin-{id}     designs, orders, photos, sizes, attributes   everyone
 *   workshop/bin-{id}      karigars, activities                         workshop roles
 *   designPrices/bin-{id}  the price of a removed size                  price roles
 *   catalogue/bin-since    when the bin started
 *
 *   Never a price, karigar name or activity name in a catalogue record: Staff and Viewers read it.
 */
package com.sc.biap.data.company

import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.DesignPhoto
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

object BinDocs {
    const val SINCE = "catalogue/bin-since"
    const val SERVER_AT = "serverAt"

    private val WORKSHOP_TYPES = setOf(BinType.KARIGAR, BinType.ACTIVITY)

    fun path(e: BinEntry) = if (e.type in WORKSHOP_TYPES) "workshop/${e.id}" else "catalogue/${e.id}"

    fun isEntryPath(path: String) = (path.startsWith("catalogue/bin-") && path != SINCE) || path.startsWith("workshop/bin-")

    /** A purged entry carries no details, except a photo's key. */
    private fun isStripped(type: String, purgedAt: Long) = purgedAt > 0L && !Bin.keepsPayload(type)

    fun toDocs(entries: List<BinEntry>, caps: Caps): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        for (e in entries) {
            if (e.type in WORKSHOP_TYPES && !caps.seeWorkshop) continue
            val fields = LinkedHashMap<String, JsonElement>()
            fields["type"] = JsonPrimitive(e.type)
            fields["itemId"] = JsonPrimitive(e.itemId)
            fields["parentId"] = JsonPrimitive(e.parentId)
            fields["binnedAt"] = JsonPrimitive(e.binnedAt)
            fields["lastBinnedAt"] = JsonPrimitive(e.lastBinnedAt)
            fields["restoredAt"] = JsonPrimitive(e.restoredAt)
            fields["purgedAt"] = JsonPrimitive(e.purgedAt)
            fields[SERVER_AT] = JsonPrimitive(e.serverAt)
            fields["updatedAt"] = JsonPrimitive(e.updatedAt)
            val payload = Bin.payloadOf(e)
            when (if (isStripped(e.type, e.purgedAt)) "" else e.type) {
                // The file path is this phone's own.
                BinType.PHOTO -> fields["payload"] = JsonObject(payload - "localPath")

                BinType.SIZE -> {
                    fields["payload"] = JsonObject(payload - "price")
                    val price = Bin.number(payload, "price")
                    if (caps.seePrices && price > 0L) {
                        out["designPrices/${e.id}"] = JsonObject(mapOf("price" to JsonPrimitive(price), "updatedAt" to JsonPrimitive(e.updatedAt)))
                    }
                }

                BinType.ATTRIBUTE, BinType.ACTIVITY -> fields["payload"] = payload

                // Designs, orders and karigars keep their details in their own records.
                else -> Unit
            }
            out[path(e)] = JsonObject(fields)
        }
        return out
    }

    /** Entries in the company, with what only this phone knows about them taken from [local]. */
    fun fromDocs(docs: Map<String, JsonObject>, local: List<BinEntry>, caps: Caps): LinkedHashMap<String, BinEntry> {
        val mine = local.associateBy { it.id }
        val out = LinkedHashMap<String, BinEntry>()
        for ((path, doc) in docs) {
            if (!isEntryPath(path) || (path.startsWith("workshop/") && !caps.seeWorkshop)) continue
            val id = path.substringAfter('/')
            val type = text(doc["type"]) ?: continue
            val before = mine[id]
            var payload = doc["payload"] as? JsonObject
            if (type == BinType.PHOTO && payload != null) {
                val file = before?.let { Bin.text(Bin.payloadOf(it), "localPath") }
                if (file != null) payload = JsonObject(payload + ("localPath" to JsonPrimitive(file)))
            }
            if (type == BinType.SIZE && payload != null) {
                val price = if (caps.seePrices) {
                    long(docs["designPrices/$id"]?.get("price")).takeIf { it > 0L }
                        ?: long(
                            (docs["designPrices/${text(doc["parentId"])}"]?.get("prices") as? JsonObject)?.get(Bin.text(payload!!, "size").orEmpty())
                        ).takeIf { it > 0L }
                        ?: before?.let { Bin.number(Bin.payloadOf(it), "price") } ?: 0L
                } else {
                    0L
                }
                payload = JsonObject(payload + ("price" to JsonPrimitive(price)))
            }
            out[id] = BinEntry(
                id = id,
                type = type,
                itemId = text(doc["itemId"]).orEmpty(),
                parentId = text(doc["parentId"]).orEmpty(),
                payload = if (isStripped(type, long(doc["purgedAt"]))) "" else payload?.toString() ?: before?.payload.orEmpty(),
                binnedAt = long(doc["binnedAt"]),
                lastBinnedAt = long(doc["lastBinnedAt"]),
                restoredAt = long(doc["restoredAt"]),
                purgedAt = long(doc["purgedAt"]),
                serverAt = long(doc[SERVER_AT]),
                updatedAt = long(doc["updatedAt"])
            )
        }
        return out
    }

    /** When the bin started. Unknown means nothing counts as removed since. */
    fun since(docs: Map<String, JsonObject>): Long = long(docs[SINCE]?.get("at")).takeIf { it > 0L } ?: Long.MAX_VALUE

    /**
     * Photos and sizes an older app took off a design. It leaves no tombstone, so the only
     * sign is that the company's record lost one since this phone last agreed it.
     */
    fun removalsSeen(
        base: Map<String, JsonObject>,
        company: Map<String, JsonObject>,
        local: List<BinEntry>,
        caps: Caps
    ): List<BinEntry> {
        val known = local.associateBy { it.id } + fromDocs(company, local, caps)
        val out = mutableListOf<BinEntry>()
        for ((path, now) in company) {
            if (!path.startsWith("designs/")) continue
            val before = base[path] ?: continue
            if (before == now || !now.containsKey("name")) continue
            val designId = path.removePrefix("designs/")
            val design = known[Bin.itemEntryId(designId)]
            val at = long(now["updatedAt"])
            if (design?.isBinned == true || design?.isPurged == true || long(now["deletedAt"]) > at) continue

            fun add(type: String, key: String, payload: JsonObject) {
                var id = Bin.partEntryId(designId, type, key)
                // The part was still on the design saved after the earlier removal: a second one.
                val first = known[id]
                if (type != BinType.PHOTO && first?.isBinned == true && long(before["updatedAt"]) > first.binnedAt) id = Bin.laterEntryId(id, at)
                val previous = known[id]
                // Already listed, or restored since this version of the design was saved.
                if (previous != null && (previous.isBinned || previous.purgedAt >= at || previous.restoredAt >= at)) return
                out += Bin.moveIn(previous, id, type, key, at, designId, payload.toString())
            }
            val sizes = strings(now["sizes"]).toSet()
            for (size in strings(before["sizes"]).filterNot { it in sizes }) {
                val stock = long((before["stock"] as? JsonObject)?.get(size))
                val price = long((base["designPrices/$designId"]?.get("prices") as? JsonObject)?.get(size))
                add(BinType.SIZE, size, Bin.sizePayload(size, stock.toInt(), price))
            }
            val photos = refs(now).toSet()
            refs(before).forEachIndexed { position, ref ->
                if (ref !in photos) add(BinType.PHOTO, ref, Bin.photoPayload(DesignPhoto(ref = ref), position))
            }
        }
        return out
    }

    private fun refs(design: JsonObject): List<String> = listOfNotNull(text(design["imageRef"])) +
        (design["extraImages"] as? JsonArray).orEmpty().mapNotNull { text((it as? JsonObject)?.get("ref")) }

    private fun strings(e: JsonElement?): List<String> = (e as? JsonArray).orEmpty().mapNotNull { text(it) }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull

    private fun long(e: JsonElement?): Long = (e as? JsonPrimitive)?.longOrNull ?: 0L
}
