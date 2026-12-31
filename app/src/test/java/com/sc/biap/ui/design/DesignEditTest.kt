/**
 * @file DesignEditTest.kt
 * @description The edit held outside the screen: what it loads, saves and forgets.
 */
package com.sc.biap.ui.design

import com.sc.biap.data.Design
import com.sc.biap.data.DesignPhoto
import com.sc.biap.data.SizeInventory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DesignEditTest {
    private val design = Design(
        id = "d",
        name = "Rose Kurti",
        category = "Kurti",
        imagePath = "a.jpg",
        extraImages = listOf(DesignPhoto(localPath = "b.jpg")),
        sizeInventories = listOf(SizeInventory("M", 2, 64_900L)),
        updatedAt = 7
    )

    @Test fun untouchedEditSavesTheSameDesign() {
        val edit = DesignEdit().apply { load(design) }
        assertEquals(design, edit.applyTo(design))
        assertEquals(7L, edit.baseUpdatedAt)
    }

    @Test fun makingACoverMovesThePhotoToTheFront() {
        val edit = DesignEdit().apply { load(design) }
        edit.photos = edit.photos.withCover(1)
        assertEquals(listOf("b.jpg", "a.jpg"), edit.applyTo(design).photos.map { it.localPath })
        assertEquals(listOf("a", "b"), listOf("a", "b").withCover(5))
    }

    @Test fun endingForgetsTheEdit() {
        val edit = DesignEdit().apply { load(design) }
        edit.isEditing = true
        edit.end()
        assertFalse(edit.isEditing)
        assertFalse(edit.loaded)
    }

    @Test fun categoriesAreOfferedMostUsedFirst() {
        fun d(category: String) = Design(category + System.nanoTime(), "n", category)
        assertEquals(listOf("Kurti", "Anarkali"), usedCategories(listOf(d("Anarkali"), d("Kurti"), d(" Kurti "), d(""))))
    }
}
