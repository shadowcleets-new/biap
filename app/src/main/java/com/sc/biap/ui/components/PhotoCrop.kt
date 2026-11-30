package com.sc.biap.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import com.canhub.cropper.CropImageContract
import com.canhub.cropper.CropImageContractOptions
import com.canhub.cropper.CropImageOptions
import com.canhub.cropper.CropImageView
import com.sc.biap.security.AppLock

/**
 * Crop and rotate a design photo before it is added, so catalogue cards and PDFs come out
 * straight and framed. Returns a function: hand it the picked or captured photo; [onCropped]
 * gets the finished one. Backing out of the crop screen adds nothing.
 *
 * Saved at JPEG quality 100 and full resolution: the owner chose to keep originals
 * uncompressed, and cropping should not quietly undo that.
 */
@Composable
fun rememberPhotoCropper(onCropped: (Uri) -> Unit): (Uri) -> Unit {
    val launcher = rememberLauncherForActivityResult(CropImageContract()) { result ->
        AppLock.endTrustedFlow()
        val uri = result.uriContent
        if (result.isSuccessful && uri != null) onCropped(uri)
    }
    return { source ->
        AppLock.beginTrustedFlow()
        launcher.launch(
            CropImageContractOptions(
                uri = source,
                cropImageOptions = CropImageOptions(
                    guidelines = CropImageView.Guidelines.ON_TOUCH,
                    activityTitle = "Crop photo",
                    cropMenuCropButtonTitle = "Use photo",
                    allowRotation = true,
                    allowFlipping = false,
                    outputCompressFormat = Bitmap.CompressFormat.JPEG,
                    outputCompressQuality = 100,
                    imageSourceIncludeCamera = false,
                    imageSourceIncludeGallery = false,
                ),
            )
        )
    }
}
