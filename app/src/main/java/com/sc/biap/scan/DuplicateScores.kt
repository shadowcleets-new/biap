/**
 * @file DuplicateScores.kt
 * @description The pure half of the photo duplicate check: the scores of new and saved photos,
 *   and the thresholds worked out from scores measured on this phone.
 */
package com.sc.biap.scan

// #region Imports
import com.sc.biap.data.Design
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.data.PhotoThresholds
// #endregion

// #region Types
/** [byDesign] is keyed by design id (or pair key); [notCompared] designs had no photo on this phone. */
data class PhotoScores(val byDesign: Map<String, Float>, val notCompared: Int = 0)

/** How the New and Edit design screens ask for photo scores. */
fun interface PhotoSearch {
    suspend fun similar(paths: List<String>, designs: List<Design>): PhotoScores
}

/** One design photographed again: its own score, and the best score of any other design. */
data class Reshot(val own: Float, val bestOther: Float?) {
    val first get() = bestOther == null || own > bestOther
}

/** Thresholds worked out from the measurements, with what they would have done on them. */
data class Calibration(val thresholds: PhotoThresholds, val caught: Int, val reshots: Int, val wrong: Int, val others: Int)
// #endregion

// #region Scoring
object DuplicateScores {
    const val MIN_SAMPLES = 10

    /** At most this share of different designs may be asked about, by photo alone and with a close name. */
    private const val WRONG_ALONE = 0.10f
    private const val WRONG_LISTED = 0.30f
    private const val STEP = 0.001f

    /** Each design's best score against any of [queries]. */
    fun best(queries: List<FloatArray>, prints: List<Print>): Map<String, Float> {
        val best = HashMap<String, Float>()
        for (query in queries) {
            for (c in Matching.rank(query, prints)) {
                if (c.score > (best[c.designId] ?: -2f)) best[c.designId] = c.score
            }
        }
        return best
    }

    /** The closest photo score of every two designs, keyed by [DuplicateCheck.pairKey]. */
    // ponytail: one entry per pair of designs, fine for hundreds; keep only each design's closest few if it reaches thousands.
    fun pairs(prints: List<Print>): Map<String, Float> {
        val best = HashMap<String, Float>()
        prints.forEachIndexed { i, a ->
            for (j in i + 1 until prints.size) {
                val b = prints[j]
                if (a.designId == b.designId || a.vector.size != b.vector.size) continue
                val key = DuplicateCheck.pairKey(a.designId, b.designId)
                val score = Matching.dot(a.vector, b.vector)
                if (score > (best[key] ?: -2f)) best[key] = score
            }
        }
        return best
    }

    /**
     * Thresholds from [reshots] (the same design photographed again) and [others] (the nearest
     * different design of each design). Null until there are [MIN_SAMPLES] of both. When the
     * cut that keeps wrong questions rare would miss half the re-shots, the two overlap: photos
     * then never ask on their own.
     */
    fun calibrate(reshots: List<Float>, others: List<Float>): Calibration? {
        if (reshots.size < MIN_SAMPLES || others.size < MIN_SAMPLES) return null
        val high = others.sortedDescending()

        // Just above the first score that may not be asked about.
        fun cut(share: Float) = high[(high.size * share).toInt()] + STEP
        val alone = cut(WRONG_ALONE)
        val caught = reshots.count { it >= alone }
        val usable = caught * 2 >= reshots.size
        return Calibration(
            PhotoThresholds(alone.takeIf { usable }, cut(WRONG_LISTED)),
            caught,
            reshots.size,
            others.count { it >= alone },
            others.size
        )
    }
}
// #endregion
