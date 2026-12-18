package com.v2ray.ang.service

import android.text.TextUtils
import android.util.Base64
import android.util.Log
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.handler.InMemoryStorage
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

class ConfigLinksCoordinatorTest {
    private val androidStubs = mutableListOf<MockedStatic<*>>()
    private val files = mutableMapOf<String, SubscriptionContent>()
    private val downloads = mutableListOf<String>()
    private var duringDownload: (String) -> Unit = {}
    private val delays = mutableMapOf<String?, Long>()
    private var tested = emptyList<String?>()
    private var duringTest: suspend () -> Unit = {}
    private val stages = mutableListOf<Int>()
    private var duringStage: () -> Unit = {}
    private var coreAnswers: () -> Boolean = { false }

    private var coordinator = newCoordinator()

    private fun newCoordinator() = ConfigLinksCoordinator(
        download = { link, _ ->
            downloads += link
            duringDownload(link)
            files[link]
        },
        onDownload = { _, _, _ -> },
        test = { _, guids ->
            tested = guids.map(::name)
            // A config without a delay gets no result.
            guids.mapNotNull { guid -> delays[name(guid)]?.let { guid to it } }.toMap().also { duringTest() }
        },
        onStage = { _, titleResId ->
            stages += titleResId
            duringStage()
        },
        isCoreStarted = { coreAnswers() },
        restartSettleMs = 0,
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

    @Test
    fun `the whole group is tested, cleaned up and sorted, and the fastest config is selected`() {
        group(links = FIRST)
        update(FIRST to text("slow", "dead", "by-hand"))
        MmkvManager.setSelectServer(guid("by-hand"))
        delays += mapOf("slow" to 300L, "dead" to -1L, "by-hand" to 200L, "fast" to 100L)

        update(FIRST to text("fast"))

        assertEquals(setOf<String?>("slow", "dead", "by-hand", "fast"), tested.toSet())
        assertEquals(listOf("fast", "by-hand", "slow"), names())
        assertEquals("fast", selected())
        assertEquals(
            listOf(
                R.string.title_del_invalid_config,
                R.string.title_del_duplicate_config,
                R.string.title_sort_by_test_results,
            ),
            stages,
        )
    }

    @Test
    fun `a config without a result from this run is kept below the tested ones`() {
        group(links = FIRST)
        update(FIRST to text("failed-before", "fast-before", "works"))
        MmkvManager.encodeServerTestDelayMillis(guid("failed-before"), -1L)
        MmkvManager.encodeServerTestDelayMillis(guid("fast-before"), 1L)
        delays["works"] = 100L

        update()

        assertEquals(listOf("works", "failed-before", "fast-before"), names())
        assertEquals("works", selected())
    }

    @Test
    fun `nothing is deleted, sorted or selected when no config works`() {
        group(links = FIRST)
        update(FIRST to text("a", "b", "c"))
        MmkvManager.setSelectServer(guid("c"))
        MmkvManager.encodeServerTestDelayMillis(guid("b"), 50L)
        delays += mapOf("a" to -1L, "c" to -1L)

        update()

        assertEquals(listOf("a", "b", "c"), names())
        assertEquals("c", selected())
        assertEquals(emptyList<Int>(), stages)
    }

    @Test
    fun `the fastest copy of a duplicated config stays`() {
        group(links = FIRST)
        update(FIRST to text("a", "b"))
        MmkvManager.encodeServerConfig("copy", checkNotNull(MmkvManager.decodeServerConfig(guid("a"))).copy(remarks = "copy"))
        MmkvManager.encodeServerConfig("dead", checkNotNull(MmkvManager.decodeServerConfig(guid("b"))).copy(remarks = "dead"))
        delays += mapOf("copy" to 300L, "a" to 100L, "b" to 200L, "dead" to -1L)

        update()

        assertEquals(listOf("a", "b"), names())
        assertEquals("a", selected())
    }

    @Test
    fun `the latest run decides the selection across groups`() {
        group(links = FIRST)
        group(links = SECOND, id = "other")
        delays += mapOf("a" to 100L, "b" to 200L)
        update(FIRST to text("a"), SECOND to text("b"))
        assertEquals("a", selected())

        runBlocking { coordinator.run("other") }

        assertEquals("b", selected())
        assertEquals(listOf("a"), names())
    }

    @Test
    fun `the group is not emptied when its only working config is deleted during the test`() {
        group(links = FIRST)
        delays += mapOf("works" to 100L, "dead" to -1L)
        duringTest = { MmkvManager.removeServers(listOf(guid("works")), GROUP) }

        update(FIRST to text("works", "dead"))

        assertEquals(listOf("dead"), names())
    }

    @Test
    fun `a cancelled test changes nothing and the next run works`() {
        group(links = FIRST)
        update(FIRST to text("slow", "dead", "fast"))
        MmkvManager.setSelectServer(guid("slow"))
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)
        duringTest = { throw CancellationException("stopped") }

        assertThrows<CancellationException> { update() }
        assertEquals(listOf("slow", "dead", "fast"), names())
        assertEquals("slow", selected())

        duringTest = {}
        update()
        assertEquals(listOf("fast", "slow"), names())
        assertEquals("fast", selected())
    }

