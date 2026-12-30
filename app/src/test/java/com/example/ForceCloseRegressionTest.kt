package com.example

import android.content.Context
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.OpnameSession
import com.example.data.SessionStatus
import com.example.data.UserRole
import com.example.data.WorkspaceInfo
import com.example.ui.screens.BarcodeScannerOverlay
import com.example.ui.screens.ReportsSyncScreen
import com.example.ui.theme.StokOpnameTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class DummySessionViewModel(
    val packageName: String,
    val prefsName: String
) : ViewModel()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ForceCloseRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `custom ViewModelStoreOwner creates ViewModel with captured applicationContext without APPLICATION_KEY`() {
        var createdVm: DummySessionViewModel? = null
        var expectedPackage: String? = null

        composeTestRule.setContent {
            val context = LocalContext.current
            val appContext = context.applicationContext
            expectedPackage = appContext.packageName

            val sessionViewModelStore = remember { ViewModelStore() }
            DisposableEffect(sessionViewModelStore) {
                onDispose { sessionViewModelStore.clear() }
            }
            val sessionOwner = remember(sessionViewModelStore) {
                object : ViewModelStoreOwner {
                    override val viewModelStore: ViewModelStore = sessionViewModelStore
                }
            }

            createdVm = viewModel(
                viewModelStoreOwner = sessionOwner,
                key = "user_1",
                factory = viewModelFactory {
                    initializer {
                        val prefs = appContext.getSharedPreferences("stokopname_prefs", Context.MODE_PRIVATE)
                        DummySessionViewModel(
                            packageName = appContext.packageName,
                            prefsName = prefs.javaClass.simpleName
                        )
                    }
                }
            )
        }

        composeTestRule.waitForIdle()
        assertNotNull(createdVm)
        assertEquals(expectedPackage, createdVm?.packageName)
    }

    @Test
    fun `BarcodeScannerOverlay renders and toggles scan mode without crashing`() {
        composeTestRule.setContent {
            StokOpnameTheme {
                BarcodeScannerOverlay(
                    title = "Scan Barang",
                    subtitle = "Sesi Uji",
                    showQuickModeToggle = true,
                    quickIncrementEnabled = false,
                    onCodeDetected = {},
                    onClose = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Semua (QR + 1D)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Khusus QR").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Input Manual Item Code / QR").assertIsDisplayed()
    }

    @Test
    fun `ReportsSyncScreen renders analytics and backup controls safely`() {
        val workspace = WorkspaceInfo(
            workspaceId = "ws_test",
            title = "Gudang Utama",
            ownerEmail = "muhamadirfandi09@gmail.com",
            role = UserRole.ADMIN,
            isOwner = true
        )
        val sampleSessions = listOf(
            OpnameSession(
                id = "s1",
                sessionDate = "2026-12-30",
                title = "SO Desember",
                status = SessionStatus.SELESAI.wireValue,
                totalItems = 10L,
                matchedItems = 9L,
                varianceItems = 1L
            ),
            OpnameSession(
                id = "s2",
                sessionDate = "2026-11-30",
                title = "SO November",
                status = SessionStatus.SELESAI.wireValue,
                totalItems = 10L,
                matchedItems = 8L,
                varianceItems = 2L
            )
        )

        composeTestRule.setContent {
            StokOpnameTheme {
                ReportsSyncScreen(
                    userEmail = "muhamadirfandi09@gmail.com",
                    userName = "Admin",
                    activeWorkspace = workspace,
                    isAdmin = true,
                    isDefaultAdmin = true,
                    memberCount = 2,
                    isOnline = true,
                    pendingWriteCount = 0,
                    isSyncing = false,
                    isExporting = false,
                    lastSyncedLabel = "Baru saja",
                    sessions = sampleSessions,
                    masterCount = 10,
                    onOpenRoleManagement = {},
                    onSyncNow = {},
                    onExportSession = {},
                    onExportAllRecap = {},
                    onSignOut = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("reports_period_comparison_card"))
        composeTestRule.onNodeWithTag("reports_period_comparison_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Perbandingan Akurasi Antar Periode").assertIsDisplayed()
    }
}
