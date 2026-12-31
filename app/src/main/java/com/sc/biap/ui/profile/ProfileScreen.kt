/**
 * @file ProfileScreen.kt
 * @description Who you are, how you sign in, and what you are allowed to do.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS & DEPENDENCIES
 * 2. LOCAL CONSTANTS & GEOMETRY
 * 3. MAIN SCREEN (orchestrator)
 * 4. PHOTO & IDENTITY HEADER
 * 5. PERSONAL DETAILS
 * 6. SIGN-IN METHODS
 * 7. ACCESS LEVEL (read-only)
 * 8. HELPER UTILITIES
 */
package com.sc.biap.ui.profile

// #region 1. Imports & Dependencies
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.security.AppLock
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.rememberBoundFieldState
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.filterInput
import com.sc.biap.ui.design.DiscardChangesDialog
import com.sc.biap.util.FileUtils
import kotlinx.coroutines.launch
// #endregion

// #region 2. Local Constants & Geometry
private val AvatarSize = 96.dp
private val AvatarBadgeSize = 28.dp
private val AccessIconSize = 20.dp

private const val MAX_NAME_LENGTH = 40
private const val MAX_DESIGNATION_LENGTH = 40
private const val MAX_AGE_DIGITS = 3
// #endregion

// #region 3. Main Screen (orchestrator)

@Composable
private fun defaultProfileViewModel(): ProfileViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { ProfileViewModel(DefaultDataRepository.getInstance(context)) }
}

