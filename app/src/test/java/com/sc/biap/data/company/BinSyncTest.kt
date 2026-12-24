/**
 * @file BinSyncTest.kt
 * @description The bin across phones: what is sent, how it is read back, older apps, backup
 *   files and buyer copies. A "round" here is the same decide-then-push the live sync does.
 */
package com.sc.biap.data.company

import com.sc.biap.data.Batch
import com.sc.biap.data.Bin
import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.Design
import com.sc.biap.data.DesignChange
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.Karigar
import com.sc.biap.data.Order
import com.sc.biap.data.OrderLine
import com.sc.biap.data.SizeInventory
import com.sc.biap.data.SyncMerger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private typealias Docs = Map<String, JsonObject>

class BinSyncTest {
    private val owner = Caps(editCatalogue = true, seePrices = true, seeWorkshop = true, manageSettings = true)
    private val staff = Caps(editCatalogue = true, seePrices = false, seeWorkshop = false, manageSettings = false)
    private val settings = CompanySettings(listOf("L", "XL"), 3)

    private val design = Design(
        id = "d1",
        name = "Green Patti",
        category = "Salwar Kameez",
        imagePath = "/local/cover.jpg",
        imageRef = "img_1",
        sizeInventories = listOf(SizeInventory("L", 5, 99500), SizeInventory("XL", 5, 105000)),
        customFields = mapOf("Fabric" to "Cotton"),
        karigars = listOf("Salim"),
        extraImages = listOf(DesignPhoto(localPath = "/local/2.jpg", ref = "img_2")),
        updatedAt = 10
    )
    private val order = Order("o1", 3, listOf(OrderLine("d1", "L", 2, 99500)), updatedAt = 3)
    private val karigar = Karigar("k1", "Salim", listOf("Embroidery"), updatedAt = 1)
    private val data = BusinessIntelligenceData(
        designs = listOf(design),
        batches = listOf(Batch("b1", "d1", "L", 1, 10, 5, 50000, createdAt = 1, updatedAt = 2)),
        orders = listOf(order),
        karigars = listOf(karigar),
        activities = mapOf("Embroidery" to 1L),
        designHistory = listOf(DesignChange("c1", "d1", 7, "u1", "Created"))
    )

    private fun docs(d: BusinessIntelligenceData, remote: Docs = emptyMap(), caps: Caps = owner, now: Long = 1) = CompanyDocs.toDocs(d, settings, caps, "u1", remote, now)

    private fun read(company: Docs, local: BusinessIntelligenceData = BusinessIntelligenceData(), caps: Caps = owner) = CompanyDocs.fromDocs(company, local, caps)

    private fun binDesign(d: BusinessIntelligenceData, at: Long = 100) = d.copy(
        designs = d.designs.filterNot { it.id == "d1" },
        binned = listOf(d.designs.single { it.id == "d1" }),
        bin = d.bin + Bin.moveIn(null, "bin-d1", BinType.DESIGN, "d1", at)
    )

    private fun restoreDesign(d: BusinessIntelligenceData, at: Long) = d.copy(
        designs = d.binned.map { it.copy(updatedAt = at) },
        binned = emptyList(),
        bin = d.bin.map { if (it.id == "bin-d1") Bin.restore(it, at) else it }
    )

    /** What the company ends with after one push, the way Firestore applies it. */
    private fun apply(remote: JsonObject?, push: ThreeWay.Push): JsonObject {
        push.create?.let { return it }
        val out = LinkedHashMap(remote!!)
        fun edit(path: List<String>, change: (kotlinx.serialization.json.JsonElement?) -> kotlinx.serialization.json.JsonElement?) {
            if (path.size == 1) {
                val next = change(out[path[0]])
                if (next == null) out.remove(path[0]) else out[path[0]] = next
            } else {
                val inner = LinkedHashMap(out[path[0]] as? JsonObject ?: JsonObject(emptyMap()))
                val next = change(inner[path[1]])
                if (next == null) inner.remove(path[1]) else inner[path[1]] = next
                out[path[0]] = JsonObject(inner)
            }
        }
        push.set.forEach { (path, value) -> edit(path) { value } }
        push.add.forEach { (path, delta) -> edit(path) { JsonPrimitive(((it as? JsonPrimitive)?.long ?: 0L) + delta) } }
        return JsonObject(out)
    }

