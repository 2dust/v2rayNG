package com.v2ray.ang.enums

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LanguageTest {

    @Test
    fun fromCode_returnsPashtoForPsCode() {
        assertEquals(Language.PASHTO, Language.fromCode("ps"))
    }

    @Test
    fun fromLanguageTag_mapsPashtoTagsToPashto() {
        assertEquals(Language.PASHTO, Language.fromLanguageTag("ps"))
        assertEquals(Language.PASHTO, Language.fromLanguageTag("ps-AF"))
    }

    @Test
    fun pashtoLocale_usesPsLanguage() {
        assertEquals("ps", Language.PASHTO.locale?.language)
    }
}
