package com.sc.biap.data.room

import androidx.room3.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Saving a design again must not take its batches with it. EMULATOR ONLY. */
@RunWith(AndroidJUnit4::class)
class BatchesSurviveEditTest {

    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        AppDatabase::class.java
    ).build()
    private val dao = db.designDao()

    @After fun close() = db.close()

    @Test fun editingADesignKeepsItsBatches() = runBlocking {
        val design = DesignEntity("d1", "Block Locket", "Salwar Kameez", null, emptyMap(), emptyList(), 1L)
        dao.insertDesignWithInventories(design, emptyList())
        dao.insertBatches(listOf(BatchEntity("b1", "d1", "M", 1, 5, 5, 100L, 1L, 1L)))

        dao.insertDesignWithInventories(design.copy(name = "Block Locket 2", updatedAt = 2L), emptyList())

        assertEquals(1, dao.batchesFor("d1", "M").size)
        assertEquals("Block Locket 2", dao.getDesignById("d1")?.design?.name)
    }
}
