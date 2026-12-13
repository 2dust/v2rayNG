package com.arista.vpn.handler

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException

/**
 * Downloads and caches the AristaPanel configuration feed used by first-connect setup.
 * The cache is private to the app and is replaced atomically after a non-empty fetch.
 */
object AristaConfigRepository {
    private const val PREFS_NAME = "arista_config_repository"
    private const val KEY_IMPORTED = "initial_configs_imported"
    private const val KEY_SOURCES = "selected_sources"
    private const val KEY_PROTOCOLS = "selected_protocols"
    private const val CACHE_FILE = "arista-configs.txt"
    private const val REPOSITORY_BASE =
        "https://raw.githubusercontent.com/newtest2354-commits/AristaPanel/refs/heads/main/configs.txt"

    private val defaultSources = setOf("telegram", "github")
    private val defaultProtocols = setOf("vless", "vmess", "trojan", "ss", "hysteria2")
    private val supportedSources = defaultSources
    private val supportedProtocols = defaultProtocols

    data class FetchResult(
        val configText: String,
        val successfulFiles: Int,
        val failedFiles: Int,
        val fromCache: Boolean
    )

    fun selectedSources(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_SOURCES, null)?.filter { it in supportedSources }?.toSet() ?: defaultSources

    fun selectedProtocols(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_PROTOCOLS, null)?.filter { it in supportedProtocols }?.toSet() ?: defaultProtocols

    fun saveSelection(context: Context, sources: Set<String>, protocols: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_SOURCES, sources.intersect(supportedSources))
            .putStringSet(KEY_PROTOCOLS, protocols.intersect(supportedProtocols))
            .apply()
    }

    fun isInitialImportComplete(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IMPORTED, false)

    fun markInitialImportComplete(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_IMPORTED, true).apply()
    }

    fun cache(context: Context, configText: String) {
        if (configText.isBlank()) return
        val target = File(context.filesDir, CACHE_FILE)
        val temporary = File(context.filesDir, "$CACHE_FILE.tmp")
        temporary.writeText(configText, Charsets.UTF_8)
        if (!temporary.renameTo(target)) {
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }

    fun readCache(context: Context): String? =
        File(context.filesDir, CACHE_FILE).takeIf { it.isFile && it.length() > 0L }
            ?.readText(Charsets.UTF_8)?.takeIf(String::isNotBlank)

    suspend fun fetchAndCache(context: Context): FetchResult = coroutineScope {
        val sources = selectedSources(context)
        val protocols = selectedProtocols(context)
        if (sources.isEmpty() || protocols.isEmpty()) {
            throw IllegalStateException("Select at least one source and one protocol before connecting.")
        }

        val requests = sources.sorted().flatMap { source ->
            protocols.sorted().map { protocol -> source to protocol }
        }
        val results = requests.map { (source, protocol) ->
            async(Dispatchers.IO) {
                try {
                    val connection = URL("$REPOSITORY_BASE/$source/$protocol/ALL.txt")
                        .openConnection() as HttpURLConnection
                    try {
                        connection.requestMethod = "GET"
                        connection.connectTimeout = 12_000
                        connection.readTimeout = 20_000
                        connection.setRequestProperty("User-Agent", "AristaVPN-Android")
                        val responseCode = connection.responseCode
                        if (responseCode !in 200..299) {
                            throw IllegalStateException("HTTP $responseCode")
                        }
                        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        body.lineSequence().map(String::trim)
                            .filter { it.isNotEmpty() && !it.startsWith("#") }
                            .toList()
                    } finally {
                        connection.disconnect()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()

        val lines = linkedSetOf<String>()
        var successfulFiles = 0
        var failedFiles = 0
        results.forEach { fileLines ->
            if (fileLines == null) {
                failedFiles++
            } else {
                successfulFiles++
                lines.addAll(fileLines)
            }
        }

        if (lines.isNotEmpty()) {
            val configText = lines.joinToString("\\n")
            cache(context, configText)
            FetchResult(configText, successfulFiles, failedFiles, false)
        } else {
            val cached = readCache(context)
                ?: throw IllegalStateException("No configurations were downloaded and no local cache is available.")
            FetchResult(cached, 0, failedFiles, true)
        }
    }
}
