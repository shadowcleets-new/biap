/**
 * @file CompanyDocs.kt
 * @description The phone's catalogue <-> the company's records, one record per thing.
 *
 * The split mirrors firestore.rules: whatever a role may not see goes in its own record,
 * because the server allows or refuses whole records.
 *
 *   designs/{id}         name, category, photos, sizes, STOCK, details      everyone
 *   designPrices/{id}    price per size                                     price roles
 *   designWorkshop/{id}  karigars                                           workshop roles
 *   batches/{id}         the run, pieces left                               everyone
 *   batchCosts/{id}      what the run cost                                  price roles
 *   orders/{id}          the pieces                                         everyone
 *   orderPrices/{id}     the amounts                                        price roles
 *   karigars, jobWork, workshop/activities                                  workshop roles
 *   catalogue/fields     the custom detail names                            everyone
 *   settings/sizes, settings/stock                                          everyone reads
 *   history/{change}-{kind}  one entry per kind it reveals                  by kind
 *   catalogue|workshop|designPrices/bin-{id}  what is in the bin, see BinDocs
 *
 * A buyer shop has no workshop: it reads and writes no workshop or batch-cost record at all.
 *
 * Deleting never removes a record: it stamps "deletedAt", exactly as the phone's own
 * tombstones do, so a deletion reaches every phone and nothing comes back from the dead.
 * A design, order or karigar in the bin is its full record plus "deletedAt": an older app
 * hides it, this one shows it in the bin.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. TYPES (Caps, Settings)
 * 3. TO RECORDS
 * 4. FROM RECORDS
 * 5. HELPERS
 */
package com.sc.biap.data.company

// #region 1. Imports
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.Batch
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.DesignChange
import com.sc.biap.data.DesignHistory
import com.sc.biap.data.JobWork
import com.sc.biap.data.Karigar
import com.sc.biap.data.Order
import com.sc.biap.data.SizeInventory
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
// #endregion

// #region 2. Types

/** What the signed-in role may see and change. Mirrors firestore.rules. */
data class Caps(
    val editCatalogue: Boolean,
    val seePrices: Boolean,
    val seeWorkshop: Boolean,
    val manageSettings: Boolean,
    val batchCosts: Boolean = seePrices
)

/** What [role] may do in the main company, or in a buyer [shop], which never has a workshop. */
fun capsFor(role: AccessLevel, shop: Boolean) = Caps(
    editCatalogue = role.canEditCatalogue,
    seePrices = role.canSeePrices,
    seeWorkshop = role.canSeeWorkshop && !shop,
    manageSettings = role.canManageAccess,
    batchCosts = role.canSeePrices && !shop
)

/** Business settings that live on the phone in preferences. */
data class CompanySettings(val sizes: List<String>, val lowAt: Int)

object HistoryKind {
    const val STOCK = "stock"
    const val PRICE = "price"
    const val WORKSHOP = "workshop"

    /** Which kind a history line reveals. */
    fun of(line: String): String = when {
        line.startsWith("Price ") -> PRICE
        line.startsWith("Karigar ") -> WORKSHOP
        else -> STOCK
    }
}
// #endregion

object CompanyDocs {

    /** Fields whose numbers add up rather than overwrite. */
    val COUNTERS = setOf("stock.*", "remaining")

    /** Stamped on every write for the server to check, never compared. */
    const val WRITER = "updatedBy"

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    // #region 3. To records

    /**
     * Every record this phone's data describes, for the collections [caps] can read.
     * [remote] supplies the last known body of a record this phone has only a tombstone for.
     * [now] dates the bin's start the first time; 0 leaves it unwritten.
     */
    fun toDocs(
        data: BusinessIntelligenceData,
        settings: CompanySettings,
        caps: Caps,
        me: String,
        remote: Map<String, JsonObject>,
        now: Long = 0L
    ): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        val entries = data.bin.associateBy { it.id }
        val designs = data.designs + data.binned
        val binned = data.binned.map { it.id }.toSet()

