package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.components.EMPTY_CUSTOMER_FILTER
import com.example.ui.components.GudangLocationFilterPanel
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
}
