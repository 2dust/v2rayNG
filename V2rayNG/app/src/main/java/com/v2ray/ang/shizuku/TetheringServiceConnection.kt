package com.v2ray.ang.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import rikka.shizuku.Shizuku

/** Main-thread owner of the SDK binding shared by the screen and the sync receiver. */
internal object TetheringServiceConnection {
    sealed interface State {
        data object Disconnected : State
        sealed interface Active : State {
            val callback: ServiceConnection
        }
        class Binding(override val callback: ServiceConnection) : Active
        class Connected(override val callback: ServiceConnection, val service: IShizukuTetheringService) : Active
    }

    private val handler = Handler(Looper.getMainLooper())
    private val args by lazy { ShizukuTetheringService.createUserServiceArgs() }
    private val current = MutableStateFlow<State>(State.Disconnected)
    val state = current.asStateFlow()

    suspend fun connect(): State.Connected? {
        val connected = current.value as? State.Connected
        if (connected != null && !connected.service.asBinder().isBinderAlive) invalidate(connected)
        return when (val initial = current.value) {
            is State.Connected -> initial
            is State.Binding -> awaitBinding(initial)
            State.Disconnected -> bind()?.let { awaitBinding(it) }
        }
    }

    private suspend fun awaitBinding(binding: State.Binding): State.Connected? =
        (state.first { it !== binding } as? State.Connected)?.takeIf { it.callback === binding.callback }

    private fun bind(): State.Binding? {
        val available = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!available) return null

        val callback = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                // Post outside the SDK's callback iteration before waking up either client.
                handler.post {
                    if ((current.value as? State.Binding)?.callback === this) {
                        current.value = State.Connected(this, IShizukuTetheringService.Stub.asInterface(binder))
                    }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                handler.post {
                    val lost = current.value as? State.Active ?: return@post
                    if (lost.callback !== this) return@post
                    current.value = State.Disconnected
                    // Losing only the UserService does not fire the server death listener.
                    // Let the daemon replay its launch or hand off the paused TUN.
                    if (lost is State.Connected && Shizuku.pingBinder()) {
                        MessageHelper.sendMsg2Service(AngApplication.application, AppConfig.MSG_SYNC_HOTSPOT_CONFIG, "")
                    }
                }
            }
        }
        val binding = State.Binding(callback)
        current.value = binding
        try {
            Shizuku.bindUserService(args, callback)
        } catch (error: RuntimeException) {
            LogUtil.e(AppConfig.TAG, "Unable to bind Shizuku tethering service", error)
            disconnect(binding)
            return null
        }
        handler.postDelayed({ disconnect(binding) }, BIND_TIMEOUT_MS)
        return binding
    }

    fun invalidate(connection: State.Connected) = disconnect(connection)

    private fun disconnect(expected: State.Active) {
        if (current.value !== expected) return
        // This drops only the SDK binding, not the daemon or its protected upstream. Do it
        // before publishing Disconnected, since observers can immediately start a fresh bind.
        runCatching { Shizuku.unbindUserService(args, expected.callback, false) }
            .onFailure { LogUtil.w(AppConfig.TAG, "Unable to unbind Shizuku tethering service", it) }
        current.value = State.Disconnected
    }

    private const val BIND_TIMEOUT_MS = 5_000L
}