        // Sent in this order, so the bin's records go first: a phone that hears a design lost
        // its "deletedAt" before it hears of the restore would stamp it deleted again.
        out.putAll(BinDocs.toDocs(data.bin, caps))

        // Deleted for good elsewhere, not yet heard here: writing it would bring details back.
        fun purged(id: String, folder: String = "catalogue") = long(remote["$folder/${Bin.itemEntryId(id)}"]?.get("purgedAt")) > 0L

        for (d in designs) {
            if (purged(d.id)) continue
            val company = remote["designs/${d.id}"]
            var body = withRemovedSizes(designDoc(d), d, data.bin, company)
            if (d.id in binned) {
                // Past updatedAt, so an older app reads it as deleted.
                val at = maxOf(entries[Bin.itemEntryId(d.id)]?.binnedAt ?: 0L, d.updatedAt + 1, long(company?.get("deletedAt")))
                body = JsonObject(body + ("deletedAt" to JsonPrimitive(at)))
            }
            out["designs/${d.id}"] = body
            if (caps.seePrices) {
                out["designPrices/${d.id}"] = obj(
                    "prices" to JsonObject(d.sizeInventories.associate { it.size to JsonPrimitive(it.price) }),
                    "updatedAt" to JsonPrimitive(d.updatedAt)
                )
            }
            if (caps.seeWorkshop) {
                out["designWorkshop/${d.id}"] = obj(
                    "karigars" to JsonArray(d.karigars.map(::JsonPrimitive)),
                    "updatedAt" to JsonPrimitive(d.updatedAt)
                )
            }
        }
        for ((id, at) in tombstones(data.deletedDesigns, data.deletedDesignIds)) {
            if (designs.any { it.id == id }) continue
            out["designs/$id"] = withDeleted(remote["designs/$id"], at)
        }

        for (b in data.batches) {
            out["batches/${b.id}"] = JsonObject(encode(Batch.serializer(), b) - "price")
            if (caps.batchCosts) {
                out["batchCosts/${b.id}"] = obj(
                    "price" to JsonPrimitive(b.price),
                    "updatedAt" to JsonPrimitive(b.updatedAt)
                )
            }
        }

        fun putOrder(o: Order) {
            out["orders/${o.id}"] = orderDoc(o)
            // An order nobody has priced yet (taken by Staff) has no amounts to send - zeros
            // here would overwrite the prices an Owner's phone fills in.
            if (caps.seePrices && o.lines.any { it.unitPrice > 0L }) {
                out["orderPrices/${o.id}"] = obj(
                    "unitPrices" to JsonArray(o.lines.map { JsonPrimitive(it.unitPrice) }),
                    "updatedAt" to JsonPrimitive(o.updatedAt)
                )
            }
        }
        data.orders.filterNot { purged(it.id) }.forEach(::putOrder)
        for (e in data.bin.filter { it.type == BinType.ORDER && it.isBinned }) {
            if (data.orders.any { it.id == e.itemId }) continue
            val path = "orders/${e.itemId}"
            val company = remote[path]
            val kept = decode(Order.serializer(), e.payload)
            // The whole record, so the details survive even if it never synced before.
            val body = company?.takeIf { it.containsKey("lines") } ?: kept?.let {
                putOrder(it)
                out[path]
            }
            out[path] = withDeleted(body, maxOf(e.binnedAt, long(company?.get("deletedAt"))))
        }
        for ((id, at) in data.deletedOrders) {
            if (data.orders.any { it.id == id } || "orders/$id" in out) continue
            out["orders/$id"] = withDeleted(remote["orders/$id"], at)
        }

