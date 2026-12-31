/**
 * @file MediaAttachments.kt
 * @description A photograph and a spoken note, attached to whatever is being recorded.
 *
 * BUILT FOR A DEFECT, NOT FOR A GALLERY:
 *   The case this exists for is three pieces going back with something wrong with them. A
 *   photograph of the fault and four spoken seconds about it are worth more than any field
 *   asking somebody to describe it in writing - and far more likely to actually be filled in.
 *
 * ONE PHOTO, ONE NOTE. Not a list of either. A second photograph of the same fault adds
 * nothing, and the moment this becomes an album it becomes something to manage.
 */
package com.sc.biap.ui.components

// #region Imports
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.DesignImageState
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.rememberDesignImage
import com.sc.biap.util.DriveImageStore
import com.sc.biap.util.FileUtils
import com.sc.biap.util.VoiceNotes
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// #endregion

/** The microphone while a note is recorded. A form holds one, so saving can [stop] it and attach the note. */
class VoiceRecording {
    internal var recorder by mutableStateOf<MediaRecorder?>(null)
    internal var file: File? = null

    val active: Boolean get() = recorder != null

    /** Ends the recording: the note's path, or null when none was running or nothing was heard. */
    fun stop(): String? {
        val rec = recorder ?: return null
        // stop() throws when nothing was captured - a tap-and-immediately-stop. Treat that
        // as "no note" rather than as a crash.
        val captured = runCatching { rec.stop() }.isSuccess
        runCatching { rec.release() }
        recorder = null
        val note = file
        file = null
        if (captured && note != null && note.length() > 0L) return note.absolutePath
        note?.delete()
        return null
    }
}

