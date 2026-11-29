package com.sc.biap.data

/**
 * The garments a design is made of. A design's attribute keys are prefixed by garment
 * ("Bottom - Fabric"), so which pieces a design has is simply which prefixes its fields use.
 * No schema: a 1-piece kurti is a design with only "Top - " fields.
 */
enum class GarmentPiece(val prefix: String, val label: String, val tabLabel: String) {
    TOP("Top - ", "Top", "Top (Kameez)"),
    BOTTOM("Bottom - ", "Bottom", "Bottom (Salwar)"),
    DUPATTA("Dupatta - ", "Dupatta", "Dupatta");

    /** The fields every piece starts with. */
    val defaultFields: List<String> get() = listOf("Fabric", "Work", "Color").map { prefix + it }
}

object GarmentPieces {

    /** True for "General" fields, which belong to no single garment. */
    fun isGeneral(key: String): Boolean = GarmentPiece.entries.none { key.startsWith(it.prefix) }

    /** Pieces this design has: any field carrying the piece's prefix. */
    fun present(fields: Map<String, String>): Set<GarmentPiece> =
        GarmentPiece.entries.filter { piece -> fields.keys.any { it.startsWith(piece.prefix) } }.toSet()

    /**
     * Switches a piece on (its default fields come back, blank) or off (every field of that
     * piece is dropped). The last remaining piece cannot be switched off.
     */
    fun toggle(fields: Map<String, String>, piece: GarmentPiece, on: Boolean): Map<String, String> =
        when {
            on -> fields + piece.defaultFields.filterNot { it in fields }.associateWith { "" }
            present(fields) == setOf(piece) -> fields
            else -> fields.filterKeys { !it.startsWith(piece.prefix) }
        }
}
