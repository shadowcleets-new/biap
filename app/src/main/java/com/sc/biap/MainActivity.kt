/**
 * @file MainActivity.kt
 * @description The single activity: start-up, app lock, widget links, and the sign-in screens (Google, phone OTP).
 */
package com.sc.biap

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.GetPhoneNumberHintIntentRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.firebase.Firebase
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.initialize
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.reminders.LaunchLink
import com.sc.biap.reminders.WeeklyReminder
import com.sc.biap.reminders.WidgetSnapshots
import com.sc.biap.security.AccountLinker
import com.sc.biap.security.AppLock
import com.sc.biap.security.BiometricGate
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.BiapTheme
import com.sc.biap.theme.ThemePreference
import com.sc.biap.ui.FirstContent
import com.sc.biap.ui.auth.AuthBackButton
import com.sc.biap.ui.auth.AuthChoiceScreen
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.AuthInfoCard
import com.sc.biap.ui.auth.AuthPrimaryAction
import com.sc.biap.ui.auth.AuthScaffold
import com.sc.biap.ui.auth.AuthTitle
import com.sc.biap.ui.auth.OtpCell
import com.sc.biap.ui.components.InputFilters
import com.sc.biap.ui.components.filterInput
import com.sc.biap.util.NoGoogleAccountException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How long a sign-in request may sit with no answer before the UI takes the button back.
 *
 * Under Firebase's own 120s timeout on purpose, so the person regains control first.
 */
private const val STALLED_REQUEST_MS = 90_000L

/**
 * The longest the splash waits for a first screen. Past this the app is shown with its own
 * loading indicator: a membership that cannot be read would otherwise freeze the splash.
 */
private const val SPLASH_LIMIT_MS = 5_000L

/** Long enough for a slow text to arrive first. */
private const val RESEND_WAIT_SECONDS = 30

private val DialCodeWidth = 116.dp
private val GoogleBadgeSize = 72.dp

// FragmentActivity rather than ComponentActivity: BiometricPrompt attaches to the
// fragment manager, and there is no supported way to show it from a bare ComponentActivity.
class MainActivity : FragmentActivity() {
    private lateinit var auth: FirebaseAuth

    // Opening the app pulls in other devices' changes; leaving it backs up this one's. Both
    // are quiet: no message unless something needs the owner (re-approval, passphrase).
    override fun onStart() {
        super.onStart()
        DefaultDataRepository.getInstance(applicationContext).autoSync()
    }

    // Leaving the app is when stock has most likely changed, so the widget catches up then.
    override fun onStop() {
        super.onStop()
        DefaultDataRepository.getInstance(applicationContext).autoSync()
        lifecycleScope.launch { WidgetSnapshots.refresh(applicationContext) }
    }

