/**
 * @file AuthPieces.kt
 * @description Shared parts of the sign-in flow, from the Material 3 Expressive spec.
 *
 * All three sign-in screens use the same field, the same error line and the same primary
 * action, so they live here once. Every colour is a Material ROLE - the palette is
 * generated from the device wallpaper at runtime, so a literal written here would be
 * wrong on every phone but one.
 */
package com.sc.biap.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import kotlinx.coroutines.flow.drop

/** Filled containers, not outlined boxes. A minimum, so larger text can grow the field. */
private val FieldMinHeight = 72.dp

// Material's medium button height.
private val ActionHeight = ButtonDefaults.MediumContainerHeight
private val ActionSpinnerSize = 24.dp
private val OtpCellHeight = 80.dp
private const val DISABLED_ALPHA = 0.38f

/**
 * Beyond this the layout stops stretching and centres instead.
 *
 * A sign-in form spread across the full width of a tablet is unreadable - the eye has to
 * travel the whole screen for a two-field form.
 */
private val ContentMaxWidth = 560.dp

/**
 * The frame every sign-in screen sits in.
 *
 * THREE PROBLEMS IT SOLVES, ALL OF THEM SIZE PROBLEMS:
 *
 *  1. INSETS. The app draws edge to edge, so without this the first element sits under the
 *     status bar and the back button is physically unreachable. safeDrawingPadding keeps
 *     content clear of the status bar, the gesture bar and any camera cutout, whatever
 *     shape the device is. It also covers the keyboard, so an open keyboard shrinks the
 *     viewport rather than hiding the button behind it.
 *
 *  2. SHORT SCREENS. Content taller than the display scrolls instead of being cut off. On
 *     a 5.7" phone the code screen would otherwise lose its action button off the bottom.
 *
 *  3. TALL SCREENS. [actions] stay pinned to the bottom rather than floating in the middle
 *     of a 6.8" display, so the same screen reads the same way on every device.
 *
 * The mechanism is a scrollable column with a minimum height of one viewport: when content
 * is short there is spare height and SpaceBetween pushes the actions down; when content is
 * tall there is none and the column simply scrolls.
 */
@Composable
fun AuthScaffold(
    modifier: Modifier = Modifier,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .safeDrawingPadding()
    ) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight)
                .padding(horizontal = AtelierSpacing.Large)
                .padding(top = AtelierSpacing.Base, bottom = AtelierSpacing.Double),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column { content() }
            if (actions != null) Column { actions() }
        }
    }
}

@Composable
fun AuthBackButton(onBack: () -> Unit) {
    IconButton(
        onClick = onBack,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

/** The big screen title. displayLarge is the point - type is the hero in this language. */
@Composable
fun AuthTitle(title: String, supporting: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.displaySmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(AtelierSpacing.Compact))
        Text(
            text = supporting,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** An [AuthField] state for a value held elsewhere, such as in a view model. */
@Composable
fun rememberBoundFieldState(value: String, onChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(value)
    val latest by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(value) { if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value) }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { if (it != latest) change(it) } }
    return state
}

/**
 * A filled field, not an outlined one.
 *
 * Expressive fills its inputs from the surface container roles and drops the border
 * entirely; an outline here would read as the old language regardless of the radius.
 *
 * BUILT FROM PARTS RATHER THAN USING TextField:
 *   Material's filled TextField reserves a band at the top for its floating label and sizes
 *   the value at bodyLarge. Dropped into a fixed-height container that leaves the value
 *   sitting high in the pill and looking small - which is exactly how it looked against the
 *   design, where the value is the hero of the field and the caption sits quietly above it.
 *
 *   Since the label here never floats (it is always a caption, never a placeholder) there is
 *   nothing to animate, so a caption stacked over a BasicTextField gives the design directly
 *   and centres the pair in the pill. The value keeps a heading-weight style so the number
 *   stays the thing the eye lands on.
 */
@Composable
fun AuthField(
    state: TextFieldState,
    label: String,
    // Full width unless a caller needs otherwise - the country-code field sits in a Row and
    // asks for a fixed width, so this cannot be forced inside.
    modifier: Modifier = Modifier.fillMaxWidth(),
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    inputTransformation: InputTransformation? = null,
    // Hides the text (passwords), with a button to look at it unless [trailingIcon] takes the place.
    secure: Boolean = false,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    /** Says so in the label. */
    required: Boolean = false,
    /** Shown before and after the value, e.g. "₹" or "pieces". */
    prefix: String? = null,
    suffix: String? = null,
    /** A hint under the field. */
    supportingText: String? = null,
    /** More than 1 for notes; the field then grows with its text. */
    maxLines: Int = 1,
    onKeyboardAction: KeyboardActionHandler? = null,
    /** surfaceContainerHighest inside a sheet or dialog, which is already High. */
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    /** What a screen reader says is wrong, when [isError]. */
    errorText: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    // A note is read as sentences; anything on one line is the hero of its field.
    val typed = if (maxLines > 1) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLargeEmphasized
    val textStyle = typed.copy(
        color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = DISABLED_ALPHA)
    )
    // The label and padding are part of the box, so a tap on them types into it too.
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Never kept: a turned or reopened screen hides the text again.
    var shown by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(enabled) {
                    if (enabled) {
                        detectTapGestures {
                            focus.requestFocus()
                            keyboard?.show()
                        }
                    }
                }
                .heightIn(min = FieldMinHeight)
                .background(container, AtelierShapes.CornerMedium)
                .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Cozy),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
        ) {
            // The label sits inside the box itself, so a screen reader says it with the text.
            val box: @Composable (@Composable () -> Unit) -> Unit = { input ->
                Column {
                    Text(
                        text = if (required) "$label (required)" else label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isError) scheme.error else scheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (prefix != null) {
                            Text(prefix, style = textStyle, modifier = Modifier.padding(end = AtelierSpacing.Micro))
                        }
                        Box(Modifier.weight(1f), propagateMinConstraints = true) { input() }
                        if (suffix != null) {
                            // Quieter than the value, so a unit never reads as something typed.
                            Text(
                                suffix,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = AtelierSpacing.Micro)
                            )
                        }
                    }
                }
            }
            val inputModifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .semantics(mergeDescendants = true) { if (isError) error(errorText ?: "Check this field") }
            if (secure) {
                BasicSecureTextField(
                    state = state,
                    enabled = enabled,
                    keyboardOptions = keyboardOptions,
                    onKeyboardAction = onKeyboardAction,
                    inputTransformation = inputTransformation,
                    textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.System,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(scheme.primary),
                    decorator = { inner -> box(inner) },
                    modifier = inputModifier
                )
            } else {
                BasicTextField(
                    state = state,
                    enabled = enabled,
                    lineLimits = if (maxLines == 1) {
                        TextFieldLineLimits.SingleLine
                    } else {
                        TextFieldLineLimits.MultiLine(maxHeightInLines = maxLines)
                    },
                    keyboardOptions = keyboardOptions,
                    onKeyboardAction = onKeyboardAction,
                    inputTransformation = inputTransformation,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(scheme.primary),
                    decorator = { inner -> box(inner) },
                    modifier = inputModifier
                )
            }
            if (secure && trailingIcon == null) {
                IconButton(onClick = { shown = !shown }, enabled = enabled) {
                    Icon(
                        if (shown) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = (if (shown) "Hide " else "Show ") + label.replaceFirstChar { it.lowercase() }
                    )
                }
            }
            trailingIcon?.invoke()
        }
        if (supportingText != null) {
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AtelierSpacing.Base)
            )
        }
    }
}

