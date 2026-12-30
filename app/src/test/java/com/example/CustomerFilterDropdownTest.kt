package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.MasterItem
import com.example.ui.components.EMPTY_CUSTOMER_FILTER
import com.example.ui.components.GudangLocationFilterPanel
import com.example.ui.screens.MasterPickerSheet
import com.example.ui.theme.StokOpnameTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomerFilterDropdownTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `customer filter opens dropdown and selects customer and clears`() {
        var selectedCustomer by mutableStateOf<String?>(null)

        composeTestRule.setContent {
            StokOpnameTheme {
                GudangLocationFilterPanel(
                    availableGudang = listOf("DPIL"),
                    availableLocations = listOf("MFG"),
                    availableCustomers = listOf("CV GEMA ABADI JAYA", "CV HADI SENTOSA UTAMA"),
                    hasEmptyCustomer = true,
                    selectedGudang = null,
                    selectedLocation = null,
                    selectedCustomer = selectedCustomer,
                    hasActiveFilter = selectedCustomer != null,
                    filteredCount = 1,
                    totalCount = 10,
                    tagPrefix = "master",
                    onSelectGudang = {},
                    onSelectLocation = {},
                    onSelectCustomer = { selectedCustomer = it },
                    onResetFilters = { selectedCustomer = null }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("master_filter_customer_dropdown")
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("master_filter_customer_CV GEMA ABADI JAYA")
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        assertEquals("CV GEMA ABADI JAYA", selectedCustomer)
        composeTestRule.onNodeWithTag("master_filter_customer_clear")
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        assertNull(selectedCustomer)

        // Select "(Kosong)" option from dropdown
        composeTestRule.onNodeWithTag("master_filter_customer_dropdown").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("master_filter_customer_empty")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(EMPTY_CUSTOMER_FILTER, selectedCustomer)
        composeTestRule.onNodeWithText("(Kosong)").assertIsDisplayed()
    }

    @Test
    fun `MasterPickerSheet filters DPIL MFG items using customer dropdown`() {
        val items = listOf(
            MasterItem(id = "1", itemCode = "ITM-A", description = "Barang A", gudang = "DPIL", location = "MFG", customer = "CV GEMA ABADI JAYA"),
            MasterItem(id = "2", itemCode = "ITM-B", description = "Barang B", gudang = "DPIL", location = "MFG", customer = "CV HADI SENTOSA"),
            MasterItem(id = "3", itemCode = "ITM-C", description = "Barang C", gudang = "DPIL", location = "PFG", customer = "")
        )

        composeTestRule.setContent {
            StokOpnameTheme {
                MasterPickerSheet(
                    masterItems = items,
                    countedEntriesByMaster = emptyMap(),
                    showSystemQty = false,
                    onSelectItem = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("picker_filter_customer_dropdown")
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("picker_filter_customer_CV GEMA ABADI JAYA")
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ITM-A", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("ITM-B", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("ITM-C", substring = true).assertDoesNotExist()
    }
}