    // A widget, shortcut or quick action tapped while BIAP is already open.
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        LaunchLink.take(intent)
        com.sc.biap.data.InviteLink.take(this, intent)
    }

    /**
     * Debug builds only: with files/use_emulators present, talk to the Firebase emulators on
     * the computer instead of the live company. Used to test sign-in, roles and sync
     * end-to-end without touching real data. A real phone never has the file.
     */
    private fun useLocalFirebaseIfAsked() {
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable || !java.io.File(filesDir, "use_emulators").exists()) return
        runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080)
            FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099)
            com.google.firebase.storage.FirebaseStorage.getInstance().useEmulator("10.0.2.2", 9199)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super.onCreate, as the library requires: the system splash stays up until
        // the first real screen says it has something to show.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) FirstContent.reset()
        // Order notifications arrive on this channel while the app is closed, so it must already exist.
        getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(
            android.app.NotificationChannel("orders", "Orders", android.app.NotificationManager.IMPORTANCE_HIGH)
        )
        val showBy = SystemClock.uptimeMillis() + SPLASH_LIMIT_MS
        splash.setKeepOnScreenCondition { !FirstContent.isReady && SystemClock.uptimeMillis() < showBy }
        enableEdgeToEdge()
        // Not on a re-creation: that would replay a link already acted on.
        if (savedInstanceState == null) LaunchLink.take(intent)
        com.sc.biap.data.InviteLink.take(this, intent.takeIf { savedInstanceState == null })

        Firebase.initialize(this)
        useLocalFirebaseIfAsked()

        // Provider is chosen by build variant via source sets (src/debug, src/release),
        // not by a runtime flag. See AppCheckInit.kt in each variant.
        installAppCheck(this)

        // Gate the catalogue behind the device lock. No-ops on a device with no biometric
        // and no PIN, rather than making the data unreachable.
        AppLock.install(this)

        // Read before the first composition, so the app does not paint one theme and then
        // flip to another a frame later.
        ThemePreference.load(this)
        com.sc.biap.data.StockLevel.load(this)
        com.sc.biap.data.HouseSizes.load(this)

        auth = Firebase.auth

        // Monday stock reminder: scheduled once, kept (not reset) on every later launch.
        WeeklyReminder.sync(this)
        com.sc.biap.update.AppUpdater.openedThisProcess = true
        com.sc.biap.update.AppUpdater.schedule(this)
        lifecycleScope.launch { runCatching { WidgetSnapshots.publishPreviews(applicationContext) } }

        setContent {
            BiapTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BiometricGate {
                        BiapApp(
                            auth = auth,
                            activity = this
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BiapApp(
    auth: FirebaseAuth,
    activity: Activity
) {
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    LaunchedEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        auth.addAuthStateListener(listener)
    }

    if (currentUser != null) {
        // Authenticated: hand off to the restored app. MainScreen's own profile
        // menu owns in-app sign-out (Drive/AuthManager); Firebase sign-out is
        // reached from there too.
        // Only an active member of the company reaches the catalogue.
        com.sc.biap.update.UpdateGate { com.sc.biap.ui.auth.CompanyGate { MainNavigation() } }
    } else {
        FirstContent.Ready()
        AuthNavigationScreen(
            auth = auth,
            activity = activity
        )
    }
}

@Composable
fun AuthNavigationScreen(
    auth: FirebaseAuth,
    activity: Activity
) {
    var authMethod by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = authMethod != null) { authMethod = null }

    when (authMethod) {
        "email" -> EmailAuthScreen(
            auth = auth,
            onBack = { authMethod = null }
        )

        "phone" -> PhoneAuthScreen(
            auth = auth,
            activity = activity,
            onBack = { authMethod = null }
        )

        "google" -> GoogleSignInScreen(
            auth = auth,
            onBack = { authMethod = null }
        )

        else -> AuthChoiceScreen(
            showEmail = remember {
                (activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
                    java.io.File(activity.filesDir, "use_emulators").exists()
            },
            onEmailSelected = { authMethod = "email" },
            onPhoneSelected = { authMethod = "phone" },
            onGoogleSelected = { authMethod = "google" }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmailAuthScreen(
    auth: FirebaseAuth,
    onBack: () -> Unit
) {
    val emailField = rememberTextFieldState()
    val passwordField = rememberTextFieldState()
    val email = emailField.text.toString()
    val password = passwordField.text.toString()
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var isSignUp by rememberSaveable { mutableStateOf(false) }

    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = if (isSignUp) "Create account" else "Sign in",
            loadingLabel = if (isSignUp) "Creating…" else "Signing in…",
            isLoading = isLoading,
            enabled = true,
            onClick = {
                if (email.isBlank() || password.isBlank()) {
                    errorMessage = "Email and password required"
                    return@AuthPrimaryAction
                }

                isLoading = true
                errorMessage = ""

                val alreadySignedIn = auth.currentUser != null
                when {
                    // Adding an email address to the account already in use. Creating one
                    // here instead would strand the user on a second, empty account.
                    alreadySignedIn -> {
                        AccountLinker.signInOrLink(
                            auth,
                            EmailAuthProvider.getCredential(email, password)
                        ) { error ->
                            errorMessage = error ?: ""
                            if (error != null) isLoading = false
                        }
                    }

                    isSignUp -> auth.createUserWithEmailAndPassword(email, password)
                        .addOnFailureListener { e ->
                            Log.w("EmailSignIn", "create account failed", e)
                            errorMessage = AccountLinker.plainReason(e, "Could not create the account. Try again")
                            isLoading = false
                        }

                    else -> auth.signInWithEmailAndPassword(email, password)
                        .addOnFailureListener { e ->
                            Log.w("EmailSignIn", "sign-in failed", e)
                            errorMessage = AccountLinker.plainReason(e, "Sign-in failed. Check your connection and try again")
                            isLoading = false
                        }
                }
            }
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Base))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isSignUp) "Already registered?" else "No account yet?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                shapes = ButtonDefaults.shapes(),
                onClick = { isSignUp = !isSignUp },
                enabled = !isLoading
            ) {
                Text(if (isSignUp) "Sign in" else "Create account")
            }
        }
    }) {
        AuthBackButton(onBack = onBack)

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        AuthTitle(
            title = if (isSignUp) "Create account" else "Sign in",
            supporting = if (isSignUp) {
                "Your admin still decides what you can see"
            } else {
                "Use the address your admin registered"
            }
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        AuthField(
            state = emailField,
            label = "Email",
            required = true,
            isError = errorMessage.isNotEmpty(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        AuthField(
            state = passwordField,
            label = "Password",
            required = true,
            isError = errorMessage.isNotEmpty(),
            secure = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
        )

        if (errorMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(AtelierSpacing.Cozy))
            AuthErrorLine(errorMessage)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PhoneAuthScreen(
    auth: FirebaseAuth,
    activity: Activity,
    onBack: () -> Unit
) {
    // The dial code is a separate field with the local one already filled in. Retyping
    // "+91" on every attempt is pure friction, and pre-filling the whole field instead
    // would leave the caret sitting in front of it half the time.
    val dialCodeField = rememberTextFieldState("+91")
    val localNumberField = rememberTextFieldState()
    var phoneNumber by rememberSaveable { mutableStateOf("") }
    val otpField = rememberTextFieldState()
    val dialCode = dialCodeField.text.toString()
    val localNumber = localNumberField.text.toString()
    val otpCode = otpField.text.toString()
    var otpSent by rememberSaveable { mutableStateOf(false) }
    var verificationId by rememberSaveable { mutableStateOf("") }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    // Which of the two waits on the code screen is running, so its button says the right one.
    var resending by remember { mutableStateOf(false) }
    // Seconds before the code may be asked for again: the first one is usually just slow.
    var waitSeconds by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(waitSeconds) {
        if (waitSeconds > 0) {
            delay(1_000L)
            waitSeconds--
        }
    }

    /**
     * Held while the reCAPTCHA challenge is in front of us.
     *
     * Phone verification hands the screen to a browser tab, which is indistinguishable from
     * the user leaving BIAP - so the app lock arms itself, and on return the fingerprint
     * prompt replaces this screen, taking the pending verification down with it. The Google
     * sign-in path already brackets its picker this way; this path never did, which is why
     * it hung rather than failed.
     */
    var lockHeld by remember { mutableStateOf(false) }

    fun releaseLock() {
        if (lockHeld) {
            AppLock.endTrustedFlow()
            lockHeld = false
        }
    }

    // Google's Phone Number Hint: the SIM's own numbers, picked instead of typed. No
    // permission, and the number is still proved by the SMS code.
    val pickNumber = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        AppLock.endTrustedFlow()
        runCatching { Identity.getSignInClient(activity).getPhoneNumberFromIntent(result.data) }.onSuccess {
            val (code, local) = com.sc.biap.data.splitPhone(it, dialCodeField.text.toString())
            dialCodeField.setTextAndPlaceCursorAtEnd(code)
            localNumberField.setTextAndPlaceCursorAtEnd(local)
        }
    }
    fun offerNumbers() {
        Identity.getSignInClient(activity)
            .getPhoneNumberHintIntent(GetPhoneNumberHintIntentRequest.builder().build())
            .addOnSuccessListener {
                AppLock.beginTrustedFlow()
                pickNumber.launch(IntentSenderRequest.Builder(it.intentSender).build())
            }
            .addOnFailureListener { errorMessage = "This phone offers no number. Type it instead." }
    }

    // A request that never comes back must not leave the button dead forever.
    //
    // Every path Firebase tells us about clears isLoading, but "tells us about" is the weak
    // part: if the challenge is dismissed, or the tab never redirects back, no callback
    // arrives at all and the spinner runs until the app is killed. Not hypothetical - it is
    // what stranded this screen.
    //
    // 90 seconds because someone may genuinely be solving a reCAPTCHA and must not have it
    // cancelled from under them, and because Firebase gives itself 120, so control comes
    // back before its own timeout would.
    LaunchedEffect(isLoading) {
        if (!isLoading) return@LaunchedEffect
        delay(STALLED_REQUEST_MS)
        releaseLock()
        isLoading = false
        errorMessage = "That took too long. Check your connection and try again."
    }

    BackHandler(enabled = otpSent) {
        otpSent = false
        errorMessage = ""
    }

    /** Texts a code to [phoneNumber]. [again] asks for another one from the code screen. */
    fun sendCode(again: Boolean) {
        isLoading = true
        resending = again
        errorMessage = ""

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: com.google.firebase.auth.PhoneAuthCredential) {
                releaseLock()
                isLoading = false
                // Links to the account already in use rather than switching to a
                // separate phone-only account with its own empty catalogue.
                AccountLinker.signInOrLink(auth, credential) { error ->
                    errorMessage = error ?: ""
                }
            }

            override fun onVerificationFailed(e: com.google.firebase.FirebaseException) {
                // The real reason, for diagnosis: the sentence shown below is a summary.
                android.util.Log.w("PhoneAuth", "verification failed", e)
                releaseLock()
                isLoading = false
                errorMessage = when {
                    e.message?.contains("reCAPTCHA") == true ->
                        "Google could not verify this phone. Try again, or sign in with Google."

                    e.message?.contains("quota") == true ->
                        "Today's text codes are used up. Sign in with Google, or try again tomorrow."

                    e.message?.contains("appVerification") == true ->
                        "This copy of BIAP could not be checked. Update the app, or sign in with Google."

                    else -> "Could not verify the number. Check your connection and try again."
                }
            }

            override fun onCodeSent(
                newVerificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                releaseLock()
                verificationId = newVerificationId
                resendToken = token
                waitSeconds = RESEND_WAIT_SECONDS
                otpField.clearText() // a new code replaces the old one
                otpSent = true
                isLoading = false
                errorMessage = ""
            }

            override fun onCodeAutoRetrievalTimeOut(id: String) {
                // The SMS auto-reader gave up. Harmless by itself - the code can
                // still be typed - but if a spinner is somehow still running at
                // this point, nothing further is coming, so release the button.
                releaseLock()
                isLoading = false
            }
        }

        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(120L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .apply { if (again) resendToken?.let { setForceResendingToken(it) } }
            .build()

        // Claimed BEFORE the call, because the browser tab can appear before it
        // returns. Every callback above releases it, as does the stall watchdog.
        AppLock.beginTrustedFlow()
        lockHeld = true

        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    AuthScaffold(actions = {
        if (!otpSent) {
            AuthPrimaryAction(
                label = "Send code",
                loadingLabel = "Sending…",
                isLoading = isLoading,
                enabled = true,
                onClick = {
                    // Built here rather than trusted from the field: people paste numbers
                    // with spaces, dashes and a leading 0, and all three are recoverable.
                    val code = dialCode.filter { it.isDigit() }
                    val local = localNumber.filter { it.isDigit() }.trimStart('0')
                    val e164 = "+$code$local"

                    if (local.isBlank()) {
                        errorMessage = "Phone number required"
                        return@AuthPrimaryAction
                    }
                    if (!e164.matches(Regex("^\\+\\d{1,3}\\d{6,14}$"))) {
                        errorMessage = "That number does not look right. Check the digits."
                        return@AuthPrimaryAction
                    }
                    phoneNumber = e164

                    sendCode(again = false)
                }
            )
        } else {
            AuthPrimaryAction(
                label = "Verify",
                loadingLabel = if (resending) "Sending…" else "Verifying…",
                isLoading = isLoading,
                enabled = true,
                onClick = {
                    if (otpCode.isBlank() || otpCode.length != 6) {
                        errorMessage = "Enter the 6-digit code"
                        return@AuthPrimaryAction
                    }

                    isLoading = true
                    resending = false
                    errorMessage = ""

                    val credential = PhoneAuthProvider.getCredential(verificationId, otpCode)
                    AccountLinker.signInOrLink(auth, credential) { error ->
                        // A wrong code and an already-taken number are different problems and
                        // need different wording, so the reason is reported rather than
                        // flattened into "Invalid OTP".
                        errorMessage = error ?: ""
                        if (error != null) isLoading = false
                    }
                }
            )

            Spacer(modifier = Modifier.height(AtelierSpacing.Compact))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = { sendCode(again = true) },
                    enabled = !isLoading && waitSeconds == 0
                ) {
                    Text(if (waitSeconds > 0) "Send code again in $waitSeconds s" else "Send code again")
                }
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        otpSent = false
                        errorMessage = ""
                    },
                    enabled = !isLoading
                ) {
                    Text("Use a different number")
                }
            }
        }
    }) {
        // Back steps out of the code screen first, not straight out of sign-in - a mistyped
        // number is the common case and re-sending an SMS to correct it is not free.
        AuthBackButton(
            onBack = if (otpSent) {
                (
                    {
                        otpSent = false
                        errorMessage = ""
                    }
                    )
            } else {
                onBack
            }
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        if (!otpSent) {
            AuthTitle(
                title = "Your number",
                supporting = "We send a 6-digit code by SMS"
            )

            Spacer(modifier = Modifier.height(AtelierSpacing.Large))

            Row(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                AuthField(
                    state = dialCodeField,
                    // Always exactly one leading '+', then digits.
                    inputTransformation = filterInput(InputFilters::dialCode),
                    label = "Code",
                    isError = errorMessage.isNotEmpty(),
                    modifier = Modifier.width(DialCodeWidth),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next)
                )
                AuthField(
                    state = localNumberField,
                    inputTransformation = filterInput { InputFilters.digitsTruncated(it, 14) },
                    label = "Phone number",
                    required = true,
                    isError = errorMessage.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done)
                )
            }

            TextButton(shapes = ButtonDefaults.shapes(), onClick = ::offerNumbers, enabled = !isLoading) {
                Text("Use this phone's number")
            }

            if (errorMessage.isNotEmpty()) {
                Spacer(modifier = Modifier.height(AtelierSpacing.Base))
                AuthErrorLine(errorMessage)
            }
        } else {
            AuthTitle(
                title = "Enter code",
                supporting = "Sent to $phoneNumber"
            )

            Spacer(modifier = Modifier.height(AtelierSpacing.Double))

            // The six cells ARE the field: a real text field sits underneath with its own
            // rendering suppressed, so the platform keyboard and SMS autofill still work.
            val otpFocus = remember { FocusRequester() }
            BasicTextField(
                state = otpField,
                inputTransformation = filterInput { InputFilters.digitsUpTo(it, 6) },
                lineLimits = TextFieldLineLimits.SingleLine,
                enabled = !isLoading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                cursorBrush = SolidColor(Color.Transparent),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "6-digit code" }
                    .focusRequester(otpFocus),
                decorator = { innerTextField ->
                    Box {
                        // Only drawn: the field itself reads out what is typed.
                        Row(
                            modifier = Modifier.clearAndSetSemantics { },
                            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
                        ) {
                            repeat(6) { index ->
                                OtpCell(
                                    digit = otpCode.getOrNull(index),
                                    isNext = index == otpCode.length,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        // The real field must be composed for the keyboard and SMS autofill,
                        // but the cells above are what is seen.
                        Box(Modifier.matchParentSize().alpha(0f)) { innerTextField() }
                    }
                }
            )
            LaunchedEffect(Unit) { otpFocus.requestFocus() }

            if (errorMessage.isNotEmpty()) {
                Spacer(modifier = Modifier.height(AtelierSpacing.Base))
                AuthErrorLine(errorMessage)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GoogleSignInScreen(
    auth: FirebaseAuth,
    onBack: () -> Unit
) {
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    val activityContext = LocalContext.current
    val scope = rememberCoroutineScope()

    // The same AuthManager Drive sync reads, so this Google account backs up without a
    // second picker. Drive consent itself is asked for on the first sync.
    fun signIn() {
        isLoading = true
        errorMessage = ""
        scope.launch {
            AppLock.beginTrustedFlow()
            try {
                val authManager = DefaultDataRepository.getInstance(activityContext).authManager
                val result = authManager.signInWithGoogle(activityContext)
                val credential = GoogleAuthProvider.getCredential(result.idToken, null)
                AccountLinker.signInOrLink(auth, credential) { error ->
                    errorMessage = error ?: ""
                    if (error != null) isLoading = false
                }
            } catch (e: GetCredentialCancellationException) {
                errorMessage = "Sign-in cancelled"
                isLoading = false
            } catch (e: NoGoogleAccountException) {
                errorMessage = e.message.orEmpty()
                isLoading = false
            } catch (e: Exception) {
                Log.w("GoogleSignInScreen", "Google sign-in failed", e)
                errorMessage = "Sign-in failed"
                isLoading = false
            } finally {
                AppLock.endTrustedFlow()
            }
        }
    }

    AuthScaffold(actions = {
        AuthPrimaryAction(
            label = "Continue with Google",
            loadingLabel = "Opening…",
            isLoading = isLoading,
            enabled = true,
            onClick = { signIn() }
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Cozy))

        Text(
            "What you can see is set by your role in the company",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }) {
        AuthBackButton(onBack = onBack)

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        // Google's mark keeps its own brand colour; the badge behind it takes the theme.
        Box(
            modifier = Modifier
                .size(GoogleBadgeSize)
                .clip(MaterialShapes.Sunny.toShape())
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "G",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = Color(0xFF4285F4)
            )
        }

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        AuthTitle(
            title = "Continue with Google",
            supporting = "Use the Google account your invite was sent to"
        )

        Spacer(modifier = Modifier.height(AtelierSpacing.Large))

        // Say what is actually granted before the picker opens, not after.
        AuthInfoCard(
            title = "Your identity",
            body = "Name and email, used to recognise you across devices"
        )
        Spacer(modifier = Modifier.height(AtelierSpacing.Cozy))
        AuthInfoCard(
            title = "No password",
            body = "Google confirms it is you. If you ever lose access, your Owner or Admin can re-invite you.",
            highlighted = true
        )
        Spacer(modifier = Modifier.height(AtelierSpacing.Cozy))
        AuthInfoCard(
            title = "Nothing is shared",
            body = "No contacts, no posting, no access to your other files"
        )

        if (errorMessage.isNotEmpty()) {
            Spacer(modifier = Modifier.height(AtelierSpacing.Base))
            AuthErrorLine(errorMessage)
        }
    }
}

// The placeholder HomeScreen and the stub BiapTheme that lived here were removed:
// both are superseded by the restored app (MainScreen + com.sc.biap.theme.BiapTheme).