    private class Round(val company: Docs, val here: BusinessIntelligenceData, val base: Docs)

    private fun round(base: Docs, local: BusinessIntelligenceData, company: Docs, caps: Caps = owner, now: Long = 1): Round {
        val seen = BinDocs.removalsSeen(base, company, local.bin, caps)
        val withSeen = local.copy(bin = local.bin.filterNot { e -> seen.any { it.id == e.id } } + seen)
        val mine = docs(withSeen, company, caps, now)
        val server = LinkedHashMap(company)
        val result = LinkedHashMap(company)
        for (path in mine.keys + company.keys) {
            val l = mine[path]
            val r = company[path]
            var decision = ThreeWay.decide(base[path], l, r, CompanyDocs.COUNTERS)
            if (!CompanyDocs.writable(path, caps) && (decision is ThreeWay.Decision.SendLocal || decision is ThreeWay.Decision.Merge)) {
                decision = if (r == null) ThreeWay.Decision.Agreed else ThreeWay.Decision.TakeRemote(r)
            }
            val target = when (decision) {
                is ThreeWay.Decision.SendLocal -> decision.local

                is ThreeWay.Decision.Merge -> decision.merged

                is ThreeWay.Decision.TakeRemote -> {
                    decision.remote?.let { result[path] = it }
                    null
                }

                ThreeWay.Decision.Agreed -> null
            } ?: continue
            result[path] = target
            server[path] = apply(r, ThreeWay.push(target, r, CompanyDocs.COUNTERS))
        }
        return Round(server, read(result, withSeen, caps), server)
    }

    /** A company that has [data], as both phones last agreed it. */
    private val agreed = docs(data)

    private fun Docs.count(path: String, size: String) = (this[path]!!["stock"] as JsonObject)[size]?.jsonPrimitive?.long

    // #region What is sent

    @Test fun aBinnedDesignGoesAsItsWholeRecordPlusDeletedAt() {
        val sent = docs(binDesign(data), agreed)
        val record = sent["designs/d1"]!!
        assertEquals("Green Patti", record["name"]!!.jsonPrimitive.content)
        assertEquals(100L, record["deletedAt"]!!.jsonPrimitive.long)
        assertEquals(5L, sent.count("designs/d1", "XL"))
        assertTrue("designPrices/d1" in sent && "designWorkshop/d1" in sent && "catalogue/bin-d1" in sent)
        // Edited after it was binned: deletedAt still sits past updatedAt, for older apps.
        val late = binDesign(data.copy(designs = listOf(design.copy(updatedAt = 500))))
        assertEquals(501L, docs(late, agreed)["designs/d1"]!!["deletedAt"]!!.jsonPrimitive.long)
    }

