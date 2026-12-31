/**
 * @file ThreeWay.kt
 * @description How one company record is reconciled between this phone and the company.
 *
 * Three versions of every record are compared: what this phone holds (L), what the company
 * holds (R), and what both last agreed on (B, the "base", kept on the phone).
 *
 *   L == R          nothing to do; they agree.
 *   L == B          only the company changed it: take R.
 *   R == B          only this phone changed it: send L.
 *   otherwise       both changed it: merge field by field. A field only one side touched
 *                   keeps that side's value. A COUNTER (stock in a size, pieces left in a
 *                   batch) adds both sides' changes together - sell 2 here while someone
 *                   sells 1 elsewhere and 3 come off. Anything else touched by both goes to
 *                   whichever side saved last.
 *
 * Pure: no I/O, no clock. Unit-tested in ThreeWayTest.
 */
package com.sc.biap.data.company

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

object ThreeWay {

    sealed interface Decision {
        data object Agreed : Decision
        data class TakeRemote(val remote: JsonObject?) : Decision
        data class SendLocal(val local: JsonObject) : Decision

        /** Both changed it: [merged] goes to this phone AND to the company. */
        data class Merge(val merged: JsonObject) : Decision
    }

    /**
     * [counters] are dotted paths whose numbers add up rather than overwrite; `*` matches
     * any one key, so "stock.*" covers every size.
     */
    fun decide(base: JsonObject?, local: JsonObject?, remote: JsonObject?, counters: Set<String>): Decision = when {
        local == remote -> Decision.Agreed

        local == base -> Decision.TakeRemote(remote)

        // Gone from this phone without a tombstone - a wiped or rebuilt database, not a
        // deletion. Records are never deleted from the company, so the company's copy wins.
        local == null -> Decision.TakeRemote(remote)

        remote == base -> Decision.SendLocal(local)

        else -> {
            val localWins = updatedAt(local) >= updatedAt(remote)
            Decision.Merge(mergeValue(base, local, remote, "", counters, localWins) as? JsonObject ?: local)
        }
    }

    private fun updatedAt(doc: JsonObject?): Long = (doc?.get("updatedAt") as? JsonPrimitive)?.longOrNull ?: 0L

    internal fun mergeValue(
        b: JsonElement?,
        l: JsonElement?,
        r: JsonElement?,
        path: String,
        counters: Set<String>,
        localWins: Boolean
    ): JsonElement? {
        if (l == r) return l
        if (isCounter(path, counters)) {
            // Deleted over there (purged, or an older app removed the size) and changed here: the
            // change cannot be applied to nothing, or a new count would come out negative.
            val sum = if (r == null && l != b) num(l) else num(r) + (num(l) - num(b))
            return if (l == null && r == null) null else JsonPrimitive(sum)
        }
        if (l == b) return r
        if (r == b) return l
        if (l is JsonObject && r is JsonObject) {
            val bo = b as? JsonObject
            val keys = l.keys + r.keys
            val out = LinkedHashMap<String, JsonElement>()
            for (k in keys) {
                val child = if (path.isEmpty()) k else "$path.$k"
                mergeValue(bo?.get(k), l[k], r[k], child, counters, localWins)?.let { out[k] = it }
            }
            return JsonObject(out)
        }
        return if (localWins) l else r
    }

    /** What to send so the company ends at [target]. */
    data class Push(
        /** The whole record, for a record the company does not have yet. */
        val create: JsonObject?,
        /** Field (dotted, may name a counter inside a map) -> new value, or null to remove. */
        val set: Map<List<String>, JsonElement?>,
        /** Counter field -> amount to add. */
        val add: Map<List<String>, Long>
    ) {
        val isEmpty get() = create == null && set.isEmpty() && add.isEmpty()
    }

    /**
     * Counters travel as "add this much", never as a value, so a sale made elsewhere in the
     * meantime is added to rather than overwritten. Everything else travels as top-level
     * values compared with [remote], the company's last known state.
     *
     * The amount is counted from [remote], never from the last agreed version: after a merge
     * [target] already holds the other phone's sales, and counting from the agreed version
     * would take them off a second time.
     */
    fun push(target: JsonObject, remote: JsonObject?, counters: Set<String>): Push {
        if (remote == null) return Push(create = target, set = emptyMap(), add = emptyMap())
        val set = LinkedHashMap<List<String>, JsonElement?>()
        val add = LinkedHashMap<List<String>, Long>()
        for (key in target.keys + remote.keys) {
            val t = target[key]
            val counterParent = counters.any { it.startsWith("$key.") }
            when {
                isCounter(key, counters) -> {
                    val delta = num(t) - num(remote[key])
                    if (t == null) {
                        set[listOf(key)] = null
                    } else if (delta != 0L) {
                        add[listOf(key)] = delta
                    }
                }

                counterParent && (t is JsonObject || t == null) -> {
                    val tObj = t
                    val rObj = remote[key] as? JsonObject
                    for (sub in (tObj?.keys.orEmpty() + rObj?.keys.orEmpty())) {
                        val tv = tObj?.get(sub)
                        if (tv == null) {
                            set[listOf(key, sub)] = null
                        } else {
                            val delta = num(tv) - num(rObj?.get(sub))
                            if (delta != 0L) add[listOf(key, sub)] = delta
                        }
                    }
                }

                t != remote[key] -> set[listOf(key)] = t
            }
        }
        return Push(create = null, set = set, add = add)
    }

    /** A change handed over for sending: the record it makes, and the company's record it was made from. */
    data class Sent(val target: JsonObject, val before: JsonObject?)

    /**
     * The agreed version of a record whose send was answered while nobody was listening: the app
     * was closed, or the sync restarted, before the internet came back. A company record that is
     * no longer what it was before the send took it, so [Sent.target] is agreed. Without this the
     * phone's own "+4" looks like another phone's and is added a second time. Unchanged means it
     * was refused or never left, and it is worked out again from [base].
     */
    fun baseAfter(sent: Sent, base: JsonObject?, remote: JsonObject?): JsonObject? = if (remote == sent.before) base else sent.target

    private fun num(e: JsonElement?): Long = (e as? JsonPrimitive)?.takeIf { e !is JsonNull }?.longOrNull ?: 0L

    internal fun isCounter(path: String, counters: Set<String>): Boolean = counters.any { pattern ->
        val p = pattern.split('.')
        val a = path.split('.')
        p.size == a.size && p.indices.all { p[it] == "*" || p[it] == a[it] }
    }
}
