package com.arista.vpn.enums

import androidx.core.os.LocaleListCompat
import java.util.Locale

enum class Language(
    val code: String,
    val languageTag: String,
    val nativeName: String,
) {
    AUTO("auto", "", "auto"),
    ENGLISH("en", "en", "English"),
    CHINA("zh-rCN", "zh-CN", "中文简体"),
    TRADITIONAL_CHINESE("zh-rTW", "zh-TW", "中文繁體"),
    VIETNAMESE("vi", "vi", "Tiếng Việt"),
    RUSSIAN("ru", "ru", "Русский"),
    PERSIAN("fa", "fa", "فارسی"),
    ARABIC("ar", "ar", "عربي"),
    AZERBAIJANI("az", "az", "Azərbaycanca"),
    BANGLA("bn", "bn", "বাংলা"),
    BAKHTIARI("bqi-rIR", "bqi-IR", "لۊری بختیاری"),
    PORTUGUESE_BR("pt-rBR", "pt-BR", "Português (Brasil)"),
    PORTUGUESE_PT("pt-rPT", "pt-PT", "Português (Portugal)"),
    PASHTO("ps", "ps", "پښتو");

    val locale: Locale?
        get() = languageTag.takeIf { it.isNotEmpty() }?.let(Locale::forLanguageTag)

    fun toLocaleList(): LocaleListCompat =
        if (languageTag.isEmpty()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(languageTag)
        }

    companion object {
        val languageEntries: List<String>
            get() = entries.map { it.nativeName }

        val languageValues: List<String>
            get() = entries.map { it.code }

        fun fromCode(code: String): Language {
            return entries.find { it.code == code } ?: AUTO
        }

        fun fromLanguageTag(languageTag: String?): Language {
            if (languageTag.isNullOrBlank()) return AUTO

            entries.find {
                it.languageTag.equals(languageTag, ignoreCase = true) ||
                    it.code.equals(languageTag, ignoreCase = true)
            }?.let { return it }

            val locale = Locale.forLanguageTag(languageTag)
            if (locale.language == "zh") {
                return if (
                    locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")
                ) {
                    TRADITIONAL_CHINESE
                } else {
                    CHINA
                }
            }

            return entries.find { lang ->
                val l = lang.locale ?: return@find false
                l.language == locale.language && (l.country.isEmpty() || l.country == locale.country)
            } ?: entries.find { lang ->
                lang.locale?.language == locale.language
            } ?: AUTO
        }
    }
}