        if (caps.seeWorkshop) {
            for (k in data.karigars) if (!purged(k.id, "workshop")) out["karigars/${k.id}"] = encode(Karigar.serializer(), k)
            for (e in data.bin.filter { it.type == BinType.KARIGAR && it.isBinned }) {
                if (data.karigars.any { it.id == e.itemId }) continue
                val path = "karigars/${e.itemId}"
                val body = remote[path]?.takeIf { it.containsKey("name") }
                    ?: decode(Karigar.serializer(), e.payload)?.let { encode(Karigar.serializer(), it) }
                out[path] = withDeleted(body, maxOf(e.binnedAt, long(remote[path]?.get("deletedAt"))))
            }
            for ((id, at) in data.deletedKarigars) {
                if (data.karigars.none { it.id == id } && "karigars/$id" !in out) out["karigars/$id"] = withDeleted(remote["karigars/$id"], at)
            }
            for (j in data.jobWork) out["jobWork/${j.id}"] = encode(JobWork.serializer(), j)
            for ((id, at) in data.deletedJobWork) {
                if (data.jobWork.none { it.id == id }) out["jobWork/$id"] = withDeleted(remote["jobWork/$id"], at)
            }
            out["workshop/activities"] = obj(
                "names" to longMap(data.activities),
                "deleted" to longMap(data.deletedActivities)
            )
        }

        out["catalogue/fields"] = obj(
            "fields" to longMap(data.globalCustomFields.associateWith { data.globalCustomFieldsMetadata[it] ?: 0L }),
            "deleted" to longMap(data.deletedCustomFields)
        )
        out["settings/sizes"] = obj("sizes" to JsonArray(settings.sizes.map(::JsonPrimitive)))
        out["settings/stock"] = obj("lowAt" to JsonPrimitive(settings.lowAt))
        val since = remote[BinDocs.SINCE] ?: now.takeIf { it > 0L }?.let { obj("at" to JsonPrimitive(it)) }
        since?.let { out[BinDocs.SINCE] = it }

