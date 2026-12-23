/**
 * @file FirstContent.kt
 * @description Whether the app has a real screen to show yet. MainActivity holds the system
 * splash until then.
 */
package com.sc.biap.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

object FirstContent {
    var isReady = false
        private set

    /** A fresh launch in a process that is still alive waits for its own first screen. */
    fun reset() {
        isReady = false
    }

    /** Put on every screen that can be the first one seen. */
    @Composable
    fun Ready() {
        SideEffect { isReady = true }
    }
}
