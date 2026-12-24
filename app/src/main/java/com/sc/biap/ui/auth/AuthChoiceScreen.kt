/**
 * @file AuthChoiceScreen.kt
 * @description The way in — three routes, deliberately unequal.
 *
 * Redesigned from the Material 3 Expressive spec produced in Lovable.
 *
 * WHAT MAKES IT EXPRESSIVE, RATHER THAN JUST ROUNDER:
 *   The previous version was three identical full-width buttons stacked in a column. Three
 *   equal options give a person no help at all - they have to read every one before
 *   choosing. Expressive says a screen should have ONE saturated moment surrounded by
 *   tonal siblings, so email gets a filled primary panel and the other two share a bento
 *   pair in container tones. The hierarchy does the deciding.
 *
 *   Colour comes entirely from Material roles, never fixed values, because the palette is
 *   generated from the device wallpaper at runtime and any hex written here would be wrong
 *   on every phone but one.
 *
 *   Shapes come from MaterialShapes rather than rounded rectangles - Sunny behind the
 *   mark, Flower behind the phone glyph. That shape vocabulary is a large part of what
 *   makes the language recognisable.
 */
package com.sc.biap.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.BiapMark

// Spec geometry from the design. Intrinsic sizes, so they stay literal rather than being
// forced onto the spacing scale.
private val IdentityBadge = 88.dp
private val MarkInBadge = 44.dp
private val HeroHeight = 116.dp
private val HeroChevron = 56.dp
private val TileHeight = 176.dp
private val TileGlyph = 52.dp
private val GlyphIconSize = 24.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AuthChoiceScreen(
    onEmailSelected: () -> Unit,
    onPhoneSelected: () -> Unit,
    onGoogleSelected: () -> Unit,
    modifier: Modifier = Modifier,
    /** Email and password exist only for the test emulator; real people never see them. */
    showEmail: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme

    AuthScaffold(modifier = modifier) {
        // --- identity ------------------------------------------------------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(IdentityBadge)
                    .clip(MaterialShapes.Sunny.toShape())
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                BiapMark(
                    size = MarkInBadge,
                    color = scheme.onPrimaryContainer,
                    showNodes = false,
                    description = null
                )
            }

            Spacer(Modifier.size(AtelierSpacing.Large))

            Column {
                Text(
                    text = "BIAP",
                    style = MaterialTheme.typography.displaySmallEmphasized,
                    color = scheme.onSurface
                )
                Text(
                    text = "Atelier operations",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(AtelierSpacing.Double))

        val opened by com.sc.biap.data.InviteLink.opened.collectAsState()
        Text(
            text = if (opened != 0L) "Sign in to\naccept your invite" else "Sign in to\nthe workshop",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = scheme.onSurface
        )

        Spacer(Modifier.height(AtelierSpacing.Large))

        // --- the one saturated moment --------------------------------------
        Card(
            onClick = onGoogleSelected,
            shape = AtelierShapes.CornerExtraLarge,
            colors = CardDefaults.cardColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
            modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = HeroHeight)
                    .padding(AtelierSpacing.Large),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recommended",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onPrimary
                    )
                    Text(
                        text = "Continue with Google",
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        color = scheme.onPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .size(HeroChevron)
                        .clip(CircleShape)
                        .background(scheme.onPrimary.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = scheme.onPrimary
                    )
                }
            }
        }

        Spacer(Modifier.height(AtelierSpacing.Base))

        // --- the other way in ----------------------------------------------
        ChoiceTile(
            title = "Phone number",
            supporting = "Get a one-time code by SMS",
            container = scheme.tertiaryContainer,
            onContainer = scheme.onTertiaryContainer,
            glyphBackground = scheme.surfaceContainerLowest,
            glyphShape = MaterialShapes.Flower.toShape(),
            onClick = onPhoneSelected,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                Icons.Default.Phone,
                contentDescription = null,
                tint = scheme.onTertiaryContainer,
                modifier = Modifier.size(GlyphIconSize)
            )
        }

        Spacer(Modifier.height(AtelierSpacing.Large))
        Text(
            text = "Use the Google account or phone number your invite was sent to. There is no password to remember.",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        // Always here, signed in or not: if a version ever breaks sign-in, the updater
        // (which needs a signed-in person) cannot fix it, but this link can.
        val links = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.TextButton(shapes = ButtonDefaults.shapes(), onClick = { links.openUri(com.sc.biap.data.InviteStore.DOWNLOAD_LINK) }) {
            Text("Get the latest version")
        }
        if (showEmail) {
            androidx.compose.material3.TextButton(shapes = ButtonDefaults.shapes(), onClick = onEmailSelected) {
                Text("Email (test accounts only)")
            }
        }
    }
}

@Composable
private fun ChoiceTile(
    title: String,
    supporting: String,
    container: Color,
    onContainer: Color,
    glyphBackground: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyphShape: androidx.compose.ui.graphics.Shape = CircleShape,
    glyph: @Composable () -> Unit
) {
    Card(
        onClick = onClick,
        shape = AtelierShapes.CornerExtraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        modifier = modifier.semantics { role = Role.Button }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = TileHeight)
                .padding(AtelierSpacing.Large),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(TileGlyph)
                    .clip(glyphShape)
                    .background(glyphBackground),
                contentAlignment = Alignment.Center
            ) { glyph() }

            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = onContainer
                )
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = onContainer,
                    textAlign = TextAlign.Start
                )
            }
        }
    }
}
