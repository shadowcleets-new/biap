/**
 * @file ShopSettings.kt
 * @description Settings > Your shop: the shop's name and the sizes it makes, and leaving the
 *   shop. Only a buyer shop sees it; the main company sets its sizes from the Workshop tab.
 */
package com.sc.biap.ui.settings

// #region Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.HouseSizes
import com.sc.biap.data.company.CompanyRoot
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.LocalRole
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.auth.AuthField
import com.sc.biap.ui.auth.rememberBoundFieldState
import com.sc.biap.ui.components.LeaveShopDialog
import com.sc.biap.util.SizeUtils
// #endregion

private const val NAME_LINES = 3

// #region Section
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ShopSettings(onSizes: () -> Unit) {
    val shop = remember { FirebaseFirestore.getInstance().document(CompanyRoot.companyDoc()) }
    var saved by remember { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(shop) {
        val listener = shop.addSnapshotListener { s, _ -> saved = s?.getString("name") ?: saved }
        onDispose { listener.remove() }
    }
    val name = typed ?: saved

    var failed by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        // The server lets only an Owner rename the shop.
        if (LocalRole.current == AccessLevel.OWNER) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                AuthField(
                    rememberBoundFieldState(name) { typed = it.replace('\n', ' ') },
                    "Shop name",
                    modifier = Modifier.weight(1f),
                    // Wraps, so a long name or large text is never cut.
                    maxLines = NAME_LINES,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                )
                Button(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        failed = ""
                        val attempted = name.trim()
                        rename(shop, attempted) {
                            typed = attempted
                            failed = "Couldn't rename the shop. Try again."
                        }
                        typed = null
                    },
                    enabled = name.isNotBlank() && name.trim() != saved
                ) { Text("Save") }
            }
        }
        AuthErrorLine(failed)
        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = onSizes, modifier = Modifier.fillMaxWidth()) {
            Text("Sizes you stock: " + HouseSizes.sizes.joinToString(", ") { SizeUtils.label(it) })
        }
    }
}

/**
 * The shop's name, here and on each supplier's buyer list, in one batch.
 * Not awaited: offline, Firestore keeps the change and sends it later.
 */
private fun rename(shop: DocumentReference, name: String, onFailed: () -> Unit) {
    val db = shop.firestore
    shop.collection("suppliers").get().addOnSuccessListener { suppliers ->
        val batch = db.batch().update(shop, "name", name)
        suppliers.forEach { batch.update(db.document("companies/${it.id}/buyers/${shop.id}"), "name", name) }
        batch.commit().addOnFailureListener { onFailed() }
    }.addOnFailureListener { onFailed() }
}
// #endregion

// #region Leaving
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LeaveShop() {
    var asking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    if (asking) LeaveShopDialog(onDismiss = { asking = false }, onFailed = { error = it })
    Column(verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Leave this shop")
        }
        AuthErrorLine(error)
    }
}
// #endregion
