package com.v2ray.ang.service

import android.text.TextUtils
import android.util.Base64
import android.util.Log
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.handler.InMemoryStorage
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any

class ConfigLinksCoordinatorTest {
    private val androidStubs = mutableListOf<MockedStatic<*>>()
    private val files = mutableMapOf<String, SubscriptionContent>()
    private val downloads = mutableListOf<String>()
    private var duringDownload: (String) -> Unit = {}

    private val coordinator = ConfigLinksCoordinator(
        download = { link, _ ->
            downloads += link
            duringDownload(link)
            files[link]
        },
        onDownload = { _, _, _ -> },
    )

    @BeforeEach
    fun prepare() {
        InMemoryStorage.clear()
        androidStubs += mockStatic(Log::class.java)
        androidStubs += mockStatic(TextUtils::class.java)
        androidStubs += mockStatic(Base64::class.java).also { stub ->
            stub.`when`<ByteArray> { Base64.decode(any<String>(), any()) }
                .thenAnswer { java.util.Base64.getDecoder().decode(it.getArgument<String>(0)) }
        }
    }

    @AfterEach
    fun releaseStubs() = androidStubs.forEach { it.close() }

    @Test
    fun `several links are combined above the configs already in the group`() {
        group(links = "$FIRST\n$SECOND")
        update(FIRST to text("old"))
        file(FIRST, text("a", "b"))
        file(SECOND, text("c"))

        update()

        assertEquals(listOf("a", "b", "c", "old"), names())
    }

    @Test
    fun `plain text and base64 files are both read`() {
        group(links = "$FIRST\n$SECOND")
        file(FIRST, text("plain"))
        file(SECOND, java.util.Base64.getEncoder().encodeToString(text("encoded").toByteArray()))

        update()

        assertEquals(listOf("plain", "encoded"), names())
    }

    @Test
    fun `one failed link does not stop the others`() {
        group(links = "$FIRST\n$SECOND\n$THIRD")
        file(FIRST, "<html>not configs</html>")
        file(THIRD, text("c"))

        update()

        assertEquals(listOf(FIRST, SECOND, THIRD), downloads)
        assertEquals(listOf("c"), names())
    }

    @Test
    fun `the group is unchanged when every download fails`() {
        group(links = FIRST)
        update(FIRST to text("old"))
        files.clear()
        val before = InMemoryStorage.subValues.toMap() to InMemoryStorage.mainValues.toMap()

        update()

        assertEquals(before, InMemoryStorage.subValues.toMap() to InMemoryStorage.mainValues.toMap())
    }

    @Test
    fun `configs already in the group are not added again even under another name`() {
        group(links = "$FIRST\n$SECOND")
        update(FIRST to text("a"))
        val stored = MmkvManager.decodeServerList(GROUP).toList()
        file(FIRST, text("a", "b"))
        file(SECOND, "${config("b", remarks = "renamed b")}\n${config("a", remarks = "renamed a")}")

        update()

        assertEquals(listOf("b", "a"), names())
        assertEquals(stored.single(), MmkvManager.decodeServerList(GROUP).last())
    }

    @Test
    fun `Optional URL adds its configs and provides the usage information`() {
        val usage = SubscriptionUsageInfo(total = 100L)
        group(links = "$FIRST\n$OPTIONAL", url = OPTIONAL)
        update(FIRST to text("old"))
        file(FIRST, text("a"), SubscriptionUsageInfo(total = 1L))
        files[OPTIONAL] = SubscriptionContent(text("b"), usage)
        downloads.clear()

        update()

        assertEquals(listOf(FIRST, OPTIONAL), downloads)
        assertEquals(setOf("a", "b", "old"), names().toSet())
        val saved = MmkvManager.decodeSubscription(GROUP)
        assertEquals(usage, saved?.usageInfo)
        assertTrue(checkNotNull(saved).lastUpdated > 0)
    }

    @Test
    fun `disabled groups and groups without links are skipped`() {
        files[OPTIONAL] = SubscriptionContent(text("a"))
        group(links = FIRST, enabled = false)
        update(FIRST to text("a"))
        group(links = " \n", url = OPTIONAL)
        update()

        assertEquals(emptyList<String>(), downloads)
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `clearing the box keeps the configs it provided`() {
        group(links = FIRST)
        update(FIRST to text("a"))
        group(links = "")

        update()

        assertEquals(listOf("a"), names())
    }

    @Test
    fun `edits made during a download are kept`() {
        group(links = FIRST)
        duringDownload = { group(links = SECOND, url = OPTIONAL) }

        update(FIRST to text("a"))

        val saved = MmkvManager.decodeSubscription(GROUP)
        assertEquals(listOf(SECOND), saved?.configLinkList())
        assertEquals(OPTIONAL, saved?.url)
    }

    @Test
    fun `a group deleted during a download stays deleted`() {
        group(links = FIRST)
        duringDownload = {
            InMemoryStorage.subValues.clear()
            InMemoryStorage.mainValues.clear()
        }

        update(FIRST to text("a"))

        assertNull(MmkvManager.decodeSubscription(GROUP))
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `requests for a group that is waiting or running do not start another run`() {
        group(links = FIRST)
        group(links = SECOND, id = "other")

        // runBlocking returns only when every launched request has finished.
        runBlocking {
            duringDownload = { link ->
                if (link == FIRST) {
                    // Undispatched: each request reaches the coordinator while the first download is still going.
                    listOf(GROUP, "other", "other").forEach { id ->
                        launch(start = CoroutineStart.UNDISPATCHED) { coordinator.run(id) }
                    }
                    assertEquals(listOf(FIRST), downloads)
                }
            }
            coordinator.run(GROUP)
        }
        assertEquals(listOf(FIRST, SECOND), downloads)

        duringDownload = {}
        update()
        assertEquals(listOf(FIRST, SECOND, FIRST), downloads)
    }

    private fun update(vararg contents: Pair<String, String>) {
        contents.forEach { (link, text) -> file(link, text) }
        runBlocking { coordinator.run(GROUP) }
    }

    private fun group(links: String, url: String = "", enabled: Boolean = true, id: String = GROUP) =
        MmkvManager.encodeSubscription(
            id,
            SubscriptionItem(remarks = id, url = url, enabled = enabled, configLinks = links),
        )

    private fun file(link: String, text: String, usageInfo: SubscriptionUsageInfo? = null) {
        files[link] = SubscriptionContent(text, usageInfo)
    }

    private fun names() = MmkvManager.decodeServerList(GROUP).map { MmkvManager.decodeServerConfig(it)?.remarks }

    private fun text(vararg hosts: String) = hosts.joinToString("\n") { config(it) }

    private fun config(host: String, remarks: String = host) =
        "vless://12345678-1234-1234-1234-1234567890ab@$host.example.com:443?type=tcp&encryption=none#${remarks.replace(" ", "%20")}"

    private companion object {
        const val GROUP = "group"
        const val FIRST = "https://links.example/1.txt"
        const val SECOND = "https://links.example/2.txt"
        const val THIRD = "https://links.example/3.txt"
        const val OPTIONAL = "https://panel.example/sub"
    }
}
