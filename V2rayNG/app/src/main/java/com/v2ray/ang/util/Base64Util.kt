package com.v2ray.ang.util

import com.v2ray.ang.AppConfig
import kotlin.io.encoding.Base64

object Base64Util {

    private val standardBase64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val urlSafeBase64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val noPaddingBase64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT)

    /**
     * Decode a base64 encoded string.
     *
     * @param text The base64 encoded string.
     * @return The decoded string, or an empty string if decoding fails.
     */
    fun decode(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val cleaned = text.trimStart('\uFEFF').filterNot { it.isWhitespace() }
        return tryDecodeBase64(cleaned)
            ?: cleaned.trimEnd('=').takeIf { it != cleaned }?.let(::tryDecodeBase64)
            ?: ""
    }

    /**
     * Try to decode a base64 encoded string.
     *
     * @param text The base64 encoded string.
     * @return The decoded string, or null if decoding fails.
     */
    private fun tryDecodeBase64(text: String): String? {
        if (text.isEmpty()) return null
        return decodeWith(standardBase64, text)
            ?: decodeWith(urlSafeBase64, text)
    }

    private fun decodeWith(codec: Base64, text: String): String? {
        return try {
            codec.decode(text).decodeToString()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Encode a string to base64.
     *
     * @param text The string to encode.
     * @param removePadding Whether to omit trailing `=` padding characters.
     * @return The base64 encoded string, or an empty string if encoding fails.
     */
    fun encode(text: String, removePadding: Boolean = false): String {
        return try {
            val codec = if (removePadding) noPaddingBase64 else Base64.Default
            codec.encode(text.encodeToByteArray())
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to encode text to base64", e)
            ""
        }
    }
}