    @Test
    fun `with the VPN on the group stays as it is and the update is applied once it is off`() {
        group(links = "$FIRST\n$SECOND")
        update(FIRST to text("slow", "fast"))
        MmkvManager.setSelectServer(guid("slow"))
        delays += mapOf("slow" to 300L, "fast" to 200L, "new" to 100L, "other" to 400L)
        coreAnswers = { true }

        update(FIRST to text("new"), SECOND to text("other"))

        assertEquals(listOf("slow", "fast"), names())
        assertEquals("slow", selected())
        assertEquals(listOf(GROUP), MmkvManager.decodeWaitingGroups())

        resume()
        assertEquals(listOf("slow", "fast"), names())

        // The app was closed meanwhile.
        coordinator = newCoordinator()
        coreAnswers = { false }
        downloads.clear()
        resume()

        assertEquals(emptyList<String>(), downloads)
        assertEquals(listOf("new", "fast", "slow", "other"), names())
        assertEquals("new", selected())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `a newer download replaces the waiting one and a failed download leaves it`() {
        group(links = "$FIRST\n$SECOND")
        coreAnswers = { true }
        update(FIRST to text("first-old"), SECOND to text("second-old"))
        files.remove(SECOND)
        update(FIRST to text("first-new"))

        coreAnswers = { false }
        resume()

        assertEquals(listOf("first-new", "second-old"), names())
    }

    @Test
    fun `the next update applies waiting contents even when its own download fails`() {
        group(links = FIRST)
        waitWith("a")
        files.clear()

        update()

        assertEquals(listOf("a"), names())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `a quick restart of the core does not start a run`() {
        group(links = FIRST)
        waitWith("a")
        val answers = ArrayDeque(listOf(false, true))
        coreAnswers = { answers.removeFirst() }

        resume()

        assertEquals(emptyList<String>(), names())
        assertEquals(listOf(GROUP), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `nothing is deleted, sorted or selected when the VPN turns on before the clean-up`() {
        group(links = FIRST)
        update(FIRST to text("slow", "dead", "fast"))
        MmkvManager.setSelectServer(guid("slow"))
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)
        duringTest = { coreAnswers = { true } }

        update()

        assertEquals(listOf("slow", "dead", "fast"), names())
        assertEquals("slow", selected())
        assertResumesFromTheTest()
    }

    @Test
    fun `turning the VPN on stops the test, and it starts again once the VPN is off`() {
        group(links = FIRST)
        update(FIRST to text("slow", "dead", "fast"))
        MmkvManager.setSelectServer(guid("slow"))
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)
        duringTest = {
            // Still off when the test begins.
            val answers = ArrayDeque(listOf(false))
            coreAnswers = { answers.removeFirstOrNull() ?: true }
            awaitCancellation()
        }

        update()

        assertEquals(listOf("slow", "dead", "fast"), names())
        assertEquals("slow", selected())
        assertEquals(emptyList<Int>(), stages)
        assertResumesFromTheTest()
    }

    @Test
    fun `a test cut off with the process starts again`() {
        group(links = FIRST)
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)
        duringTest = { throw CancellationException("killed") }
        assertThrows<CancellationException> { update(FIRST to text("slow", "dead", "fast")) }

        coordinator = newCoordinator()
        assertResumesFromTheTest()
    }

    @Test
    fun `a newer download joins a group that is waiting to test`() {
        group(links = FIRST)
        interruptTest("old")
        delays += mapOf("old" to 200L, "new" to 100L)

        update(FIRST to text("new"))
        assertEquals(listOf("old"), names())
        coreAnswers = { false }
        resume()

        assertEquals(listOf("new", "old"), names())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `a group is still waiting to test when the newer download has no configs`() {
        group(links = FIRST)
        interruptTest("old")
        delays["old"] = 200L
        coreAnswers = { false }

        update(FIRST to "<html>not configs</html>")

        assertEquals("old", selected())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `a group no longer waits to test when every config failed`() {
        group(links = FIRST)
        delays["a"] = -1L

        update(FIRST to text("a"))

        assertEquals(listOf("a"), names())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `clearing the box or deleting the group drops its waiting test`() {
        group(links = FIRST)
        interruptTest("a")
        coreAnswers = { false }
        tested = emptyList()

        group(links = "", url = OPTIONAL)
        resume()
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())

        group(links = FIRST)
        interruptTest("a")
        coreAnswers = { false }
        tested = emptyList()
        MmkvManager.removeSubscription(GROUP)
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
        resume()
        assertEquals(emptyList<String?>(), tested)
    }

    @Test
    fun `turning the VPN on and off several times leaves one run`() {
        group(links = FIRST)
        delays["a"] = 100L
        var started = 0
        var running = 0
        runBlocking {
            duringTest = {
                started++
                assertEquals(1, ++running)
                try {
                    if (started <= 3) {
                        // On, and off again before the stopped test has ended. Each stop asks for the rest of the run.
                        val answers = ArrayDeque(listOf(true))
                        coreAnswers = { answers.removeFirstOrNull() ?: false }
                        repeat(2) { launch(start = CoroutineStart.UNDISPATCHED) { coordinator.resume() } }
                        awaitCancellation()
                    }
                } finally {
                    running--
                }
            }
            file(FIRST, text("a"))
            coordinator.run(GROUP)
        }

        assertEquals(4, started)
        assertEquals("a", selected())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `a clean-up that has begun finishes with a selected config when the VPN turns on`() {
        group(links = FIRST)
        update(FIRST to text("dead", "works"))
        MmkvManager.setSelectServer(guid("dead"))
        delays += mapOf("dead" to -1L, "works" to 100L)
        duringStage = { coreAnswers = { true } }

        update()

        assertEquals(listOf("works"), names())
        assertEquals("works", selected())
    }

    @Test
    fun `only links the group still has are applied`() {
        group(links = "$FIRST\n$SECOND")
        coreAnswers = { true }
        update(FIRST to text("removed"), SECOND to text("kept"))
        coreAnswers = { false }

        group(links = SECOND)
        resume()

        assertEquals(listOf("kept"), names())
    }

    @Test
    fun `clearing the box drops its waiting update`() {
        group(links = FIRST, url = OPTIONAL)
        files[OPTIONAL] = SubscriptionContent(text("optional"))
        waitWith("a")

        group(links = "", url = OPTIONAL)
        resume()
        group(links = FIRST, url = OPTIONAL)
        resume()

        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `a disabled group keeps its waiting update until it is enabled`() {
        group(links = FIRST)
        waitWith("a")

        group(links = FIRST, enabled = false)
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
        update()
        assertEquals(emptyList<String>(), names())

        group(links = FIRST)
        resume()
        assertEquals(listOf("a"), names())
    }

    @Test
    fun `deleting a group drops its waiting update even if its ID is used again`() {
        group(links = FIRST)
        waitWith("a")

        MmkvManager.removeSubscription(GROUP)
        group(links = FIRST)
        resume()

        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `a group deleted while the core is asked leaves nothing waiting`() {
        group(links = FIRST)
        coreAnswers = {
            MmkvManager.removeSubscription(GROUP)
            true
        }

        update(FIRST to text("a"))

        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
        assertNull(MmkvManager.decodeSubscription(GROUP))
    }

    @Test
    fun `a config that will be first is selected before anything is deleted`() {
        group(links = FIRST)
        update(FIRST to text("dead", "tied-first", "tied-second"))
        MmkvManager.setSelectServer(guid("dead"))
        delays += mapOf("dead" to -1L, "tied-first" to 100L, "tied-second" to 100L)
        val selections = mutableListOf<String?>()
        duringStage = { selections += selected() }

        update()

        assertEquals(List(3) { "tied-first" }, selections)
        assertEquals(listOf("tied-first", "tied-second"), names())
        assertEquals("tied-first", selected())
    }

    @Test
    fun `clearing the box during the test stops the clean-up and leaves nothing waiting`() {
        startTestWith { group(links = "", url = OPTIONAL) }

        assertUntouchedByCleanUp()
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    @Test
    fun `disabling the group during the test stops the clean-up until it is enabled`() {
        startTestWith { group(links = FIRST, enabled = false) }

        assertUntouchedByCleanUp()
        group(links = FIRST)
        assertResumesFromTheTest()
    }

    @Test
    fun `deleting the group during the test leaves the selection and nothing waiting`() {
        group(links = SECOND, id = "other")
        startTestWith {
            MmkvManager.removeSubscription(GROUP)
            MmkvManager.setSelectServer("elsewhere")
        }

        assertEquals("elsewhere", MmkvManager.getSelectServer())
        assertEquals(emptyList<Int>(), stages)
        assertNull(MmkvManager.decodeWaitingUpdate(GROUP))
    }

    @Test
    fun `nothing is added when the waiting test cannot be saved`() {
        group(links = FIRST)
        whenever(InMemoryStorage.waitingUpdates.encode(any<String>(), any<String>())).thenReturn(false)

        update(FIRST to text("a"))

        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `downloads are applied later when adding them fails`() {
        group(links = FIRST)
        whenever(InMemoryStorage.main.encode(eq("SUB_SERVERS_$GROUP"), any<String>())).thenReturn(false)
        update(FIRST to text("slow", "dead", "fast"))
        whenever(InMemoryStorage.main.encode(eq("SUB_SERVERS_$GROUP"), any<String>())).thenAnswer {
            InMemoryStorage.mainValues[it.getArgument(0)] = it.getArgument(1)
            true
        }
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)

        assertResumesFromTheTest()
    }

    /** Runs the test over three configs with "slow" selected, and makes the edit before it ends. */
    private fun startTestWith(edit: () -> Unit) {
        group(links = FIRST)
        update(FIRST to text("slow", "dead", "fast"))
        MmkvManager.setSelectServer(guid("slow"))
        delays += mapOf("slow" to 300L, "dead" to -1L, "fast" to 100L)
        duringTest = { edit() }
        update()
    }

    private fun assertUntouchedByCleanUp() {
        assertEquals(listOf("slow", "dead", "fast"), names())
        assertEquals("slow", selected())
        assertEquals(emptyList<Int>(), stages)
    }

    /** Adds the config, then turns the VPN on during its test and leaves it on. */
    private fun interruptTest(host: String) {
        duringTest = { coreAnswers = { true } }
        update(FIRST to text(host))
        duringTest = {}
    }

    private fun assertResumesFromTheTest() {
        assertEquals(listOf(GROUP), MmkvManager.decodeWaitingGroups())
        downloads.clear()
        duringTest = {}
        coreAnswers = { false }

        resume()

        assertEquals(emptyList<String>(), downloads)
        assertEquals(listOf("fast", "slow"), names())
        assertEquals("fast", selected())
        assertEquals(emptyList<String>(), MmkvManager.decodeWaitingGroups())
    }

    private fun waitWith(host: String) {
        coreAnswers = { true }
        update(FIRST to text(host))
        coreAnswers = { false }
    }

    private fun resume() = runBlocking { coordinator.resume() }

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

    private fun names() = MmkvManager.decodeServerList(GROUP).map(::name)

    private fun name(guid: String) = MmkvManager.decodeServerConfig(guid)?.remarks

    private fun guid(name: String) = MmkvManager.decodeServerList(GROUP).first { name(it) == name }

    private fun selected() = MmkvManager.getSelectServer()?.let(::name)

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
