package com.sc.biap.update

/**
 * The published app version, from releases/android. Written only from the owner's computer
 * (tools/publish_release.py); anything incomplete or odd is ignored rather than installed.
 */
data class Release(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String
) {
    /** Every published release is required. */
    fun isNewerThan(installed: Long) = versionCode > installed

    companion object {
        /** [allowHttp] only for the local emulator walk-through. */
        fun from(data: Map<String, Any?>?, allowHttp: Boolean): Release? {
            data ?: return null
            val code = data["versionCode"] as? Long ?: return null
            val url = data["url"] as? String ?: return null
            val size = data["sizeBytes"] as? Long ?: return null
            val hash = (data["sha256"] as? String)?.lowercase() ?: return null
            if (!(url.startsWith("https://") || (allowHttp && url.startsWith("http://")))) return null
            if (size <= 0 || !hash.matches(Regex("[0-9a-f]{64}"))) return null
            return Release(
                versionCode = code,
                versionName = data["versionName"] as? String ?: code.toString(),
                url = url,
                sizeBytes = size,
                sha256 = hash
            )
        }
    }
}
