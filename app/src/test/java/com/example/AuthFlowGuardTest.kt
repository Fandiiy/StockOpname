package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.auth.isCredentialFlowInProgress
import com.example.auth.releaseCredentialFlow
import com.example.auth.tryAcquireCredentialFlow
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.StokOpnameTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthFlowGuardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        releaseCredentialFlow()
    }

    @Test
    fun `credential flow guard prevents overlapping Credential Manager calls`() {
        assertFalse(isCredentialFlowInProgress())
        assertTrue(tryAcquireCredentialFlow())
        assertTrue(isCredentialFlowInProgress())
        assertFalse(tryAcquireCredentialFlow())
        releaseCredentialFlow()
        assertFalse(isCredentialFlowInProgress())
        assertTrue(tryAcquireCredentialFlow())
    }

    @Test
    fun `AuthScreen skips auto sign-in and enables button after explicit logout`() {
        composeTestRule.setContent {
            StokOpnameTheme {
                AuthScreen(
                    skipAutoSignIn = true,
                    onAuthSuccess = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
        composeTestRule.onNodeWithText("Masuk dengan Google")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `AuthScreen displays external rejection message without locking button`() {
        composeTestRule.setContent {
            StokOpnameTheme {
                AuthScreen(
                    initialErrorMessage = "Akun belum didaftarkan oleh Admin.",
                    onAuthSuccess = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_error_banner")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Akun belum didaftarkan oleh Admin.")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsEnabled()
    }
}
