package com.sc.biap.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GarmentPiecesTest {

    private val threePiece = GarmentPiece.entries.flatMap { it.defaultFields }.associateWith { "" } +
        mapOf("Top - Fabric" to "Rayon", "Occasion" to "Festive")

    @Test fun presentReadsPrefixes() {
        assertEquals(GarmentPiece.entries.toSet(), GarmentPieces.present(threePiece))
        assertEquals(setOf(GarmentPiece.TOP), GarmentPieces.present(mapOf("Top - Work" to "", "Occasion" to "")))
    }

    @Test fun offDropsOnlyThatPieceAndKeepsGeneral() {
        val off = GarmentPieces.toggle(threePiece, GarmentPiece.DUPATTA, on = false)
        assertEquals(setOf(GarmentPiece.TOP, GarmentPiece.BOTTOM), GarmentPieces.present(off))
        assertEquals("Rayon", off["Top - Fabric"])
        assertEquals("Festive", off["Occasion"])
    }

    @Test fun onRestoresBlankDefaultsWithoutTouchingValues() {
        val topOnly = mapOf("Top - Fabric" to "Rayon")
        val on = GarmentPieces.toggle(topOnly, GarmentPiece.BOTTOM, on = true)
        assertEquals("", on["Bottom - Work"])
        assertEquals("Rayon", on["Top - Fabric"])
    }

    @Test fun lastPieceStays() {
        val topOnly = mapOf("Top - Fabric" to "Rayon")
        assertEquals(topOnly, GarmentPieces.toggle(topOnly, GarmentPiece.TOP, on = false))
    }
}
