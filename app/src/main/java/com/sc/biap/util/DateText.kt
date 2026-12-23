/**
 * @file DateText.kt
 * @description The one way dates and times are written on screen.
 */
package com.sc.biap.util

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "3 Jan 2027". */
fun dateText(at: Long): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(at))

/** The date, then the time in the phone's 12 or 24 hour setting. */
fun dateTimeText(context: Context, at: Long): String = dateText(at) + " · " + DateFormat.getTimeFormat(context).format(Date(at))
