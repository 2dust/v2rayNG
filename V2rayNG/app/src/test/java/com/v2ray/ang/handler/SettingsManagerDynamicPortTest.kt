package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap

class SettingsManagerDynamicPortTest {

    /**
     * Simulates multi-process MMKV storage shared across independent app processes
     * (UI, :daemon, :tasks, :bg) without any process-local memory cache.
     */
    private class FakeMultiProcessSettings {
        val entries = ConcurrentHashMap<String, Any>()

        fun processClient(
            isXray: Boolean = true,
            randomPortProvider: () -> Int = { superNextRandomPort() },
        ): SettingsManager.SocksPortStore {
            return object : SettingsManager.SocksPortStore {
                override fun isDynamicSocksPort(): Boolean =
                    entries[AppConfig.PREF_DYNAMIC_SOCKS_PORT] as? Boolean ?: false

                override fun getStaticSocksPortRaw(): String? =
                    entries[AppConfig.PREF_SOCKS_PORT] as? String

                override fun getRuntimeSocksPort(): Int =
                    entries[AppConfig.PREF_RUNTIME_SOCKS_PORT] as? Int ?: 0

                override fun setRuntimeSocksPort(port: Int) {
                    entries[AppConfig.PREF_RUNTIME_SOCKS_PORT] = port
                }

                override fun clearRuntimeSocksPort() {
                    entries.remove(AppConfig.PREF_RUNTIME_SOCKS_PORT)
                }

                override fun isXray(): Boolean = isXray

                override fun nextRandomSocksPort(): Int = randomPortProvider()
            }
        }

        private fun superNextRandomPort(): Int {
            return kotlin.random.Random.nextInt(10000, 65535)
        }
    }

    private lateinit var sharedStorage: FakeMultiProcessSettings

    @BeforeEach
    fun setUp() {
        sharedStorage = FakeMultiProcessSettings()
        SettingsManager.resetSocksPortStore()
    }

    @AfterEach
    fun tearDown() {
        SettingsManager.resetSocksPortStore()
    }

    private fun <T> inProcess(store: SettingsManager.SocksPortStore, block: () -> T): T {
        SettingsManager.socksPortStore = store
        return block()
    }

    @Test
    fun refreshedPortInUiProcessIsVisibleAcrossDaemonAndTasksProcesses() {
        sharedStorage.entries[AppConfig.PREF_DYNAMIC_SOCKS_PORT] = true
        val uiProcess = sharedStorage.processClient(isXray = true)
        val daemonProcess = sharedStorage.processClient(isXray = true)
        val tasksProcess = sharedStorage.processClient(isXray = true)

        val generatedPort = inProcess(uiProcess) {
            SettingsManager.refreshRuntimeSocksPort()
        }

        assertNotNull(generatedPort)
        assertTrue(generatedPort!! in 10000..65534)
        assertEquals(generatedPort, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        assertEquals(generatedPort, inProcess(daemonProcess) { SettingsManager.getSocksPort() })
        assertEquals(generatedPort, inProcess(daemonProcess) { SettingsManager.getHttpPort() })
        assertEquals(generatedPort, inProcess(tasksProcess) { SettingsManager.getSocksPort() })
        assertEquals(generatedPort, inProcess(tasksProcess) { SettingsManager.getHttpPort() })
    }

    @Test
    fun secondRefreshImmediatelyUpdatesOtherProcessesWithoutStaleCache() {
        sharedStorage.entries[AppConfig.PREF_DYNAMIC_SOCKS_PORT] = true
        val generatedPorts = ArrayDeque(listOf(23456, 34567))
        val uiProcess = sharedStorage.processClient { generatedPorts.removeFirst() }
        val daemonProcess = sharedStorage.processClient { generatedPorts.removeFirst() }
        val tasksProcess = sharedStorage.processClient()

        val firstPort = inProcess(uiProcess) { SettingsManager.refreshRuntimeSocksPort() }
        assertEquals(23456, firstPort)
        assertEquals(firstPort, inProcess(daemonProcess) { SettingsManager.getSocksPort() })
        assertEquals(firstPort, inProcess(tasksProcess) { SettingsManager.getHttpPort() })

        // Simulate a restart (either UI or :daemon MSG_STATE_RESTART) generating a new port.
        val secondPort = inProcess(daemonProcess) { SettingsManager.refreshRuntimeSocksPort() }
        assertEquals(34567, secondPort)
        assertNotEquals(firstPort, secondPort)
        assertEquals(secondPort, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        assertEquals(secondPort, inProcess(uiProcess) { SettingsManager.getHttpPort() })
        assertEquals(secondPort, inProcess(tasksProcess) { SettingsManager.getSocksPort() })
        assertEquals(secondPort, inProcess(tasksProcess) { SettingsManager.getHttpPort() })
    }

    @Test
    fun coldReadWhenRuntimePortIsUnsetOrInvalidGeneratesPersistsAndSharesAcrossProcesses() {
        sharedStorage.entries[AppConfig.PREF_DYNAMIC_SOCKS_PORT] = true
        val daemonProcess = sharedStorage.processClient()
        val uiProcess = sharedStorage.processClient()
        val tasksProcess = sharedStorage.processClient()

        val coldPort = inProcess(daemonProcess) { SettingsManager.getSocksPort() }
        assertTrue(coldPort in 10000..65534)
        assertEquals(coldPort, sharedStorage.entries[AppConfig.PREF_RUNTIME_SOCKS_PORT])
        assertEquals(coldPort, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        assertEquals(coldPort, inProcess(tasksProcess) { SettingsManager.getHttpPort() })

        // Out-of-range stored values must also be replaced and persisted.
        for (invalidPort in listOf(0, -1, 9999, 65535)) {
            sharedStorage.entries[AppConfig.PREF_RUNTIME_SOCKS_PORT] = invalidPort
            val regenerated = inProcess(daemonProcess) { SettingsManager.getSocksPort() }
            assertTrue(regenerated in 10000..65534)
            assertEquals(regenerated, sharedStorage.entries[AppConfig.PREF_RUNTIME_SOCKS_PORT])
            assertEquals(regenerated, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        }
    }

    @Test
    fun dynamicPortDisabledUsesStaticPortAndClearsStaleRuntimePort() {
        sharedStorage.entries[AppConfig.PREF_DYNAMIC_SOCKS_PORT] = false
        sharedStorage.entries[AppConfig.PREF_RUNTIME_SOCKS_PORT] = 45678
        val uiProcess = sharedStorage.processClient(isXray = true)
        val nonXrayProcess = sharedStorage.processClient(isXray = false)

        assertEquals(10808, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        assertEquals(10808, inProcess(uiProcess) { SettingsManager.getHttpPort() })
        assertEquals(10809, inProcess(nonXrayProcess) { SettingsManager.getHttpPort() })

        assertNull(inProcess(uiProcess) { SettingsManager.refreshRuntimeSocksPort() })
        assertNull(sharedStorage.entries[AppConfig.PREF_RUNTIME_SOCKS_PORT])

        sharedStorage.entries[AppConfig.PREF_SOCKS_PORT] = "20808"
        assertEquals(20808, inProcess(uiProcess) { SettingsManager.getSocksPort() })
        assertEquals(20808, inProcess(uiProcess) { SettingsManager.getHttpPort() })
        assertEquals(20809, inProcess(nonXrayProcess) { SettingsManager.getHttpPort() })
    }
}