    @Test fun nothingAViewerOrStaffMayReadNamesAPriceOrAKarigar() {
        var d = binDesign(data)
        d = d.copy(
            orders = emptyList(),
            deletedOrders = mapOf("o1" to 5L),
            karigars = emptyList(),
            deletedKarigars = mapOf("k1" to 5L),
            bin = d.bin + listOf(
                Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 5, payload = Json.encodeToString(order)),
                Bin.moveIn(null, "bin-k1", BinType.KARIGAR, "k1", 5, payload = Json.encodeToString(karigar)),
                Bin.moveIn(null, "bin-activity-Katha", BinType.ACTIVITY, "Katha", 5, payload = Bin.activityPayload("Katha", listOf("k1")).toString()),
                Bin.moveIn(null, "bin-d1-size-S", BinType.SIZE, "S", 5, "d1", Bin.sizePayload("S", 2, 88800).toString()),
                Bin.moveIn(null, "bin-d1-photo-img_9", BinType.PHOTO, "img_9", 5, "d1", Bin.photoPayload(DesignPhoto("/local/9.jpg", "img_9"), 2).toString())
            )
        )
        val sent = docs(d)
        val catalogue = sent.filterKeys { it.startsWith("catalogue/bin") }.values.joinToString()
        for (secret in listOf("99500", "88800", "Salim", "Katha", "/local/")) assertFalse(secret, secret in catalogue)
        assertTrue("workshop/bin-k1" in sent && "workshop/bin-activity-Katha" in sent)
        assertEquals(88800L, sent["designPrices/bin-d1-size-S"]!!["price"]!!.jsonPrimitive.long)
        // An order that never reached the company is still sent with all its details.
        assertEquals(2, read(sent).bin.single { it.id == "bin-o1" }.let { Json.decodeFromString<Order>(it.payload) }.pieces)
        val cheap = docs(d, caps = staff)
        assertTrue(cheap.keys.none { it.startsWith("workshop/") || it.startsWith("designPrices/") })
        assertTrue(CompanyDocs.writable("catalogue/bin-d1", staff))
        assertFalse(CompanyDocs.writable("workshop/bin-k1", staff))
    }

    // #endregion

    @Test fun aSecondPhoneHearingARestoreOneRecordAtATimeNeverBinsItAgain() {
        val a = round(agreed, binDesign(data), agreed)
        var b = round(agreed, data, a.company)
        assertEquals(listOf("d1"), b.here.binned.map { it.id })
        val restoring = restoreDesign(a.here, at = 200)
        val after = round(a.base, restoring, a.company).company
        // Firestore commits one phone's writes in the order it sent them.
        val company = LinkedHashMap(a.company)
        for (path in docs(restoring, a.company).keys.filter { after[it] != a.company[it] }) {
            company[path] = after.getValue(path)
            b = round(b.base, b.here, LinkedHashMap(company))
            company.putAll(b.company)
        }
        b = round(b.base, b.here, company)
        assertTrue(b.here.binned.isEmpty())
        assertEquals(listOf("d1"), b.here.designs.map { it.id })
        assertNull(b.company["designs/d1"]!!["deletedAt"])
    }

    // #region Reading: the four rules

    @Test fun theOwnerRoundTripKeepsTheBinWhole() {
        val d = binDesign(data)
        val back = read(docs(d), d)
        assertEquals(d.binned, back.binned)
        assertEquals(d.bin, back.bin)
        assertTrue(back.designs.isEmpty() && back.deletedDesigns.isEmpty())
        assertEquals(d.batches, back.batches)
        assertEquals(d.designHistory, back.designHistory)
    }

    @Test fun aPurgedDesignIsGoneWhetherOrNotItsRecordWasStripped() {
        val d = binDesign(data)
        val company = docs(d.copy(bin = d.bin.map { it.copy(purgedAt = 200) }))
        val back = read(company, d)
        assertTrue(back.designs.isEmpty() && back.binned.isEmpty())
        assertEquals(200L, back.deletedDesigns["d1"])
    }

    @Test fun aStaleEditCannotTakeADesignOutOfTheBin() {
        val binned = round(agreed, binDesign(data), agreed)
        // Another phone, offline all along, sold two XL afterwards.
        val sale = data.copy(designs = listOf(design.copy(sizeInventories = listOf(SizeInventory("L", 5, 99500), SizeInventory("XL", 3, 105000)), updatedAt = 900)))
        val after = round(agreed, sale, binned.company)
        assertEquals(listOf("d1"), after.here.binned.map { it.id })
        assertEquals(3L, after.company.count("designs/d1", "XL"))
    }

    @Test fun anOlderAppsDeleteLandsInTheBin() {
        val company = agreed + ("designs/d1" to JsonObject(agreed["designs/d1"]!! + ("deletedAt" to JsonPrimitive(50))))
        val after = round(agreed, data, company)
        assertEquals(listOf("d1"), after.here.binned.map { it.id })
        assertNull(after.here.deletedDesigns["d1"])
        assertEquals(data.batches, after.here.batches)
        assertEquals(data.designHistory, after.here.designHistory)
        // The next round lists it in the company, and settles.
        val next = round(after.base, after.here, after.company)
        assertTrue("catalogue/bin-d1" in next.company)
        val last = round(next.base, next.here, next.company)
        assertEquals(next.company, last.company)
        assertEquals(CompanySync.binState(next.here), CompanySync.binState(last.here))
    }

    @Test fun aDeleteFromBeforeTheUpdateShowsUpThoughEveryRecordAlreadyAgrees() {
        val company = agreed + ("designs/d1" to JsonObject(agreed["designs/d1"]!! + ("deletedAt" to JsonPrimitive(50))))
        val tombstoneOnly = data.copy(designs = emptyList(), deletedDesigns = mapOf("d1" to 50L))
        val after = round(company, tombstoneOnly, company)
        assertEquals("Green Patti", after.here.binned.single().name)
        assertTrue(after.here.deletedDesigns.isEmpty())
        assertFalse(CompanySync.binState(after.here) == CompanySync.binState(tombstoneOnly))
    }

    @Test fun aTombstoneWithNoNameInTheCompanyStaysATombstone() {
        val back = read(mapOf("designs/gone" to JsonObject(mapOf("deletedAt" to JsonPrimitive(20)))))
        assertTrue(back.binned.isEmpty() && back.bin.isEmpty())
        assertEquals(20L, back.deletedDesigns["gone"])
    }

    @Test fun restoreBringsEverythingBackAndAStaleDeleteIsDropped() {
        val binned = round(agreed, binDesign(data), agreed)
        val restored = round(binned.base, restoreDesign(binned.here, at = 200), binned.company)
        assertFalse(restored.company["designs/d1"]!!.containsKey("deletedAt"))
        assertEquals("/local/cover.jpg", restored.here.designs.single().imagePath)
        assertEquals(design.sizeInventories, restored.here.designs.single().sizeInventories)
        assertEquals(listOf("Salim"), restored.here.designs.single().karigars)
        // A delete queued on another phone before the restore arrives late.
        val late = restored.company + ("designs/d1" to JsonObject(restored.company["designs/d1"]!! + ("deletedAt" to JsonPrimitive(150))))
        val after = round(restored.base, restored.here, late)
        assertEquals(1, after.here.designs.size)
        val cleared = round(after.base, after.here, after.company)
        assertFalse(cleared.company["designs/d1"]!!.containsKey("deletedAt"))
        // A newer delete than the restore bins it again.
        val again = restored.company + ("designs/d1" to JsonObject(restored.company["designs/d1"]!! + ("deletedAt" to JsonPrimitive(300))))
        assertEquals(1, round(restored.base, restored.here, again).here.binned.size)
    }

    @Test fun ordersAndKarigarsFollowTheSameRules() {
        fun deleted(path: String, at: Long) = path to JsonObject(agreed[path]!! + ("deletedAt" to JsonPrimitive(at)))
        val since = mapOf(BinDocs.SINCE to JsonObject(mapOf("at" to JsonPrimitive(40))))
        // Removed before the bin started: only the tombstone, as before.
        val old = read(agreed + since + deleted("orders/o1", 30) + deleted("karigars/k1", 30), data)
        assertTrue(old.bin.isEmpty() && old.orders.isEmpty() && old.karigars.isEmpty())
        // Removed by an older app since: binned, with its details.
        val new = read(agreed + since + deleted("orders/o1", 50) + deleted("karigars/k1", 50), data)
        assertEquals(setOf("bin-o1", "bin-k1"), new.bin.map { it.id }.toSet())
        assertEquals(order, Json.decodeFromString<Order>(new.bin.single { it.id == "bin-o1" }.payload))
        assertEquals(mapOf("o1" to 50L), new.deletedOrders)
        // Restored: the old delete no longer counts.
        val restored = new.bin.map { Bin.restore(it, 60) }
        val back = read(docs(data.copy(bin = restored)) + deleted("orders/o1", 50) + deleted("karigars/k1", 50), data.copy(bin = restored))
        assertEquals(listOf(order), back.orders)
        assertEquals(listOf(karigar), back.karigars)
        assertTrue(back.deletedOrders.isEmpty() && back.deletedKarigars.isEmpty())
        // Purged: gone for good.
        val purged = new.bin.map { it.copy(purgedAt = 70) }
        val gone = read(docs(data.copy(bin = purged)) + since, data.copy(bin = purged))
        assertTrue(gone.orders.isEmpty() && gone.karigars.isEmpty())
    }

    @Test fun anActivityRemovedByAnOlderAppIsListed() {
        val company = agreed + (BinDocs.SINCE to JsonObject(mapOf("at" to JsonPrimitive(40)))) +
            docs(data.copy(activities = emptyMap(), deletedActivities = mapOf("Embroidery" to 50L))).filterKeys { it == "workshop/activities" }
        val back = read(company, data)
        assertEquals("Embroidery", back.bin.single().itemId)
        assertEquals("bin-activity-Embroidery", back.bin.single().id)
    }

    // #endregion

    // #region Removed sizes and photos

    private val withoutXl = design.copy(sizeInventories = listOf(SizeInventory("L", 5, 99500)), updatedAt = 100)

    private fun removeXl() = data.copy(designs = listOf(withoutXl), bin = Bin.removedParts(design, withoutXl, 100))

    @Test fun savingListsWhatWasTakenOff() {
        val after = design.withPhotos(listOf(design.photos.first()), now = 100)
            .copy(sizeInventories = withoutXl.sizeInventories, customFields = emptyMap(), updatedAt = 100)
        val parts = Bin.removedParts(design, after, 100)
        assertEquals(setOf("bin-d1-photo-img_2", "bin-d1-size-XL", "bin-d1-attribute-Fabric"), parts.map { it.id }.toSet())
        assertEquals(listOf("/local/2.jpg"), Bin.photoPaths(parts))
        assertEquals(listOf("img_2"), Bin.photoRefs(parts))
        // A purged photo is no longer held.
        assertTrue(Bin.photoRefs(parts.map { it.copy(purgedAt = 1) }).isEmpty())
        assertTrue(Bin.removedParts(design, design.copy(customFields = mapOf("Fabric" to "Silk")), 100).isEmpty())
    }

    @Test fun aRemovedSizeKeepsItsCompanyCount() {
        val removed = round(agreed, removeXl(), agreed)
        assertEquals(5L, removed.company.count("designs/d1", "XL"))
        assertEquals(listOf("L"), removed.here.designs.single().sizeInventories.map { it.size })
        val settled = round(removed.base, removed.here, removed.company)
        assertEquals(removed.company, settled.company)
        assertEquals(105000L, Bin.number(Bin.payloadOf(settled.here.bin.single()), "price"))
    }

    @Test fun anOfflineSaleOfARemovedSizeStillCounts() {
        val removed = round(agreed, removeXl(), agreed)
        val sale = data.copy(designs = listOf(design.copy(sizeInventories = listOf(SizeInventory("L", 5, 99500), SizeInventory("XL", 4, 105000)), updatedAt = 50)))
        val after = round(agreed, sale, removed.company)
        assertEquals(4L, after.company.count("designs/d1", "XL"))
        assertEquals(listOf("L"), after.here.designs.single().sizeInventories.map { it.size })
        assertEquals(4L, Bin.number(Bin.payloadOf(after.here.bin.single()), "stock"))
    }

    @Test fun aCountAnOlderAppDeletedIsNotPutBack() {
        val removed = round(agreed, removeXl(), agreed)
        val record = removed.company["designs/d1"]!!
        val pruned = removed.company + ("designs/d1" to JsonObject(record + ("stock" to JsonObject(mapOf("L" to JsonPrimitive(5))))))
        val after = round(removed.base, removed.here, pruned)
        assertNull(after.company.count("designs/d1", "XL"))
        assertEquals(5L, Bin.number(Bin.payloadOf(after.here.bin.single()), "stock"))
    }

    @Test fun whatAnOlderAppTookOffIsListedOnceFromTheLastAgreedCopy() {
        val theirs = docs(data.copy(designs = listOf(withoutXl.copy(extraImages = emptyList(), extraImagesUpdatedAt = 100))))
        val first = BinDocs.removalsSeen(agreed, theirs, emptyList(), owner)
        assertEquals(setOf("bin-d1-size-XL", "bin-d1-photo-img_2"), first.map { it.id }.toSet())
        assertEquals(first, BinDocs.removalsSeen(agreed, theirs, emptyList(), owner))
        assertTrue(BinDocs.removalsSeen(agreed, theirs, first, owner).isEmpty())
        // Already listed by the phone that removed it.
        assertTrue(BinDocs.removalsSeen(agreed, theirs + BinDocs.toDocs(first, owner), emptyList(), owner).isEmpty())
        val after = round(agreed, data, theirs)
        assertEquals(2, after.here.bin.size)
        assertTrue("catalogue/bin-d1-size-XL" in after.company)
    }

    @Test fun aViewerSeesAnOldDeleteWithoutSendingOrLooping() {
        val viewer = Caps(false, false, false, false)
        val company = agreed.filterKeys { k -> CompanyDocs.readable(viewer).any { k.startsWith("$it/") } } +
            ("designs/d1" to JsonObject(agreed["designs/d1"]!! + ("deletedAt" to JsonPrimitive(50))))
        val once = round(company, BusinessIntelligenceData(), company, viewer)
        val twice = round(once.base, once.here, once.company, viewer)
        assertEquals(company, twice.company)
        assertEquals(CompanySync.binState(once.here), CompanySync.binState(twice.here))
    }

    // #endregion

    // #region Two copies of the bin

    @Test fun aPurgeIsNeverUndoneAndTheLaterChangeWins() {
        val binned = Bin.moveIn(null, "bin-d1", BinType.DESIGN, "d1", 100)
        val restoredLater = Bin.restore(binned, 300)
        assertFalse(Bin.merge(listOf(binned), listOf(restoredLater)).single().isBinned)
        val merged = Bin.merge(listOf(binned.copy(purgedAt = 200)), listOf(restoredLater)).single()
        assertTrue(merged.isPurged)
        assertEquals(300L, merged.restoredAt)
    }

    @Test fun anOlderBackupFileCannotUnbinOrRestoreAPurgedDesign() {
        val binned = SyncMerger.merge(binDesign(data), data)
        assertEquals(listOf("d1"), binned.binned.map { it.id })
        assertTrue(binned.designs.isEmpty() && binned.deletedDesigns.isEmpty())
        assertEquals(1, binned.batches.size)

        val here = binDesign(data)
        val purged = here.copy(binned = emptyList(), batches = emptyList(), bin = here.bin.map { it.copy(purgedAt = 200) }, deletedDesigns = mapOf("d1" to 200L))
        val after = SyncMerger.merge(purged, data)
        assertTrue(after.designs.isEmpty() && after.binned.isEmpty() && after.batches.isEmpty())
        assertEquals(200L, after.deletedDesigns["d1"])
    }

    @Test fun aBackupFileMadeWhileBinnedCannotUndoARestore() {
        val file = binDesign(data).copy(deletedOrders = mapOf("o1" to 100L), orders = emptyList(), bin = binDesign(data).bin + Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 100))
        val here = restoreDesign(binDesign(data), at = 200).let { d -> d.copy(bin = d.bin + Bin.restore(Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 100), 200)) }
        val after = SyncMerger.merge(here, file)
        assertEquals(1, after.designs.size)
        assertEquals(listOf(order), after.orders)
        assertTrue(after.binned.isEmpty() && after.deletedOrders.isEmpty())
    }

    @Test fun anOlderBackupFileCannotBringBackABinnedOrderOrKarigar() {
        val here = data.copy(
            orders = emptyList(),
            karigars = emptyList(),
            deletedOrders = mapOf("o1" to 100L),
            deletedKarigars = mapOf("k1" to 100L),
            bin = listOf(Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 100), Bin.moveIn(null, "bin-k1", BinType.KARIGAR, "k1", 100))
        )
        val after = SyncMerger.merge(here, data)
        assertTrue(after.orders.isEmpty() && after.karigars.isEmpty())
        assertEquals(setOf("o1"), after.deletedOrders.keys)
    }

    @Test fun anActivityAddedAgainAfterItsRemovalSurvivesARestore() {
        val here = data.copy(
            activities = mapOf("Embroidery" to 200L),
            deletedActivities = mapOf("Embroidery" to 100L),
            bin = listOf(Bin.moveIn(null, "bin-activity-Embroidery", BinType.ACTIVITY, "Embroidery", 100))
        )
        assertEquals(setOf("Embroidery"), SyncMerger.merge(here, here).activities.keys)
    }

    @Test fun aDeleteInOneCopyOfALiveDesignBinsItRatherThanDroppingIt() {
        val after = SyncMerger.merge(data, BusinessIntelligenceData(deletedDesigns = mapOf("d1" to 50L)))
        assertEquals(listOf("d1"), after.binned.map { it.id })
        assertEquals(1, after.batches.size)
    }

    // #endregion

    // #region Buyer copies

    @Test fun aCopyWrittenBeforeTheBinGoesEvenAfterARestore() {
        val buyers = setOf("a")
        val copy = ShopPlan.entryFor(design, Visibility(true, emptySet()), buyers).copy(updatedAt = 50)
        val current = mapOf("d1" to copy)
        assertEquals(listOf(ShopChange.Delete("d1")), ShopPlan.reconcile(listOf(design), current, buyers, mapOf("d1" to 100L)))
        // Shared again on purpose afterwards: it stays.
        assertTrue(ShopPlan.reconcile(listOf(design), mapOf("d1" to copy.copy(updatedAt = 150)), buyers, mapOf("d1" to 100L)).isEmpty())
        // Still binned: not in the live list, so it goes.
        assertEquals(listOf(ShopChange.Delete("d1")), ShopPlan.reconcile(emptyList(), current, buyers))
    }

    // #endregion

    @Test fun anEntryOfATypeThisBuildDoesNotKnowIsKept() {
        val later = BinEntry("bin-x", "voice", "x", binnedAt = 5, lastBinnedAt = 5, updatedAt = 5)
        assertEquals(listOf(later), read(docs(data.copy(bin = listOf(later))), data.copy(bin = listOf(later))).bin)
    }

    // #region Restoring the other kinds

    @Test fun aSaleOfARemovedSizeIsAChangeThisPhoneMustTakeIn() {
        val here = removeXl()
        val sold = here.copy(bin = here.bin.map { it.copy(payload = Bin.sizePayload("XL", 4, 105000).toString()) })
        assertFalse(CompanySync.binState(here) == CompanySync.binState(sold))
    }

    /** The server restored it, and this phone has heard of the entry but not yet of the size. */
    @Test fun aRestoreHeardBeforeItsSizeNeverDeletesTheCount() {
        val removed = round(agreed, removeXl(), agreed)
        val here = removed.here.copy(bin = removed.here.bin.map { Bin.restore(it, 200) })
        val mine = docs(here, removed.company)
        assertEquals(5L, mine.count("designs/d1", "XL"))
        val push = ThreeWay.push(mine.getValue("designs/d1"), removed.company["designs/d1"], CompanyDocs.COUNTERS)
        assertFalse(listOf("stock", "XL") in push.set)
        assertTrue(push.add.isEmpty())
    }

    @Test fun aSizeRestoredWithoutPricesGetsItsPriceFromAPhoneThatHasThem() {
        val removed = round(agreed, removeXl(), agreed)
        // What the server writes for somebody without prices: the size, its count and the entry.
        val record = removed.company.getValue("designs/d1")
        val entry = "catalogue/bin-d1-size-XL"
        val restored = removed.company + mapOf(
            "designs/d1" to JsonObject(record + ("sizes" to kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("L"), JsonPrimitive("XL"))))),
            entry to JsonObject(removed.company.getValue(entry) + mapOf("binnedAt" to JsonPrimitive(0), "restoredAt" to JsonPrimitive(200), "updatedAt" to JsonPrimitive(200)))
        )
        val after = round(removed.base, removed.here, restored)
        assertEquals(design.sizeInventories, after.here.designs.single().sizeInventories)
        assertEquals(5L, after.company.count("designs/d1", "XL"))
    }

    @Test fun aPurgedKarigarOrOrderIsNotWrittenBackByAPhoneThatHasNotHeard() {
        val here = data.copy(bin = listOf(Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 5), Bin.moveIn(null, "bin-k1", BinType.KARIGAR, "k1", 5)))
        val company = docs(here)
        val purged = company + listOf("catalogue/bin-o1", "workshop/bin-k1").associateWith {
            JsonObject(company.getValue(it) + ("purgedAt" to JsonPrimitive(500)))
        }
        // Stale: still holding the live order and karigar.
        val mine = docs(data, purged)
        assertFalse("orders/o1" in mine)
        assertFalse("karigars/k1" in mine)
    }

    @Test fun aPurgedEntryKeepsNoDetailsExceptAPhotosKey() {
        val parts = listOf(
            Bin.moveIn(null, "bin-o1", BinType.ORDER, "o1", 5, payload = Json.encodeToString(order)),
            Bin.moveIn(null, "bin-d1-photo-img_9", BinType.PHOTO, "img_9", 5, "d1", Bin.photoPayload(DesignPhoto(ref = "img_9"), 1).toString())
        )
        val purged = parts.map { it.copy(purgedAt = 9) }
        val merged = Bin.merge(parts, purged).associateBy { it.type }
        assertEquals("", merged.getValue(BinType.ORDER).payload)
        assertEquals(listOf("img_9"), listOfNotNull(Bin.text(Bin.payloadOf(merged.getValue(BinType.PHOTO)), "ref")))
        val back = read(docs(data.copy(bin = purged)), data.copy(bin = parts))
        assertEquals("", back.bin.single { it.type == BinType.ORDER }.payload)
    }

    @Test fun aSizeAddedAgainOfflineAcrossAPurgeKeepsItsNewCount() {
        val removed = round(agreed, removeXl(), agreed)
        // The server purged the old size: its count is gone from the record.
        val record = removed.company.getValue("designs/d1")
        val purged = removed.company + ("designs/d1" to JsonObject(record + ("stock" to JsonObject(mapOf("L" to JsonPrimitive(5))))))
        val again = design.copy(sizeInventories = listOf(SizeInventory("L", 5, 99500), SizeInventory("XL", 3, 105000)), updatedAt = 300)
        val after = round(removed.base, removed.here.copy(designs = listOf(again)), purged)
        assertEquals(3L, after.company.count("designs/d1", "XL"))
    }

    @Test fun aPurgedActivityDoesNotComeBackUnlessRemovedAgain() {
        val entry = Bin.moveIn(null, "bin-activity-Katha", BinType.ACTIVITY, "Katha", 100).copy(purgedAt = 200)
        val here = data.copy(deletedActivities = mapOf("Katha" to 100L), bin = listOf(entry))
        val company = docs(here) + (BinDocs.SINCE to JsonObject(mapOf("at" to JsonPrimitive(40))))
        assertTrue(read(company, here).bin.single().isPurged)
        // Added and removed again since: a new stay, which the old purge does not end.
        val again = Bin.moveIn(entry, entry.id, BinType.ACTIVITY, "Katha", 300)
        assertTrue(Bin.merge(listOf(again), listOf(entry)).single().isBinned)
    }

    // #endregion

    // #region The 30 days and deleting for good

    @Test
    fun `due at 30 days of server time and not at 29`() {
        val day = 86_400_000L
        val at = 1_000_000L
        assertFalse(Bin.isDue(at, at + 29 * day))
        assertFalse(Bin.isDue(at, at + Bin.KEEP_MS - 1))
        assertTrue(Bin.isDue(at, at + 30 * day))
        // Never seen by the company: the 30 days have not started.
        assertFalse(Bin.isDue(0L, at + 90 * day))
        assertEquals(30, Bin.daysLeft(0L, at))
        assertEquals(30, Bin.daysLeft(at, at))
        assertEquals(1, Bin.daysLeft(at, at + 29 * day))
        assertEquals(0, Bin.daysLeft(at, at + 31 * day))
    }

    @Test
    fun `purged photo files are deleted unless something else still shows them`() {
        val copy = design.copy(id = "d2", imagePath = null, imageRef = "img_d1_1_a", extraImages = emptyList())
        val own = design.copy(imagePath = null, imageRef = "img_d1_1_a", extraImages = listOf(DesignPhoto(ref = "img_d1_2_b")))
        val now = data.copy(designs = listOf(copy), binned = listOf(own))
        val names = listOf("img_d1_0_old", "img_d1_1_a", "img_d1_2_b", "img_d2_1_c", "img_job_j1_1_d")

        val doomed = Bin.photosToDelete(
            names,
            setOf("d1"),
            theirs = BinPurge.photoKeys(now, setOf("d1"), of = true),
            stillUsed = BinPurge.photoKeys(now, setOf("d1"), of = false)
        )

        assertEquals(listOf("img_d1_0_old", "img_d1_2_b"), doomed)
    }

    @Test
    fun `a phone that has not heard of a purge writes no details back`() {
        val binned = binDesign(data)
        val company = docs(binned)
        val entry = "catalogue/bin-d1"
        val purged = company + mapOf(
            entry to JsonObject(company.getValue(entry) + ("purgedAt" to JsonPrimitive(500L))),
            "designs/d1" to JsonObject(mapOf("deletedAt" to JsonPrimitive(500L)))
        )

        val mine = docs(binned, purged)
        val after = read(purged, binned)

        assertFalse("designs/d1" in mine)
        assertFalse("designPrices/d1" in mine)
        assertFalse("designWorkshop/d1" in mine)
        assertTrue(after.designs.isEmpty() && after.binned.isEmpty())
        assertEquals(500L, after.deletedDesigns["d1"])
    }

    // #endregion
}
