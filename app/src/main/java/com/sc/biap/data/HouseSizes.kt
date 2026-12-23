package com.sc.biap.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.sc.biap.util.SizeUtils

/**
 * The sizes this business makes, set once in Business Hub › Settings and offered on every new
 * design. Kept in the app's canonical spelling (2XL is stored as XXL, as the catalogue already
 * does) so the same size is never counted twice.
 *
 * Kept on this phone per company (see [CompanyPrefs]), and synced by CompanySync.
 */
object HouseSizes {
    val DEFAULT = listOf("S", "M", "L", "XL", "XXL")
    private const val PREFS = "biap_sizes"
    private const val KEY = "house_sizes"

    private val _sizes = mutableStateOf(DEFAULT)
    val sizes: List<String> get() = _sizes.value

    fun load(context: Context) {
        _sizes.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CompanyPrefs.key(context, KEY), null)
            ?.split('\n')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: DEFAULT
    }

    fun set(context: Context, sizes: List<String>) {
        val clean = SizeUtils.sortSizes(sizes.map(::normalise).filter { it.isNotEmpty() }.distinct())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CompanyPrefs.key(context, KEY), clean.joinToString("\n")).apply()
        _sizes.value = clean
    }

    /** "2xl " -> "XXL", "xxxl" -> "3XL", anything else trimmed and upper-cased. */
    fun normalise(size: String): String = SizeUtils.stored(size)
}
