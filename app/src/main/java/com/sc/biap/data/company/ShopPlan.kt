/**
 * @file ShopPlan.kt
 * @description Pure rules for the buyer-safe copy of a design (companies/main/shopCatalogue).
 *   A copy holds ONLY name, category, sizes, photo keys and who may see it - never a price,
 *   stock, karigar or history. visibleTo always lists the active buyer shops that may see it
 *   ("All my buyers" is expanded), because Storage rules can only afford to check that list.
 */
package com.sc.biap.data.company

import com.sc.biap.data.BinEntry
import com.sc.biap.data.BinType
import com.sc.biap.data.Design
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Who may see a design. Nobody, every buyer (now and later), or the [chosen] shops. */
data class Visibility(val allBuyers: Boolean, val chosen: Set<String>) : java.io.Serializable {
    val isNobody: Boolean get() = !allBuyers && chosen.isEmpty()

    companion object {
        val NOBODY = Visibility(false, emptySet())
    }
}

/**
 * An Undo that has yet to put a design back in front of its buyers. Kept on the phone until it
 * has, because the internet may only return after the app was closed.
 */
@Serializable
data class PendingShare(
    val designId: String,
    val allBuyers: Boolean,
    val chosen: Set<String>,
    /** When Undo was pressed, by this phone's clock. */
    val at: Long,
    /** Given up on; kept only until the owner has been told. */
    val failed: Boolean = false
) {
    val before: Visibility get() = Visibility(allBuyers, chosen)

    /** Binned or archived once more since the Undo: it is shared by hand after that. */
    fun isTakenBack(design: Design?, entry: BinEntry?): Boolean = (entry?.isBinned == true && entry.binnedAt > at) || (design != null && design.archivedAt > at)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(all: Collection<PendingShare>): String = json.encodeToString(ListSerializer(serializer()), all.toList())

        /** Empty for a file that cannot be read. */
        fun decode(text: String): List<PendingShare> = runCatching { json.decodeFromString(ListSerializer(serializer()), text) }.getOrDefault(emptyList())
    }
}

/** A copy this phone took down itself, as the server held it at that moment. [at] is time since the phone started. */
data class RemovedCopy(val visibility: Visibility, val at: Long) {
    fun isFresh(now: Long): Boolean = now - at in 0..FRESH_MS

    companion object {
        /** Long enough for a normal Undo, too short for anyone to have chosen otherwise unseen. */
        const val FRESH_MS = 120_000L
    }
}

data class ShopEntry(
    val name: String,
    val category: String,
    val sizes: List<String>,
    val photos: List<String>,
    val allBuyers: Boolean,
    val visibleTo: List<String>,
    /** When the copy was last written. Not part of what it says. */
    val updatedAt: Long = 0L
) {
    val visibility: Visibility get() = Visibility(allBuyers, if (allBuyers) emptySet() else visibleTo.toSet())

    /** The record's fields, exactly the ones firestore.rules allows (plus updatedAt/updatedBy on write). */
    fun toMap(): Map<String, Any> = mapOf(
        "name" to name,
        "category" to category,
        "sizes" to sizes,
        "photos" to photos,
        "allBuyers" to allBuyers,
        "visibleTo" to visibleTo
    )
}

sealed interface ShopChange {
    val designId: String

    data class Put(override val designId: String, val entry: ShopEntry) : ShopChange
    data class Delete(override val designId: String) : ShopChange
}

object ShopPlan {
    fun photoKeys(d: Design): List<String> = d.photos.mapNotNull { it.ref?.takeIf(String::isNotBlank) }

    fun entryFor(d: Design, v: Visibility, activeBuyers: Set<String>) = ShopEntry(
        name = d.name,
        category = d.category,
        sizes = d.sizeInventories.map { it.size },
        photos = photoKeys(d),
        allBuyers = v.allBuyers,
        visibleTo = (if (v.allBuyers) activeBuyers else v.chosen intersect activeBuyers).sorted()
    )

    /** Setting a design's visibility from its page. */
    fun set(d: Design, v: Visibility, activeBuyers: Set<String>): ShopChange = if (v.isNobody || d.isArchived) {
        ShopChange.Delete(d.id)
    } else {
        ShopChange.Put(d.id, entryFor(d, v, activeBuyers))
    }

    /**
     * Who an Undo gives a design back to, or null when that is not known and must be asked.
     *
     * NEVER A GUESS. What this phone remembers can be out of date: another phone may have
     * limited the design while this one was offline. So it is who the server's copy names now
     * or, when this phone took the copy down moments ago, who that copy named. A copy missing
     * for any other reason may mean someone chose Nobody.
     */
    fun whoSeesAgain(onServer: ShopEntry?, removedHere: RemovedCopy?, now: Long): Visibility? = onServer?.visibility
        ?: removedHere?.takeIf { it.isFresh(now) }?.visibility

    /**
     * What must change so every copy matches its design, and the buyers who are still active.
     * [binnedAt] is when each design's last move to the bin reached the company: a copy written
     * before that goes, even if the design has been restored since, so a restore never shares it
     * again.
     */
    fun reconcile(
        designs: List<Design>,
        current: Map<String, ShopEntry>,
        activeBuyers: Set<String>,
        binnedAt: Map<String, Long> = emptyMap()
    ): List<ShopChange> {
        val byId = designs.associateBy { it.id }
        return current.mapNotNull { (id, e) ->
            val d = byId[id] ?: return@mapNotNull ShopChange.Delete(id)
            if (e.updatedAt < (binnedAt[id] ?: 0L)) return@mapNotNull ShopChange.Delete(id)
            val want = set(d, e.visibility.let { v -> if (v.allBuyers) v else Visibility(false, v.chosen intersect activeBuyers) }, activeBuyers)
            if (want is ShopChange.Put && want.entry.toMap() == e.toMap()) null else want
        }
    }

    /**
     * True when [change] deletes a copy only because this phone does not have the design, which
     * a phone that is behind cannot tell from a deleted one: ask the server first.
     */
    fun needsServerCheck(change: ShopChange, local: Set<String>, current: Map<String, ShopEntry>, binnedAt: Map<String, Long>): Boolean = change is ShopChange.Delete &&
        change.designId !in local &&
        (current[change.designId]?.updatedAt ?: 0L) >= (binnedAt[change.designId] ?: 0L)

    /**
     * Both this and a copy's updatedAt are the server's time, so a phone with a wrong clock
     * cannot keep a binned design shared, or keep undoing a new share.
     */
    fun binnedAt(bin: List<BinEntry>): Map<String, Long> = bin.filter { it.type == BinType.DESIGN }.associate { it.itemId to it.serverAt }

    /** "Designs this buyer sees": shows [shown] to [buyer] and hides every other design from them. */
    fun forBuyer(
        buyer: String,
        shown: Set<String>,
        designs: List<Design>,
        current: Map<String, ShopEntry>,
        activeBuyers: Set<String>
    ): List<ShopChange> = designs.filter { !it.isArchived }.mapNotNull { d ->
        val e = current[d.id]
        val wantIn = d.id in shown
        if ((buyer in e?.visibleTo.orEmpty()) == wantIn) return@mapNotNull null
        // Choosing for one buyer turns "All my buyers" into an explicit list.
        val before = if (e?.allBuyers == true) activeBuyers else e?.visibleTo.orEmpty().toSet()
        set(d, Visibility(false, if (wantIn) before + buyer else before - buyer), activeBuyers)
    }
}
