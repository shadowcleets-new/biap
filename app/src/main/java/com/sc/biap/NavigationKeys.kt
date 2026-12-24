package com.sc.biap

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

@Serializable data object AddDesign : NavKey

/** Find designs by photo: one or many garments per photo, archived designs included. */
@Serializable data object FindByPhoto : NavKey

/**
 * [focusSize] opens the design scrolled to and highlighting one size row.
 *
 * Null means "just open it". Set when a size cell in the catalogue is tapped, so the answer to
 * "why is XL out?" is one tap away rather than a scroll and a hunt.
 */
@Serializable data class DesignDetail(
    val designId: String,
    val focusSize: String? = null,
    /** Opens straight into edit mode, used for a design just duplicated. */
    val startEditing: Boolean = false,
    /** Opens that size's stock sheet on arrival, used when a size label is scanned. */
    val openSize: String? = null,
    /** Said once on arrival, after typed details were added to this design. */
    val notice: String? = null
) : NavKey

/**
 * Picking pieces off the catalogue to make an order.
 *
 * [orderId] null means a new one. Set, it opens that order already filled in and saves back
 * over it - editing an order IS picking pieces, so it is the same screen rather than a second,
 * worse copy of the same controls.
 */
@Serializable data class NewOrder(
    val orderId: String? = null,
    /** Start a new order filled from this earlier one ("Order again"). */
    val repeatOf: String? = null
) : NavKey

@Serializable data object Profile : NavKey

@Serializable data object AccessManagement : NavKey

@Serializable data object MoveCompany : NavKey

@Serializable data object Buyers : NavKey

@Serializable data object Settings : NavKey

/** Settings › Archived designs. */
@Serializable data object ArchivedDesigns : NavKey

@Serializable data object RecycleBin : NavKey

/** Settings › Possible duplicates: saved designs that may be the same one. */
@Serializable data object PossibleDuplicates : NavKey

/** Settings › Scanner check, debug builds only: sets when a photo counts as a likely match. */
@Serializable data object ScannerCheck : NavKey

/** Business Hub › Settings: the sizes the business makes. */
@Serializable data object HubSettings : NavKey

/** The workshop side of the business: who works here and what each of them does. */
@Serializable data object BusinessHub : NavKey

/** The Hub's two halves, each its own screen so neither has to be scrolled past. */
@Serializable data object KarigarActivities : NavKey

@Serializable data object WorkManagement : NavKey
