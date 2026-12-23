/**
 * @file CompanyPrefs.kt
 * @description Which company this phone's business settings (sizes made, low-stock level) belong
 * to. Each company keeps its own value, so switching account never sends one company's settings
 * into another. The main company keeps the original preference names.
 */
package com.sc.biap.data

import android.content.Context
import com.sc.biap.data.company.CompanyRoot

object CompanyPrefs {
    private const val PREFS = "biap_company"
    private const val KEY = "current"

    /** Switch to company [cid] and reload its settings. */
    fun use(context: Context, cid: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, cid).apply()
        HouseSizes.load(context)
        StockLevel.load(context)
    }

    /** [name] as stored for the company in use. Remembered, so the widget reads the same one. */
    fun key(context: Context, name: String): String = scoped(name, context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    internal fun scoped(name: String, cid: String?): String = if (cid == null || cid == CompanyRoot.CID) name else "$name@$cid"
}