@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = defaultProfileViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        AppLock.endTrustedFlow()
        if (uri != null) {
            scope.launch {
                viewModel.onPhotoSelected(FileUtils.copyUriToInternalStorage(context, uri))
            }
        }
    }

    // Linking a second way to sign in: the same account, so losing one never locks anyone out.
    var adding by remember { mutableStateOf<String?>(null) }
    val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
    adding?.let { method ->
        val before = remember(method) { auth.currentUser?.providerData?.size ?: 0 }
        androidx.compose.runtime.DisposableEffect(method) {
            // Linking refreshes the account's token; one more provider means it worked.
            val listener = com.google.firebase.auth.FirebaseAuth.IdTokenListener { a ->
                if ((a.currentUser?.providerData?.size ?: 0) > before) {
                    adding = null
                    viewModel.refreshSignInMethods()
                }
            }
            auth.addIdTokenListener(listener)
            onDispose { auth.removeIdTokenListener(listener) }
        }
        androidx.activity.compose.BackHandler { adding = null }
        if (method == "google") {
            com.sc.biap.GoogleSignInScreen(auth = auth, onBack = { adding = null })
        } else {
            com.sc.biap.PhoneAuthScreen(auth = auth, activity = context as android.app.Activity, onBack = { adding = null })
        }
        return
    }

    var discarding by remember { mutableStateOf(false) }
    val leave = { if (state.isDirty) discarding = true else onBack() }
    androidx.activity.compose.BackHandler(enabled = state.isDirty) { discarding = true }
    if (discarding) {
        DiscardChangesDialog(
            onDiscard = {
                discarding = false
                viewModel.discard()
                onBack()
            },
            onKeepEditing = { discarding = false },
            title = "Discard changes?"
        )
    }

    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(state.savedAt) {
        if (state.savedAt != null) {
            viewModel.savedShown()
            scope.launch { snackbars.showSnackbar("Profile saved") }
        }
    }

    ScreenScaffold(
        maxContentWidth = FormMaxWidth,
        title = "Profile",
        onBack = leave,
        snackbarHost = { SnackbarHost(snackbars) },
        modifier = modifier,
        actions = {
            Button(
                onClick = viewModel::save,
                enabled = state.isDirty && !state.isSaving,
                shapes = ButtonDefaults.shapes(),
                // Lines up with the edge of the cards below.
                modifier = Modifier.padding(end = AtelierSpacing.Cozy)
            ) {
                Icon(
                    Icons.Default.Done,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.width(AtelierSpacing.Micro))
                Text("Save")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ProfileHeader(
                photoRef = state.draft.photoRef,
                name = state.draft.fullName,
                designation = state.draft.designation,
                onChangePhoto = {
                    AppLock.beginTrustedFlow()
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )

            PersonalDetailsCard(
                fromGoogle = state.signInMethods.any { it.label == GOOGLE_METHOD },
                firstName = state.draft.firstName,
                lastName = state.draft.lastName,
                age = state.draft.age,
                designation = state.draft.designation,
                onFirstNameChange = viewModel::onFirstNameChange,
                onLastNameChange = viewModel::onLastNameChange,
                onAgeChange = viewModel::onAgeChange,
                onDesignationChange = viewModel::onDesignationChange
            )

            val providers = auth.currentUser?.providerData?.map { it.providerId }.orEmpty()
            SignInMethodsCard(
                methods = state.signInMethods,
                canAddGoogle = "google.com" !in providers,
                canAddPhone = "phone" !in providers,
                onAddGoogle = { adding = "google" },
                onAddPhone = { adding = "phone" }
            )

            AccessLevelCard(
                level = state.accessLevel,
                confirmed = state.accessLevelConfirmed
            )
        }
    }
}
// #endregion

// #region 4. Photo & Identity Header

@Composable
private fun ProfileHeader(
    photoRef: String?,
    name: String,
    designation: String,
    onChangePhoto: () -> Unit
) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        // One target for the photo and its camera badge.
        Box(Modifier.clickable(onClickLabel = "Change profile photo", role = Role.Button, onClick = onChangePhoto)) {
            Box(
                modifier = Modifier
                    .size(AvatarSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                // A Google photo arrives as an https URL and a chosen one as a local file.
                // Coil takes either, so nothing downstream needs to know which it got.
                val model = remember(photoRef) {
                    when {
                        photoRef.isNullOrBlank() -> null
                        photoRef.startsWith("http") -> photoRef
                        else -> FileUtils.resolveImageFile(context, photoRef)
                    }
                }
                if (model != null) {
                    // AsyncImage bounds the decode to the frame; see CatalogueList.
                    AsyncImage(
                        model = model,
                        contentDescription = "Profile photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = "No profile photo",
                        modifier = Modifier.size(AvatarSize / 2),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(AvatarBadgeSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PhotoCamera,
                    contentDescription = "Change profile photo",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(AvatarBadgeSize / 2)
                )
            }
        }

        Text(
            text = name.ifBlank { "Add your name" },
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = if (name.isBlank()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        if (designation.isNotBlank()) {
            Text(
                designation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
// #endregion

// #region 5. Personal Details

@Composable
private fun PersonalDetailsCard(
    fromGoogle: Boolean,
    firstName: String,
    lastName: String,
    age: String,
    designation: String,
    onFirstNameChange: (String) -> Unit,
    onLastNameChange: (String) -> Unit,
    onAgeChange: (String) -> Unit,
    onDesignationChange: (String) -> Unit
) {
    SectionCard("Your details") {
        Column(
            modifier = Modifier.padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Large)
        ) {
            if (fromGoogle) {
                Text(
                    "Filled in from your Google account where possible. Anything you change here wins.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val next = KeyboardOptions(imeAction = ImeAction.Next)
            val field = MaterialTheme.colorScheme.surfaceContainerHighest
            AuthField(
                rememberBoundFieldState(firstName, onFirstNameChange),
                "First name",
                keyboardOptions = next,
                inputTransformation = filterInput { it.takeIf { t -> t.length <= MAX_NAME_LENGTH } },
                container = field
            )
            AuthField(
                rememberBoundFieldState(lastName, onLastNameChange),
                "Last name",
                keyboardOptions = next,
                inputTransformation = filterInput { it.takeIf { t -> t.length <= MAX_NAME_LENGTH } },
                container = field
            )
            AuthField(
                rememberBoundFieldState(age, onAgeChange),
                "Age",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                inputTransformation = filterInput { InputFilters.digitsTruncated(it, MAX_AGE_DIGITS) },
                supportingText = "You can leave this empty",
                container = field
            )
            AuthField(
                rememberBoundFieldState(designation, onDesignationChange),
                "Designation",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                inputTransformation = filterInput { it.takeIf { t -> t.length <= MAX_DESIGNATION_LENGTH } },
                supportingText = "Shown under your name here. For example ${if (com.sc.biap.ui.isShop()) "Shop manager" else "Master tailor"}. You can leave this empty.",
                container = field
            )
        }
    }
}
// #endregion

// #region 6. Sign-in Methods

/**
 * Every way this ONE account can be signed into.
 *
 * Worth showing plainly: these used to become separate accounts with separate catalogues,
 * so seeing them listed together is the visible proof that they are now one identity.
 */
@Composable
private fun SignInMethodsCard(
    methods: List<SignInMethod>,
    canAddGoogle: Boolean = false,
    canAddPhone: Boolean = false,
    onAddGoogle: () -> Unit = {},
    onAddPhone: () -> Unit = {}
) {
    SectionCard("Sign-in methods") {
        Column(
            modifier = Modifier.padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            Text(
                "All of these open the same account. Add a second one so you can still get in if you lose one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (methods.isEmpty()) {
                Text(
                    "No sign-in methods linked yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                methods.forEach { method ->
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(method.label, style = MaterialTheme.typography.bodyMediumEmphasized)
                        Text(
                            method.value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (canAddGoogle) {
                FilledTonalButton(onClick = onAddGoogle, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Text("Add a Google account")
                }
            }
            if (canAddPhone) {
                FilledTonalButton(onClick = onAddPhone, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Text("Add a phone number")
                }
            }
        }
    }
}
// #endregion

// #region 7. Access Level (read-only)

/**
 * Shown, never edited.
 *
 * There is deliberately no control here, and no code path in the app that can write a role.
 * A level the holder can change is not a permission, and this app keeps roles in Firestore
 * precisely so the person they apply to cannot edit them.
 */
@Composable
private fun AccessLevelCard(level: AccessLevel, confirmed: Boolean) {
    SectionCard("Level of access") {
        Column(
            modifier = Modifier.padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
            ) {
                Icon(
                    Icons.Default.Badge,
                    contentDescription = null,
                    modifier = Modifier.size(AccessIconSize),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(level.label, style = MaterialTheme.typography.labelLargeEmphasized)
            }

            Text(
                level.describe(com.sc.biap.ui.isShop()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                if (confirmed) {
                    when (level) {
                        AccessLevel.OWNER -> "You cannot change your own role"
                        AccessLevel.ADMIN -> "Only an Owner can change this"
                        else -> "Only an Owner or Admin can change this"
                    }
                } else {
                    // Never claim a level we could not actually read: showing "Viewer" as
                    // fact when the lookup failed would be a lie about someone's access.
                    "Could not confirm your access level right now, so the most restricted " +
                        "level is assumed. Check your connection."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (confirmed) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                }
            )
        }
    }
}
// #endregion

// #region 8. Helper Utilities

/** A section title over its card, defined once so the cards cannot drift apart. */
@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(title)
        Card(
            shape = AtelierShapes.CornerLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}
// #endregion
