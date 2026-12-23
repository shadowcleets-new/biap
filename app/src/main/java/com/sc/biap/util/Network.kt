/**
 * @file Network.kt
 * @description Whether the phone has internet, for actions that cannot be queued.
 */
package com.sc.biap.util

// #region Imports
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
// #endregion

// #region Check
fun isOnline(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
    return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
// #endregion
