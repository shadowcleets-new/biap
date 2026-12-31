/**
 * @file PhotoCrop.kt
 * @description Cropping and rotating a design photo: the launcher the design screens use and
 *   the app's own crop screen around the cropping library's view.
 *
 * [TABLE OF CONTENTS]
 * 1. LAUNCHER
 * 2. CROP SCREEN
 */
package com.sc.biap.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.canhub.cropper.CropImageView
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.BiapTheme
import com.sc.biap.ui.auth.AuthBackButton

// #region 1. Launcher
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
        launcher.launch(source)
    }
}

/** Opens [CropPhotoActivity] for one photo; the result is the cropped photo, or null when backed out. */
private object CropPhoto : ActivityResultContract<Uri, Uri?>() {
    override fun createIntent(context: Context, input: Uri) = Intent(context, CropPhotoActivity::class.java).setData(input)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == Activity.RESULT_OK }
}

// #endregion

// #region 2. Crop screen

/**
 * The crop screen: the cropping library's view inside the app's own top bar. The library
 * retired its ready-made screen and asks apps to host the view themselves. The manifest keeps
 * this screen from being re-created on rotation, dark mode or text-size changes, so a
 * half-drawn crop is not lost.
 */
class CropPhotoActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val source = intent.data ?: return finish()
        var saving by mutableStateOf(false)
        // Cropping does nothing until the photo has loaded, so "Use photo" waits for it.
        var loaded by mutableStateOf(false)
        var failed by mutableStateOf(false)
        val cropper = CropImageView(this).apply {
            guidelines = CropImageView.Guidelines.ON_TOUCH
            setOnSetImageUriCompleteListener { _, _, error -> if (error != null) failed = true else loaded = true }
            setOnCropImageCompleteListener { _, result ->
                val cropped = result.uriContent
                if (result.isSuccessful && cropped != null) {
                    setResult(RESULT_OK, Intent().setData(cropped))
                    finish()
                } else {
                    failed = true
                }
            }
            setImageUriAsync(source)
        }
        setContent {
            BiapTheme {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("Crop photo") },
                            navigationIcon = { AuthBackButton(::finish) },
                            actions = {
                                IconButton(onClick = { cropper.rotateImage(90) }) {
                                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate")
                                }
                                TextButton(
                                    shapes = ButtonDefaults.shapes(),
                                    enabled = loaded && !saving,
                                    onClick = {
                                        saving = true
                                        // No output address: the library saves to its own cache and
                                        // returns a content:// one (it refuses file:// addresses).
                                        cropper.croppedImageAsync(Bitmap.CompressFormat.JPEG, 100)
                                    }
                                ) { Text("Use photo") }
                            }
                        )
                    }
                ) { padding ->
                    Column(
                        // Clear of the edges, where Android's own Back gesture starts.
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(start = AtelierSpacing.Double, end = AtelierSpacing.Double, bottom = AtelierSpacing.Base),
                        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Base)
                    ) {
                        Text(
                            "Drag the corners to choose the part to keep",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AndroidView({ cropper }, Modifier.fillMaxWidth().weight(1f))
                    }
                }
                if (failed) {
                    AlertDialog(
                        onDismissRequest = ::finish,
                        title = { Text("Could not crop") },
                        text = { Text("That photo could not be cropped") },
                        confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = ::finish) { Text("Close") } }
                    )
                }
            }
        }
    }
}
// #endregion