/**
 * Errors sit in a filled errorContainer pill rather than as red text under a field.
 *
 * A tonal container is readable at a glance and survives being surrounded by other
 * containers, which loose red text on a coloured surface does not.
 */
@Composable
fun AuthErrorLine(message: String, modifier: Modifier = Modifier) {
    if (message.isBlank()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, AtelierShapes.CornerMedium)
            .padding(horizontal = AtelierSpacing.Base, vertical = AtelierSpacing.Cozy)
            // Read out when it appears, without waiting for the person to find it.
            .semantics {
                liveRegion = LiveRegionMode.Polite
                error(message)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer
        )
    }
}

/**
 * The primary action: a full-width stadium that shows its own progress.
 *
 * The spinner replaces the label rather than sitting beside it, so the button never
 * changes width mid-press.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AuthPrimaryAction(
    label: String,
    loadingLabel: String,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null
) {
    Button(
        onClick = onClick,
        enabled = enabled && !isLoading,
        shapes = ButtonDefaults.shapes(shape = CircleShape),
        contentPadding = ButtonDefaults.contentPaddingFor(ActionHeight),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = ActionHeight)
    ) {
        if (isLoading) {
            LoadingIndicator(
                modifier = Modifier.size(ActionSpinnerSize),
                color = MaterialTheme.colorScheme.onPrimary
            )
            Spacer(Modifier.size(AtelierSpacing.Cozy))
            Text(loadingLabel, style = MaterialTheme.typography.titleMedium)
        } else {
            if (leading != null) {
                leading()
                Spacer(Modifier.size(AtelierSpacing.Cozy))
            }
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * A tonal information card, used for the Google consent list.
 *
 * [highlighted] lifts one row into tertiaryContainer - the consequential grant deserves
 * to look different from the reassuring ones.
 */
@Composable
fun AuthInfoCard(
    title: String,
    body: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (highlighted) scheme.tertiaryContainer else scheme.surfaceContainerHigh
    val onContainer = if (highlighted) scheme.onTertiaryContainer else scheme.onSurface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(container, AtelierShapes.CornerLarge)
            .padding(AtelierSpacing.Base),
        verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Micro)
    ) {
        Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = onContainer)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = onContainer
        )
    }
}

/** One OTP digit cell. Filled when it holds a digit, outlined-empty when it does not. */
@Composable
fun OtpCell(digit: Char?, isNext: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val filled = digit != null
    Box(
        modifier = modifier
            .heightIn(min = OtpCellHeight)
            .background(
                if (filled) scheme.primaryContainer else scheme.surfaceContainerHigh,
                AtelierShapes.CornerMedium
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = digit?.toString() ?: if (isNext) "|" else "",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = if (filled) scheme.onPrimaryContainer else scheme.primary
        )
    }
}
