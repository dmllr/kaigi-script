package com.eillance.kaigiscript.data.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LanguageRegistryTest {

    @Test
    fun containsExpectedMajorLanguages() {
        val codes = LanguageRegistry.all.map { it.code }.toSet()
        assertEquals(18, codes.size)
        for (expected in listOf("ja", "en", "zh", "ko", "es", "fr", "de", "it", "pt", "ru", "uk", "nl", "pl", "hi", "ar", "id", "vi", "tr")) {
            assertTrue(expected in codes, "Missing major language $expected")
        }
    }

    @Test
    fun lookupNormalizesCaseAndBcp47Subtag() {
        assertEquals("ja", LanguageRegistry.byCode("JA")?.code)
        assertEquals("ja", LanguageRegistry.byCode("ja-JP")?.code)
        assertEquals("zh", LanguageRegistry.byCode("zh-Hans")?.code)
        assertNull(LanguageRegistry.byCode("xx"))
        assertNull(LanguageRegistry.byCode(""))
    }

    @Test
    fun everyLanguageHasEnglishAndNativeNames() {
        for (lang in LanguageRegistry.all) {
            assertTrue(lang.englishName.isNotBlank(), "${lang.code} missing englishName")
            assertTrue(lang.nativeName.isNotBlank(), "${lang.code} missing nativeName")
            assertNotNull(LanguageRegistry.byCode(lang.code))
        }
    }
}