@Composable
fun MediaAttachments(
    photoPath: String?,
    voicePath: String?,
    onPhotoChange: (String?) -> Unit,
    onVoiceChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    recording: VoiceRecording = remember { VoiceRecording() }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme

    // Kept while the camera is open, which can turn the screen.
    var tempPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    // The file stays on disk, so removing can be undone while the form is open.
    var removedPhoto by remember { mutableStateOf<String?>(null) }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        AppLock.endTrustedFlow()
        if (uri != null) {
            scope.launch { onPhotoChange(FileUtils.copyUriToInternalStorage(context, uri)) }
        }
    }

    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        AppLock.endTrustedFlow()
        val uri = tempPhotoUri
        if (success && uri != null) {
            scope.launch { onPhotoChange(FileUtils.copyUriToInternalStorage(context, uri)) }
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        if (photoPath != null) {
            val resolvedPhoto = remember(photoPath) {
                FileUtils.resolveExistingImageFile(context, photoPath)
            }
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .clip(AtelierShapes.CornerSmall)
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (resolvedPhoto != null) {
                    AsyncImage(
                        model = resolvedPhoto,
                        contentDescription = "Attached photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        Icons.Default.PhotoCamera,
                        contentDescription = "Photo missing",
                        tint = scheme.onSurfaceVariant
                    )
                }
                FilledTonalIconButton(
                    onClick = {
                        removedPhoto = photoPath
                        onPhotoChange(null)
                    },
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Remove photo")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
            SmallAction(
                label = if (photoPath == null) "Photo" else "Retake",
                icon = Icons.Default.PhotoCamera,
                onClick = {
                    AppLock.beginTrustedFlow()
                    runCatching {
                        val uri = FileUtils.createCameraTempUri(context)
                        tempPhotoUri = uri
                        takePhoto.launch(uri)
                    }.onFailure { AppLock.endTrustedFlow() }
                }
            )
            SmallAction(
                label = "Gallery",
                onClick = {
                    AppLock.beginTrustedFlow()
                    pickPhoto.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )
            if (photoPath == null && removedPhoto != null) {
                SmallAction(label = "Undo remove", onClick = { onPhotoChange(removedPhoto) })
            }
        }

        VoiceNoteControl(
            voicePath = voicePath,
            onVoiceChange = onVoiceChange,
            recording = recording
        )
    }
}

// #region The voice note

/**
 * Tap to record, tap to stop.
 *
 * Tap rather than hold. Holding is the gesture every chat app uses, but it means standing
 * still with a finger down while describing a fault with a garment in the other hand - and
 * letting go by accident loses the note entirely.
 */
@Composable
private fun VoiceNoteControl(
    voicePath: String?,
    onVoiceChange: (String?) -> Unit,
    recording: VoiceRecording
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme

    var seconds by remember { mutableIntStateOf(0) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    // Kept on disk until the form closes, so removing can be undone.
    var removed by remember { mutableStateOf<String?>(null) }
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var explainingMic by remember { mutableStateOf(false) }

    val askMic = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        AppLock.endTrustedFlow()
        if (granted) {
            val file = VoiceNotes.newFile(context)
            runCatching {
                VoiceNotes.recorder(context, file).apply {
                    prepare()
                    start()
                }
            }.onSuccess {
                recording.recorder = it
                recording.file = file
                seconds = 0
                failure = ""
            }.onFailure {
                file.delete()
                failure = "Could not start recording"
            }
        } else {
            failure = "Allow the microphone to record a note"
        }
    }

    fun record() {
        AppLock.beginTrustedFlow()
        askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Ticks the counter while recording, and stops it running once it is not.
    LaunchedEffect(recording.active) {
        while (recording.active) {
            delay(1000)
            seconds++
        }
    }

    // Leaving the app, locking the phone or turning it ends the recording but keeps the note: this
    // runs before the form's contents are saved.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { recording.stop()?.let(onVoiceChange) }

    // A recorder left running when the screen goes away keeps the microphone open.
    DisposableEffect(Unit) {
        onDispose {
            // Nothing is left to attach it to.
            recording.stop()?.let { VoiceNotes.delete(context, it) }
            runCatching { player?.release() }
            removed?.let { VoiceNotes.delete(context, it) }
        }
    }

    AuthErrorLine(failure)

    if (explainingMic) {
        AlertDialog(
            onDismissRequest = { explainingMic = false },
            title = { Text("Use the microphone?") },
            text = { Text("BIAP records sound only while you are recording a voice note") },
            confirmButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                    explainingMic = false
                    record()
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { explainingMic = false }) { Text("Cancel") } }
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        when {
            recording.active -> {
                SmallAction(label = "Stop  ${seconds}s", icon = Icons.Default.Stop, onClick = { recording.stop()?.let(onVoiceChange) })
                Text(
                    "Recording",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error
                )
            }

            voicePath != null -> {
                val length = remember(voicePath) { VoiceNotes.durationSeconds(context, voicePath) }
                SmallAction(
                    onClick = {
                        if (playing) {
                            runCatching {
                                player?.stop()
                                player?.release()
                            }
                            player = null
                            playing = false
                        } else {
                            val file = VoiceNotes.resolve(context, voicePath)
                            if (file != null) {
                                runCatching {
                                    MediaPlayer().apply {
                                        setDataSource(file.absolutePath)
                                        setOnCompletionListener {
                                            playing = false
                                            runCatching { release() }
                                            player = null
                                        }
                                        prepare()
                                        start()
                                    }
                                }.onSuccess {
                                    player = it
                                    playing = true
                                }
                            }
                        }
                    },
                    label = if (playing) {
                        "Stop"
                    } else if (length > 0) {
                        "Play  ${length}s"
                    } else {
                        "Play"
                    },
                    icon = if (playing) Icons.Default.Stop else Icons.Default.PlayArrow
                )
                SmallAction(label = "Remove note", onClick = {
                    runCatching { player?.release() }
                    player = null
                    playing = false
                    // An earlier removal can no longer be undone once this one replaces it.
                    removed?.let { VoiceNotes.delete(context, it) }
                    removed = voicePath
                    onVoiceChange(null)
                    scope.launch {
                        snackbars.showUndo("Voice note removed") {
                            val note = removed ?: return@showUndo
                            removed = null
                            onVoiceChange(note)
                        }
                    }
                })
            }

            else -> SmallAction(
                label = "Voice note",
                icon = Icons.Default.Mic,
                onClick = {
                    // The reason first, the one time the phone is about to ask.
                    val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (allowed) record() else explainingMic = true
                }
            )
        }
    }
    // Here, not on the screen's Scaffold: these forms are sheets, which would cover it.
    SnackbarHost(snackbars)
}
// #endregion

/**
 * A work photo thumbnail that checks the local file via [FileUtils.resolveExistingImageFile]
 * first and falls back to downloading/decrypting [photoRef] from Drive via [DriveImageStore].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WorkPhotoThumbnail(
    photoPath: String?,
    photoRef: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    val scheme = MaterialTheme.colorScheme
    val image = rememberDesignImage(photoPath, photoRef)
    Box(
        modifier = modifier
            .size(size)
            .clip(AtelierShapes.CornerSmall)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        when (val state = image.state) {
            is DesignImageState.Ready -> AsyncImage(
                model = state.model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            DesignImageState.Loading -> LoadingIndicator(Modifier.size(24.dp))

            DesignImageState.Unavailable -> IconButton(onClick = { image.retry() }) {
                Icon(
                    Icons.Default.CloudOff,
                    contentDescription = "Photo unavailable, try again",
                    tint = scheme.onSurfaceVariant
                )
            }

            DesignImageState.Lost -> Icon(
                Icons.Default.BrokenImage,
                contentDescription = "Photo missing - add it again",
                tint = scheme.error,
                modifier = Modifier.size(22.dp)
            )

            DesignImageState.Absent -> Icon(
                Icons.Default.PhotoCamera,
                contentDescription = "Photo not synced yet",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * A note attached to something already saved: play it locally if present, or fetch [voiceRef]
 * from Drive via [DriveImageStore.ensureVoiceLocal] when missing on this device.
 */
@Composable
fun VoiceNotePlayer(
    voicePath: String?,
    modifier: Modifier = Modifier,
    voiceRef: String? = null
) {
    val context = LocalContext.current
    val localFile = remember(voicePath) { VoiceNotes.resolve(context, voicePath) }
    val remoteKey = voiceRef?.takeIf { it.isNotBlank() }

    var resolvedFile by remember(voicePath, voiceRef) { mutableStateOf(localFile) }
    var downloading by remember(voicePath, voiceRef) { mutableStateOf(false) }
    var failed by remember(voicePath, voiceRef) { mutableStateOf(false) }
    var attempts by remember(voicePath, voiceRef) { mutableIntStateOf(0) }

    var player by remember(voicePath, voiceRef) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(voicePath, voiceRef) { mutableStateOf(false) }

    LaunchedEffect(voicePath, voiceRef, localFile, attempts) {
        if (localFile != null) {
            resolvedFile = localFile
            downloading = false
            failed = false
            return@LaunchedEffect
        }
        if (remoteKey == null) return@LaunchedEffect
        downloading = true
        failed = false
        val fetched = DriveImageStore.ensureVoiceLocal(context, voicePath, remoteKey)
        downloading = false
        if (fetched != null) {
            resolvedFile = fetched
        } else {
            failed = true
        }
    }

    val length by produceState(initialValue = 0, key1 = resolvedFile) {
        val file = resolvedFile
        value = if (file != null) {
            withContext(Dispatchers.IO) { VoiceNotes.durationSeconds(file) }
        } else {
            0
        }
    }

    DisposableEffect(voicePath, voiceRef) {
        onDispose {
            runCatching { player?.release() }
            player = null
            playing = false
        }
    }

    val isLoading = downloading || (resolvedFile == null && remoteKey != null && !failed)

    when {
        isLoading -> SmallAction(label = "Loading note…", onClick = {}, modifier = modifier, enabled = false)

        resolvedFile != null -> SmallAction(
            modifier = modifier,
            onClick = {
                val file = resolvedFile ?: return@SmallAction
                if (playing) {
                    runCatching {
                        player?.stop()
                        player?.release()
                    }
                    player = null
                    playing = false
                } else {
                    runCatching {
                        MediaPlayer().apply {
                            setDataSource(file.absolutePath)
                            setOnCompletionListener {
                                playing = false
                                runCatching { release() }
                                player = null
                            }
                            prepare()
                            start()
                        }
                    }.onSuccess {
                        player = it
                        playing = true
                    }
                }
            },
            label = if (playing) {
                "Stop"
            } else if (length > 0) {
                "Play note  ${length}s"
            } else {
                "Play note"
            },
            icon = if (playing) Icons.Default.Stop else Icons.Default.PlayArrow
        )

        failed -> SmallAction(
            modifier = modifier,
            onClick = {
                failed = false
                attempts++
            },
            label = "Note unavailable · Retry",
            icon = Icons.Default.CloudOff
        )

        !voicePath.isNullOrBlank() ->
            SmallAction(label = "Voice note not synced", onClick = {}, modifier = modifier, icon = Icons.Default.CloudOff, enabled = false)
    }
}
