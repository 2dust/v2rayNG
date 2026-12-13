package com.arista.vpn.enums

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LanguageTest {

    @Test
    fun fromCode_mapsCodesToCorrectLanguages() {
        assertEquals(Language.AUTO, Language.fromCode("auto"))
        assertEquals(Language.ENGLISH, Language.fromCode("en"))
        assertEquals(Language.CHINA, Language.fromCode("zh-rCN"))
        assertEquals(Language.TRADITIONAL_CHINESE, Language.fromCode("zh-rTW"))
        assertEquals(Language.VIETNAMESE, Language.fromCode("vi"))
        assertEquals(Language.RUSSIAN, Language.fromCode("ru"))
        assertEquals(Language.PERSIAN, Language.fromCode("fa"))
        assertEquals(Language.ARABIC, Language.fromCode("ar"))
        assertEquals(Language.AZERBAIJANI, Language.fromCode("az"))
        assertEquals(Language.BANGLA, Language.fromCode("bn"))
        assertEquals(Language.BAKHTIARI, Language.fromCode("bqi-rIR"))
        assertEquals(Language.PORTUGUESE_BR, Language.fromCode("pt-rBR"))
        assertEquals(Language.PORTUGUESE_PT, Language.fromCode("pt-rPT"))
        assertEquals(Language.PASHTO, Language.fromCode("ps"))
        assertEquals(Language.AUTO, Language.fromCode("unknown"))
    }

    @Test
    fun fromLanguageTag_mapsLanguageTagsToCorrectLanguages() {
        assertEquals(Language.AUTO, Language.fromLanguageTag(null))
        assertEquals(Language.AUTO, Language.fromLanguageTag(""))
        assertEquals(Language.ENGLISH, Language.fromLanguageTag("en"))
        assertEquals(Language.ENGLISH, Language.fromLanguageTag("en-US"))
        assertEquals(Language.CHINA, Language.fromLanguageTag("zh-CN"))
        assertEquals(Language.CHINA, Language.fromLanguageTag("zh-rCN"))
        assertEquals(Language.CHINA, Language.fromLanguageTag("zh-Hans"))
        assertEquals(Language.TRADITIONAL_CHINESE, Language.fromLanguageTag("zh-TW"))
        assertEquals(Language.TRADITIONAL_CHINESE, Language.fromLanguageTag("zh-rTW"))
        assertEquals(Language.TRADITIONAL_CHINESE, Language.fromLanguageTag("zh-HK"))
        assertEquals(Language.TRADITIONAL_CHINESE, Language.fromLanguageTag("zh-Hant"))
        assertEquals(Language.VIETNAMESE, Language.fromLanguageTag("vi"))
        assertEquals(Language.RUSSIAN, Language.fromLanguageTag("ru"))
        assertEquals(Language.PERSIAN, Language.fromLanguageTag("fa"))
        assertEquals(Language.ARABIC, Language.fromLanguageTag("ar"))
        assertEquals(Language.AZERBAIJANI, Language.fromLanguageTag("az"))
        assertEquals(Language.BANGLA, Language.fromLanguageTag("bn"))
        assertEquals(Language.BAKHTIARI, Language.fromLanguageTag("bqi-IR"))
        assertEquals(Language.BAKHTIARI, Language.fromLanguageTag("bqi-rIR"))
        assertEquals(Language.PORTUGUESE_BR, Language.fromLanguageTag("pt-BR"))
        assertEquals(Language.PORTUGUESE_BR, Language.fromLanguageTag("pt-rBR"))
        assertEquals(Language.PORTUGUESE_PT, Language.fromLanguageTag("pt-PT"))
        assertEquals(Language.PORTUGUESE_PT, Language.fromLanguageTag("pt-rPT"))
        assertEquals(Language.PASHTO, Language.fromLanguageTag("ps"))
        assertEquals(Language.PASHTO, Language.fromLanguageTag("ps-AF"))
    }

    @Test
    fun languageEntriesAndValues_containAllLanguagesInOrder() {
        val expectedEntries = listOf(
            "auto",
            "English",
            "中文简体",
            "中文繁體",
            "Tiếng Việt",
            "Русский",
            "فارسی",
            "عربي",
            "Azərbaycanca",
            "বাংলা",
            "لۊری بختیاری",
            "Português (Brasil)",
            "Português (Portugal)",
            "پښتو"
        )
        val expectedValues = listOf(
            "auto",
            "en",
            "zh-rCN",
            "zh-rTW",
            "vi",
            "ru",
            "fa",
            "ar",
            "az",
            "bn",
            "bqi-rIR",
            "pt-rBR",
            "pt-rPT",
            "ps"
        )

        assertEquals(expectedEntries, Language.languageEntries)
        assertEquals(expectedValues, Language.languageValues)
    }

    @Test
    fun pashtoLocale_usesPsLanguage() {
        assertEquals("ps", Language.PASHTO.locale?.language)
    }
}