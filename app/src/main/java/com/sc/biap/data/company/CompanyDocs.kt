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
 *
 * A buyer shop has no workshop: it reads and writes no workshop or batch-cost record at all.
 *
 * Deleting never removes a record: it stamps "deletedAt", exactly as the phone's own
 * tombstones do, so a deletion reaches every phone and nothing comes back from the dead.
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
     */
    fun toDocs(
        data: BusinessIntelligenceData,
        settings: CompanySettings,
        caps: Caps,
        me: String,
        remote: Map<String, JsonObject>
    ): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()

        for (d in data.designs) {
            out["designs/${d.id}"] = designDoc(d)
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
            if (data.designs.any { it.id == id }) continue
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

        for (o in data.orders) {
            val body = encode(Order.serializer(), o)
            out["orders/${o.id}"] = JsonObject(
                body + (
                    "lines" to JsonArray(
                        body["lines"]!!.jsonArray.map { JsonObject(it.jsonObject - "unitPrice") }
                    )
                    )
            )
            // An order nobody has priced yet (taken by Staff) has no amounts to send - zeros
            // here would overwrite the prices an Owner's phone fills in.
            if (caps.seePrices && o.lines.any { it.unitPrice > 0L }) {
                out["orderPrices/${o.id}"] = obj(
                    "unitPrices" to JsonArray(o.lines.map { JsonPrimitive(it.unitPrice) }),
                    "updatedAt" to JsonPrimitive(o.updatedAt)
                )
            }
        }
        for ((id, at) in data.deletedOrders) {
            if (data.orders.any { it.id == id }) continue
            out["orders/$id"] = withDeleted(remote["orders/$id"], at)
        }

        if (caps.seeWorkshop) {
            for (k in data.karigars) out["karigars/${k.id}"] = encode(Karigar.serializer(), k)
            for ((id, at) in data.deletedKarigars) {
                if (data.karigars.none { it.id == id }) out["karigars/$id"] = withDeleted(remote["karigars/$id"], at)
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

        val localDesigns = local.designs.associateBy { it.id }
        val prices = inCollection("designPrices")
        val workshop = inCollection("designWorkshop")
        val designs = mutableListOf<Design>()
        val deletedDesigns = mutableMapOf<String, Long>()
        for ((id, doc) in inCollection("designs")) {
            val deletedAt = long(doc["deletedAt"])
            if (!doc.containsKey("name")) {
                if (deletedAt > 0) deletedDesigns[id] = deletedAt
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
                                    price = if (caps.seePrices) long(priceMap?.get(size)) else 0L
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
            // Deleted after its last edit: gone. Edited after the deletion: it stays.
            if (deletedAt > design.updatedAt) deletedDesigns[id] = deletedAt else designs += design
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
            if (deletedAt > 0 || !doc.containsKey("lines")) {
                if (deletedAt > 0) deletedOrders[id] = deletedAt
                continue
            }
            val amounts = (orderPrices[id]?.get("unitPrices") as? JsonArray)?.map { long(it) }
            val lines = doc["lines"]!!.jsonArray.mapIndexed { i, line ->
                val price = if (caps.seePrices && amounts != null && amounts.size == doc["lines"]!!.jsonArray.size) amounts[i] else 0L
                JsonObject(line.jsonObject + ("unitPrice" to JsonPrimitive(price)))
            }
            orders += json.decodeFromJsonElement(Order.serializer(), JsonObject(doc - WRITER - "deletedAt" + ("lines" to JsonArray(lines))))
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
                if (deletedAt > 0 || !doc.containsKey("name")) {
                    deletedKarigars[id] = deletedAt
                } else {
                    karigars += json.decodeFromJsonElement(Karigar.serializer(), JsonObject(doc - WRITER))
                }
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
