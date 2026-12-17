package com.eillance.kaigiscript.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.eillance.kaigiscript.core.pipeline.DenoiserMode
import com.eillance.kaigiscript.data.models.AsrQuality
import com.eillance.kaigiscript.data.models.DenoiseChoice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class AppSettingsStoreTest {

    @Test
    fun defaultsMatchRequirements() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("settings_default_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = AppSettingsStore(prefs)
        val s = store.settings.value
        assertTrue(s.autoVolume, "Auto volume must default to ON")
        assertTrue(s.autoDenoise, "Auto denoising must default to ON")
        assertFalse(s.autoTranslate, "Auto-translate defaults to OFF")
        assertEquals("ja", s.sourceLanguage)
        assertEquals("en", s.targetLanguage)
        assertEquals(AsrQuality.ACCURATE, s.asrQuality)
        assertEquals(DenoiseChoice.AUTO, s.effectiveDenoiseChoice)
        assertTrue(s.speakerIdEnabled)
        assertEquals("campplus", s.speakerModelId)
    }

    @Test
    fun persistsUpdatedSettingsAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("settings_persist_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = AppSettingsStore(prefs)
        store.update {
            it.copy(
                sourceLanguage = "de",
                targetLanguage = "ja",
                autoTranslate = true,
                autoVolume = false,
                autoDenoise = false,
                manualDenoiseMode = DenoiserMode.DPDFNET,
                asrQuality = AsrQuality.FAST,
                speakerModelId = "eres2netv2",
                preferMultilingualTranslator = true,
                saveRawAudio = true,
            )
        }

        val reloaded = AppSettingsStore(prefs).settings.value
        assertEquals("de", reloaded.sourceLanguage)
        assertEquals("ja", reloaded.targetLanguage)
        assertTrue(reloaded.autoTranslate)
        assertFalse(reloaded.autoVolume)
        assertFalse(reloaded.autoDenoise)
        assertEquals(DenoiseChoice.DPDFNET, reloaded.effectiveDenoiseChoice)
        assertEquals(AsrQuality.FAST, reloaded.asrQuality)
        assertEquals("eres2netv2", reloaded.speakerModelId)
        assertTrue(reloaded.preferMultilingualTranslator)
        assertTrue(reloaded.saveRawAudio)
    }
}