        for (change in data.designHistory) {
            change.summary.lines().filter { it.isNotBlank() }.groupBy(HistoryKind::of).forEach { (kind, lines) ->
                if (kind == HistoryKind.PRICE && !caps.seePrices) return@forEach
                if (kind == HistoryKind.WORKSHOP && !caps.seeWorkshop) return@forEach
                val path = "history/${change.id}-$kind"
                out[path] = obj(
                    "changeId" to JsonPrimitive(change.id),
                    "designId" to JsonPrimitive(change.designId),
                    "at" to JsonPrimitive(change.at),
                    // "by" is the writer's account, which the server checks; "byName" is what
                    // people read. An entry already in the company keeps its original writer.
                    "by" to (remote[path]?.get("by") ?: JsonPrimitive(me)),
                    "byName" to JsonPrimitive(change.by.orEmpty()),
                    "kind" to JsonPrimitive(kind),
                    "summary" to JsonPrimitive(lines.joinToString("\n"))
                )
            }
        }
        return out
    }

    /**
     * A removed size stays out of "sizes", but the company's count for it is carried through,
     * so a sale of it made elsewhere still counts. The phone's own count is used only for a
     * record the company does not have yet; putting it back otherwise would fight an older
     * app, which deletes it.
     *
     * A restored entry counts too: a phone can hear of the restore before it hears of the
     * size, and must not delete the count in between.
     */
    private fun withRemovedSizes(body: JsonObject, d: Design, bin: List<BinEntry>, company: JsonObject?): JsonObject {
        val removed = bin.filter { e ->
            e.type == BinType.SIZE && e.parentId == d.id && !e.isPurged && d.sizeInventories.none { it.size == e.itemId }
        }.sortedBy { it.binnedAt }
        val kept = removed.mapNotNull { e ->
            val count = if (company == null) Bin.payloadOf(e)["stock"].takeIf { e.isBinned } else (company["stock"] as? JsonObject)?.get(e.itemId)
            count?.let { e.itemId to it }
        }
        if (kept.isEmpty()) return body
        return JsonObject(body + ("stock" to JsonObject(body["stock"]!!.jsonObject + kept)))
    }

    private fun orderDoc(o: Order): JsonObject {
        val body = encode(Order.serializer(), o)
        return JsonObject(body + ("lines" to JsonArray(body["lines"]!!.jsonArray.map { JsonObject(it.jsonObject - "unitPrice") })))
    }

    private fun designDoc(d: Design): JsonObject {
        val body = encode(Design.serializer(), d)
        val extras = body["extraImages"]?.jsonArray?.map { JsonObject(it.jsonObject - "localPath") }
        return JsonObject(
            body - "imagePath" - "sizeInventories" - "karigars" - "extraImages" + mapOf(
                "extraImages" to JsonArray(extras.orEmpty()),
                "sizes" to JsonArray(d.sizeInventories.map { JsonPrimitive(it.size) }),
                "stock" to JsonObject(d.sizeInventories.associate { it.size to JsonPrimitive(it.stock) })
            )
        )
    }
    // #endregion

    // #region 4. From records

    /**
     * The phone's data rebuilt from the company's records. [local] supplies what lives only
     * on this phone: photo file paths, and the personal profile.
     */
    fun fromDocs(
        docs: Map<String, JsonObject>,
        local: BusinessIntelligenceData,
        caps: Caps
    ): BusinessIntelligenceData {
        fun inCollection(name: String) = docs.filterKeys { it.startsWith("$name/") }
            .mapKeys { it.key.removePrefix("$name/") }

        val localDesigns = (local.designs + local.binned).associateBy { it.id }
        val bin = BinDocs.fromDocs(docs, local.bin, caps)
        val since = BinDocs.since(docs)
        fun entryOf(id: String, type: String) = bin[Bin.itemEntryId(id)]?.takeIf { it.type == type }
        val prices = inCollection("designPrices")
        // A size restored by somebody who does not see prices: the first phone that does puts
        // the saved price back. A price of zero set since is a price, so only a missing one.
        val restoredPrices = bin.values.filter { it.type == BinType.SIZE && !it.isBinned && !it.isPurged && it.restoredAt > 0L }
            .sortedBy { it.restoredAt }
            .associate { (it.parentId to it.itemId) to Bin.number(Bin.payloadOf(it), "price") }
        val workshop = inCollection("designWorkshop")
        val designs = mutableListOf<Design>()
        val binned = mutableListOf<Design>()
        val deletedDesigns = mutableMapOf<String, Long>()
        for ((id, doc) in inCollection("designs")) {
            val deletedAt = long(doc["deletedAt"])
            val entry = entryOf(id, BinType.DESIGN)
            if (!doc.containsKey("name")) {
                val gone = maxOf(deletedAt, entry?.purgedAt ?: 0L)
                if (gone > 0) deletedDesigns[id] = gone
                continue
            }
            val stock = doc["stock"] as? JsonObject
            val priceMap = prices[id]?.get("prices") as? JsonObject
            val sizes = (doc["sizes"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
            val base = JsonObject(
                doc - "sizes" - "stock" - "deletedAt" - WRITER + mapOf(
                    "sizeInventories" to JsonArray(
                        sizes.map { size ->
                            encode(
                                SizeInventory.serializer(),
                                SizeInventory(
                                    size = size,
                                    stock = long(stock?.get(size)).toInt(),
                                    price = when {
                                        !caps.seePrices -> 0L
                                        priceMap?.containsKey(size) == true -> long(priceMap[size])
                                        else -> restoredPrices[id to size] ?: 0L
                                    }
                                )
                            )
                        }
                    ),
                    "karigars" to if (caps.seeWorkshop) (workshop[id]?.get("karigars") ?: JsonArray(emptyList())) else JsonArray(emptyList())
                )
            )
            val mine = localDesigns[id]
            var design = json.decodeFromJsonElement(Design.serializer(), base)
            // Photo files stay on the phone that took them; match them back by their key.
            if (mine != null) {
                val files = mine.photos.filter { it.ref != null }.associate { it.ref to it.localPath }
                // Extras still waiting to upload have no key to match on, so they keep their order.
                val pending = mine.extraImages.filter { it.ref == null }.iterator()
                design = design.copy(
                    // A cover not uploaded yet exists nowhere else, so it is never dropped. Any
                    // other file follows its key, or a cover changed on another phone would
                    // stay hidden behind the old one.
                    imagePath = mine.imagePath.takeIf { mine.imageRef == null } ?: files[design.imageRef],
                    extraImages = design.extraImages.map { photo ->
                        photo.copy(
                            localPath = files[photo.ref]
                                ?: if (photo.ref == null && pending.hasNext()) pending.next().localPath else null
                        )
                    }
                )
            }
            when {
                entry?.isPurged == true -> deletedDesigns[id] = maxOf(deletedAt, entry.purgedAt)

                // Stays binned whatever was edited since, until somebody restores it.
                entry?.isBinned == true -> binned += design

                // An older app's delete, or one from before the bin: it goes in the bin now.
                // Edited after the deletion, or restored since, it stays.
                deletedAt > design.updatedAt && deletedAt > (entry?.restoredAt ?: 0L) -> {
                    binned += design
                    val entryId = Bin.itemEntryId(id)
                    bin[entryId] = Bin.moveIn(entry, entryId, BinType.DESIGN, id, deletedAt)
                }

                else -> designs += design
            }
        }

        val costs = inCollection("batchCosts")
        val batches = inCollection("batches").map { (id, doc) ->
            val price = if (caps.batchCosts) long(costs[id]?.get("price")) else 0L
            json.decodeFromJsonElement(Batch.serializer(), JsonObject(doc - WRITER + ("price" to JsonPrimitive(price))))
        }

        val orderPrices = inCollection("orderPrices")
        val orders = mutableListOf<Order>()
        val deletedOrders = mutableMapOf<String, Long>()
        for ((id, doc) in inCollection("orders")) {
            val deletedAt = long(doc["deletedAt"])
            val entry = entryOf(id, BinType.ORDER)
            if (!doc.containsKey("lines")) {
                val gone = maxOf(deletedAt, entry?.binnedAt ?: 0L, entry?.purgedAt ?: 0L)
                if (gone > 0) deletedOrders[id] = gone
                continue
            }
            val amounts = (orderPrices[id]?.get("unitPrices") as? JsonArray)?.map { long(it) }
            val lines = doc["lines"]!!.jsonArray.mapIndexed { i, line ->
                val price = if (caps.seePrices && amounts != null && amounts.size == doc["lines"]!!.jsonArray.size) amounts[i] else 0L
                JsonObject(line.jsonObject + ("unitPrice" to JsonPrimitive(price)))
            }
            val order = json.decodeFromJsonElement(Order.serializer(), JsonObject(doc - WRITER - "deletedAt" + ("lines" to JsonArray(lines))))
            if (removed(bin, Bin.itemEntryId(id), BinType.ORDER, id, deletedAt, since, json.encodeToString(Order.serializer(), order), deletedOrders)) continue
            orders += order
        }

        val karigars = mutableListOf<Karigar>()
        val deletedKarigars = mutableMapOf<String, Long>()
        val jobWork = mutableListOf<JobWork>()
        val deletedJobWork = mutableMapOf<String, Long>()
        var activities = emptyMap<String, Long>()
        var deletedActivities = emptyMap<String, Long>()
        if (caps.seeWorkshop) {
            for ((id, doc) in inCollection("karigars")) {
                val deletedAt = long(doc["deletedAt"])
                if (!doc.containsKey("name")) {
                    val entry = entryOf(id, BinType.KARIGAR)
                    deletedKarigars[id] = maxOf(deletedAt, entry?.binnedAt ?: 0L, entry?.purgedAt ?: 0L)
                    continue
                }
                val karigar = json.decodeFromJsonElement(Karigar.serializer(), JsonObject(doc - WRITER - "deletedAt"))
                val payload = json.encodeToString(Karigar.serializer(), karigar)
                if (removed(bin, Bin.itemEntryId(id), BinType.KARIGAR, id, deletedAt, since, payload, deletedKarigars)) continue
                karigars += karigar
            }
            for ((id, doc) in inCollection("jobWork")) {
                val deletedAt = long(doc["deletedAt"])
                if (deletedAt > 0 || !doc.containsKey("karigar")) {
                    deletedJobWork[id] = deletedAt
                } else {
                    jobWork += json.decodeFromJsonElement(JobWork.serializer(), JsonObject(doc - WRITER))
                }
            }
            docs["workshop/activities"]?.let {
                activities = longs(it["names"])
                deletedActivities = longs(it["deleted"])
            }
            for ((name, at) in deletedActivities) {
                val id = Bin.activityEntryId(name)
                val entry = bin[id]
                if (entry == null || !entry.isBinned) {
                    // Only a removal later than its restore or its purge is a new one.
                    if (name !in activities && at > (entry?.let { maxOf(it.restoredAt, it.purgedAt) } ?: since)) {
                        // An older app's removal; who was doing it is already lost.
                        bin[id] = Bin.moveIn(entry, id, BinType.ACTIVITY, name, at, payload = Bin.activityPayload(name, emptyList()).toString())
                    }
                }
            }
            // A removal older than the restore no longer applies.
            val restored = bin.values.filter { it.type == BinType.ACTIVITY && it.binnedAt == 0L }.associate { it.itemId to it.restoredAt }
            deletedActivities = deletedActivities.filterNot { (name, at) -> name in activities && at <= (restored[name] ?: -1L) }
        }

        val fields = docs["catalogue/fields"]
        val fieldTimes = longs(fields?.get("fields"))

        val history = inCollection("history").values
            .groupBy { it["changeId"]?.jsonPrimitive?.contentOrNull ?: "" }
            .filterKeys { it.isNotEmpty() }
            .map { (changeId, parts) ->
                val first = parts.first()
                DesignChange(
                    id = changeId,
                    designId = first["designId"]!!.jsonPrimitive.content,
                    at = long(first["at"]),
                    by = first["byName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() },
                    // Stock lines first, then price, then workshop - the order describe() writes.
                    summary = parts.sortedBy {
                        listOf(HistoryKind.STOCK, HistoryKind.PRICE, HistoryKind.WORKSHOP)
                            .indexOf(it["kind"]?.jsonPrimitive?.content)
                    }
                        .joinToString("\n") { it["summary"]!!.jsonPrimitive.content }
                )
            }

        return local.copy(
            designs = designs,
            binned = binned,
            bin = bin.values.map { withCompanyStock(it, docs) },
            deletedDesigns = deletedDesigns,
            deletedDesignIds = emptySet(),
            batches = batches,
            orders = orders,
            deletedOrders = deletedOrders,
            karigars = karigars,
            deletedKarigars = deletedKarigars,
            jobWork = jobWork,
            deletedJobWork = deletedJobWork,
            activities = activities,
            deletedActivities = deletedActivities,
            globalCustomFields = fieldTimes.keys,
            globalCustomFieldsMetadata = fieldTimes,
            deletedCustomFields = longs(fields?.get("deleted")),
            designHistory = DesignHistory.merge(history, emptyList(), deletedDesigns)
        )
    }

    /**
     * Whether an order or karigar is out of the live list, filling in the bin and the
     * tombstone. A removal from before the bin started keeps only its tombstone.
     */
    private fun removed(
        bin: MutableMap<String, BinEntry>,
        entryId: String,
        type: String,
        itemId: String,
        deletedAt: Long,
        since: Long,
        payload: String,
        tombstones: MutableMap<String, Long>
    ): Boolean {
        val entry = bin[entryId]?.takeIf { it.type == type }
        if (entry?.isPurged == true) {
            tombstones[itemId] = maxOf(deletedAt, entry.purgedAt)
            return true
        }
        if (entry?.isBinned == true) {
            bin[entryId] = entry.copy(payload = payload)
            tombstones[itemId] = maxOf(deletedAt, entry.binnedAt)
            return true
        }
        // At or before a restore, it is a delete that was still waiting to be sent.
        if (deletedAt <= 0L || (entry != null && deletedAt <= entry.restoredAt)) return false
        if (entry != null || deletedAt > since) bin[entryId] = Bin.moveIn(entry, entryId, type, itemId, deletedAt, payload = payload)
        tombstones[itemId] = deletedAt
        return true
    }

    /** A removed size shows, and will come back with, the count the company holds now. */
    private fun withCompanyStock(e: BinEntry, docs: Map<String, JsonObject>): BinEntry {
        if (e.type != BinType.SIZE || !e.isBinned) return e
        val count = (docs["designs/${e.parentId}"]?.get("stock") as? JsonObject)?.get(e.itemId) ?: return e
        return e.copy(payload = JsonObject(Bin.payloadOf(e) + ("stock" to count)).toString())
    }

    fun settingsFrom(docs: Map<String, JsonObject>, fallback: CompanySettings): CompanySettings = CompanySettings(
        sizes = (docs["settings/sizes"]?.get("sizes") as? JsonArray)?.map { it.jsonPrimitive.content }
            ?.takeIf { it.isNotEmpty() } ?: fallback.sizes,
        lowAt = (docs["settings/stock"]?.get("lowAt") as? JsonPrimitive)?.longOrNull?.toInt() ?: fallback.lowAt
    )
    // #endregion

    // #region 5. Helpers

    /** Which collections a role reads, and so which records this phone holds. */
    fun readable(caps: Caps): List<String> = buildList {
        addAll(listOf("designs", "batches", "orders", "catalogue", "settings"))
        if (caps.seePrices) addAll(listOf("designPrices", "orderPrices"))
        if (caps.batchCosts) add("batchCosts")
        if (caps.seeWorkshop) addAll(listOf("designWorkshop", "karigars", "jobWork", "workshop"))
    }

    /** Which records this role may send. Anything else always takes the company's copy. */
    fun writable(path: String, caps: Caps): Boolean = when (path.substringBefore('/')) {
        "designs", "batches", "orders", "catalogue" -> caps.editCatalogue

        "designPrices", "orderPrices" -> caps.seePrices

        "batchCosts" -> caps.batchCosts

        "designWorkshop", "karigars", "jobWork", "workshop" -> caps.seeWorkshop

        "settings" -> caps.manageSettings

        "history" -> true

        // create-only; the server checks the kind against the role
        else -> false
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T): JsonObject = json.encodeToJsonElement(serializer, value).jsonObject

    private fun <T> decode(serializer: KSerializer<T>, value: String): T? = runCatching { json.decodeFromString(serializer, value) }.getOrNull()

    private fun tombstones(map: Map<String, Long>, ids: Set<String>) = map + ids.filterNot(map::containsKey).associateWith { 0L }

    private fun withDeleted(body: JsonObject?, at: Long): JsonObject {
        val previous = long(body?.get("deletedAt"))
        return JsonObject((body ?: JsonObject(emptyMap())) - WRITER + ("deletedAt" to JsonPrimitive(maxOf(at, previous, 1L))))
    }

    private fun obj(vararg pairs: Pair<String, JsonElement>) = JsonObject(mapOf(*pairs))

    private fun longMap(m: Map<String, Long>) = JsonObject(m.mapValues { JsonPrimitive(it.value) })

    private fun longs(e: JsonElement?): Map<String, Long> = (e as? JsonObject)?.mapValues { long(it.value) } ?: emptyMap()

    private fun long(e: JsonElement?): Long = (e as? JsonPrimitive)?.takeIf { e !is JsonNull }?.longOrNull ?: 0L
    // #endregion
}
