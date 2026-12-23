/**
 * @file AddDesignViewModelTest.kt
 * @description New design: what is being asked follows the catalogue, and Save says when photos
 *   were not compared.
 */
package com.sc.biap.ui.design

import com.sc.biap.data.BusinessIntelligenceData
import com.sc.biap.data.DataRepository
import com.sc.biap.data.Design
import com.sc.biap.data.Karigar
import com.sc.biap.data.SizeInventory
import com.sc.biap.scan.PhotoScores
import com.sc.biap.scan.PhotoSearch
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddDesignViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val saved = Design("old", "Block Locket", "Kurti", sizeInventories = listOf(SizeInventory("M", 5, 400L)))
    private val biData = MutableStateFlow(BusinessIntelligenceData(designs = listOf(saved)))
    private val added = mutableListOf<Design>()

    private val repository = Proxy.newProxyInstance(DataRepository::class.java.classLoader, arrayOf(DataRepository::class.java)) { _, method, args ->
        when (method.name) {
            "getBiData" -> biData
            "isDatabaseReady" -> MutableStateFlow(true)
            "addOrUpdateDesign" -> added.add(args[0] as Design).let { }
            else -> throw UnsupportedOperationException("Unexpected call: ${method.name}")
        }
    } as DataRepository

    /** A photo check that is still running long after Save gives up on it. */
    private val slow = PhotoSearch { paths, _ ->
        if (paths.isNotEmpty()) delay(60_000)
        PhotoScores(emptyMap())
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun whatIsAskedAboutFollowsTheCatalogue() = runTest(dispatcher) {
        val viewModel = AddDesignViewModel(repository)
        viewModel.onNameChange("block locket")
        viewModel.checkDuplicates()
        runCurrent()
        val synced = saved.copy(sizeInventories = listOf(SizeInventory("M", 2, 600L)))
        biData.value = BusinessIntelligenceData(designs = listOf(synced))
        runCurrent()
        assertEquals(listOf(synced), viewModel.uiState.value.duplicates?.matches)
        biData.value = BusinessIntelligenceData()
        runCurrent()
        assertNull(viewModel.uiState.value.duplicates)
    }

    @Test fun saveAsksWhenThePhotosWereNotCompared() = runTest(dispatcher) {
        val viewModel = AddDesignViewModel(repository, slow)
        viewModel.onNameChange("Green Patti")
        viewModel.onImageSelected("a.jpg")
        viewModel.saveDesign()
        advanceTimeBy(500)
        assertTrue(viewModel.uiState.value.saving)
        advanceTimeBy(2_000)
        assertFalse(viewModel.uiState.value.saving)
        assertTrue(viewModel.uiState.value.uncompared)
        assertTrue(added.isEmpty())
        viewModel.saveUncompared()
        assertEquals("Green Patti", added.single().name)
    }

    @Test fun workWrittenPutsItsKarigarOnAndKeepsThoseChosen() = runTest(dispatcher) {
        biData.value = BusinessIntelligenceData(karigars = listOf(Karigar("k1", "Salim", listOf("Printing"), 1L)))
        val viewModel = AddDesignViewModel(repository)
        runCurrent()
        viewModel.setKarigars(listOf("Deen"))
        viewModel.updateCustomFieldValue("Top - Work", "Block Printing")
        assertEquals(listOf("Deen", "Salim"), viewModel.uiState.value.karigars)
        viewModel.updateCustomFieldValue("Top - Work", "")
        assertEquals(listOf("Deen", "Salim"), viewModel.uiState.value.karigars)
    }
}
