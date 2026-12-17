package com.eillance.kaigiscript.ui

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.eillance.kaigiscript.core.pipeline.ExportScriptMode
import com.eillance.kaigiscript.data.models.DownloadProgress
import com.eillance.kaigiscript.data.models.InstallStage
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.models.PackageInstallState
import com.eillance.kaigiscript.settings.AppSettings
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class KaigiUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun floatingBottomBarDisplaysFourTabsAndSelectsTab() {
        var selected = 0
        composeRule.setContent {
            KaigiTheme {
                FloatingBottomBar(selectedTab = selected, onSelectTab = { selected = it })
            }
        }
        composeRule.onNodeWithText("Meeting").assertIsDisplayed()
        composeRule.onNodeWithText("History").assertIsDisplayed()
        composeRule.onNodeWithText("Models").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()

        composeRule.onNodeWithText("Settings").performClick()
        assertEquals(3, selected)
    }

    @Test
    fun exportDialogOffersOriginalTranslatedAndBothOptions() {
        var savedMode: ExportScriptMode? = null
        composeRule.setContent {
            KaigiTheme {
                ExportScriptDialog(
                    hasTranslations = true,
                    onSaveToFile = { savedMode = it },
                    onShare = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText("Choose script to save").assertIsDisplayed()
        composeRule.onNodeWithText("Original script").assertIsDisplayed()
        composeRule.onNodeWithText("Translated script").assertIsDisplayed()
        composeRule.onNodeWithText("Both (original + translation)").assertIsDisplayed()

        composeRule.onNodeWithText("Translated script").performClick()
        composeRule.onNodeWithText("Save as file").performClick()
        assertEquals(ExportScriptMode.TRANSLATED, savedMode)
    }

    @Test
    fun settingsScreenShowsFriendlyDenoiserExplanationsWhenAutoDenoiseIsOff() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = context.assets.open("models/catalog.json").bufferedReader().use {
            ModelCatalog.parse(it.readText())
        }
        composeRule.setContent {
            KaigiTheme {
                SettingsScreen(
                    settings = AppSettings(autoDenoise = false),
                    catalog = catalog,
                    versionName = "0.1.0.1",
                    onUpdateSettings = {},
                    onOpenLicenses = {},
                )
            }
        }
        composeRule.onNodeWithText("Auto volume (Speech AGC)").assertIsDisplayed()
        composeRule.onNodeWithText("Auto denoising").assertIsDisplayed()
        composeRule.onNodeWithText("Light Voice-Detector Denoiser (GTCRN, VAD-only)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Deep Spectral Denoiser (DPDFNet-2)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun licensesScreenLoadsCommittedNotices() {
        composeRule.setContent {
            KaigiTheme {
                LicensesScreen(onBack = {})
            }
        }
        composeRule.onNodeWithText("Open-source licenses").assertIsDisplayed()
        composeRule.onNodeWithText("sherpa-onnx (k2-fsa)").assertIsDisplayed()
    }

    @Test
    fun modelsScreenShowsVerifyingAndUnpackingStagesAndCancels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val catalog = context.assets.open("models/catalog.json").bufferedReader().use {
            ModelCatalog.parse(it.readText())
        }
        val verifyingPkg = catalog.require("silero-vad")
        val unpackingPkg = catalog.require("gtcrn")
        var cancelledId: String? = null
        composeRule.setContent {
            KaigiTheme {
                ModelsScreen(
                    contentPadding = PaddingValues(0.dp),
                    catalog = ModelCatalog(1, listOf(verifyingPkg, unpackingPkg)),
                    states = mapOf(
                        verifyingPkg.id to PackageInstallState.Downloading(
                            DownloadProgress(verifyingPkg.id, 50L, 100L, InstallStage.VERIFYING),
                        ),
                        unpackingPkg.id to PackageInstallState.Downloading(
                            DownloadProgress(unpackingPkg.id, 40L, 100L, InstallStage.UNPACKING),
                        ),
                    ),
                    onDownload = {},
                    onCancel = { cancelledId = it },
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithText("Verifying 50%").assertIsDisplayed()
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Cancel"))[0].performClick()
        assertEquals(verifyingPkg.id, cancelledId)
        composeRule.onNodeWithText("Unpacking 40%").performScrollTo().assertIsDisplayed()
    }
}
