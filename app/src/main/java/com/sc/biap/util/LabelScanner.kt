package com.sc.biap.util

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.sc.biap.security.AppLock

/**
 * Opens Google's scanner for one printed BIAP label. It draws its own camera screen, so BIAP
 * needs no camera permission. Closing it without scanning calls neither.
 */
fun scanLabel(context: Context, onFound: (designId: String, size: String?) -> Unit, onProblem: (String) -> Unit) {
    val scanner = GmsBarcodeScanning.getClient(
        context,
        GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    )
    AppLock.beginTrustedFlow()
    scanner.startScan()
        .addOnCompleteListener { AppLock.endTrustedFlow() }
        .addOnSuccessListener { code ->
            // Any code can be scanned, so one that does not even decode is just not ours.
            val label = runCatching { QrLabels.parse(code.rawValue.orEmpty()) }.getOrNull()
            if (label == null) onProblem("That is not a BIAP label") else onFound(label.first, label.second)
        }
        .addOnFailureListener { onProblem("Scanner is not ready yet. Try again in a minute.") }
}
