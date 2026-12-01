package com.sc.biap.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import com.canhub.cropper.CropImage
import com.canhub.cropper.CropImageActivity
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
    val launcher = rememberLauncherForActivityResult(CropPhoto) { uri ->
        AppLock.endTrustedFlow()
        if (uri != null) onCropped(uri)
    }
    return { source ->
        AppLock.beginTrustedFlow()
        launcher.launch(
            source to CropImageOptions(
                guidelines = CropImageView.Guidelines.ON_TOUCH,
                activityTitle = "Crop photo",
                cropMenuCropButtonTitle = "Use photo",
                allowRotation = true,
                allowFlipping = false,
                outputCompressFormat = Bitmap.CompressFormat.JPEG,
                outputCompressQuality = 100,
                imageSourceIncludeCamera = false,
                imageSourceIncludeGallery = false
            )
        )
    }
}

/**
 * Opens the cropper's own screen for one photo; the result is the cropped photo, or null when
 * backed out. Our own contract because the library retired its CropImageContract and asks
 * apps to keep this small piece themselves.
 */
private object CropPhoto : ActivityResultContract<Pair<Uri, CropImageOptions>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<Uri, CropImageOptions>) = Intent(context, CropImageActivity::class.java).putExtra(
        CropImage.CROP_IMAGE_EXTRA_BUNDLE,
        Bundle(2).apply {
            putParcelable(CropImage.CROP_IMAGE_EXTRA_SOURCE, input.first)
            putParcelable(CropImage.CROP_IMAGE_EXTRA_OPTIONS, input.second)
        }
    )

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        if (resultCode != Activity.RESULT_OK || intent == null) return null
        val result = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(CropImage.CROP_IMAGE_EXTRA_RESULT, CropImage.ActivityResult::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(CropImage.CROP_IMAGE_EXTRA_RESULT)
        }
        return result?.takeIf { it.isSuccessful }?.uriContent
    }
}
