package com.sc.biap.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.sc.biap.data.AccessLevel
import com.sc.biap.data.company.capsFor

/**
 * The signed-in person's role, for every screen to ask what to show.
 *
 * Provided once by CompanyGate. Hiding here is a courtesy - the data a role may not see
 * never reaches the phone at all (firestore.rules, storage.rules), and the server refuses
 * any change a role may not make. These only keep the screens from offering it.
 */
val LocalRole = staticCompositionLocalOf { AccessLevel.VIEWER }

/** Whether this is a buyer shop, which has no workshop, karigars or batch costs. */
val LocalIsShop = staticCompositionLocalOf { false }

@Composable @ReadOnlyComposable
fun isShop() = LocalIsShop.current

@Composable @ReadOnlyComposable
fun seesPrices() = LocalRole.current.canSeePrices

@Composable @ReadOnlyComposable
fun seesWorkshop() = capsFor(LocalRole.current, LocalIsShop.current).seeWorkshop

@Composable @ReadOnlyComposable
fun seesBatchCosts() = capsFor(LocalRole.current, LocalIsShop.current).batchCosts

@Composable @ReadOnlyComposable
fun canShare() = LocalRole.current.canShare

@Composable @ReadOnlyComposable
fun editsCatalogue() = LocalRole.current.canEditCatalogue

@Composable @ReadOnlyComposable
fun managesBusiness() = LocalRole.current.canManageAccess
