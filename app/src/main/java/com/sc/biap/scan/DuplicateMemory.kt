/**
 * @file DuplicateMemory.kt
 * @description What this phone remembers for the duplicate check: the thresholds, the re-shot
 *   scores measured in Scanner check, and the pairs a person said are different. Numbers and
 *   design ids only, never synced.
 */
package com.sc.biap.scan

// #region Imports
import android.content.Context
import androidx.core.content.edit
import com.sc.biap.data.PhotoThresholds
// #endregion

// #region Store
class DuplicateMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("duplicate_check", Context.MODE_PRIVATE)

    /** Null until set in Scanner check: photos then only list designs and never ask. */
    var thresholds: PhotoThresholds?
        get() = if (!prefs.contains(SIMILAR)) {
            null
        } else {
            PhotoThresholds(if (prefs.contains(DUP)) prefs.getFloat(DUP, 1f) else null, prefs.getFloat(SIMILAR, 1f))
        }
        set(value) = prefs.edit {
            remove(DUP)
            remove(SIMILAR)
            value?.dup?.let { putFloat(DUP, it) }
            value?.let { putFloat(SIMILAR, it.similar) }
        }

    var reshots: List<Reshot>
        get() = prefs.getString(RESHOTS, "").orEmpty().split(';').mapNotNull { line ->
            val parts = line.split(',')
            val own = parts.first().toFloatOrNull() ?: return@mapNotNull null
            Reshot(own, parts.getOrNull(1)?.toFloatOrNull())
        }
        set(value) = prefs.edit { putString(RESHOTS, value.joinToString(";") { "${it.own},${it.bestOther ?: ""}" }) }

    /** Keys from [com.sc.biap.data.DuplicateCheck.pairKey]. */
    var apart: Set<String>
        get() = prefs.getStringSet(APART, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(APART, value) }

    private companion object {
        const val DUP = "dup"
        const val SIMILAR = "similar"
        const val RESHOTS = "reshots"
        const val APART = "apart"
    }
}
// #endregion
