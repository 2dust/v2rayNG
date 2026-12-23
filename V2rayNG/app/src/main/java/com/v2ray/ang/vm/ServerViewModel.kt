package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.CertificateFingerprintManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.server.ServerUiState
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared ViewModel for outbound profiles.
 * Encapsulates server configuration loading, validation, saving, deletion, and CA256 cert fetching.
 */
class ServerViewModel(application: Application) : BaseViewModel(application) {

    fun loadConfig(editGuid: String, serverConfigType: EConfigType): ProfileItem {
        val existingConfig = MmkvManager.decodeServerConfig(editGuid)
        return existingConfig ?: ProfileItem.create(serverConfigType)
    }

    fun validateBasicConfig(state: ServerUiState): Boolean {
        val remarksErr = state.remarks.isBlank()
        val addressErr = state.address.isBlank()
        val portErr = invalidPort(state.configType, state.port)

        state.isRemarksError = remarksErr
        state.isAddressError = addressErr
        state.isPortError = portErr

        return !(remarksErr || addressErr || portErr)
    }

    fun validateCommonConfig(state: ServerUiState, config: ProfileItem): Boolean {
        if (config.password.isNullOrBlank()) state.isPasswordError = true
        if (passwordError(config) != null) return false
        val error = configError(config) ?: return true
        toast(error)
        return false
    }

    private fun passwordError(config: ProfileItem): Int? {
        if (!config.password.isNullOrBlank()) return null
        return when (config.configType) {
            EConfigType.VMESS, EConfigType.VLESS -> R.string.server_lab_id
            EConfigType.TROJAN, EConfigType.SHADOWSOCKS, EConfigType.HYSTERIA2 -> R.string.server_lab_id3
            else -> null
        }
    }

    private fun configError(config: ProfileItem): Int? = when {
        config.configType == EConfigType.TROJAN && config.security.isNullOrBlank() -> R.string.server_lab_stream_security
        !config.xhttpExtra.isNullOrBlank() && JsonUtil.parseString(config.xhttpExtra) == null -> R.string.server_lab_xhttp_extra
        !config.finalMask.isNullOrBlank() && JsonUtil.parseString(config.finalMask) == null -> R.string.server_lab_final_mask
        !config.xdriveExtra.isNullOrBlank() && JsonUtil.parseString(config.xdriveExtra) == null -> R.string.server_lab_xdrive_extra
        else -> null
    }

    fun saveServer(
        editGuid: String,
        isRunning: Boolean,
        subscriptionId: String?,
        state: ServerUiState,
        initialConfig: ProfileItem,
        validateProtocolConfig: (ProfileItem) -> Boolean = { true },
        onSaved: (String, Boolean) -> Unit
    ): Boolean {
        if (!validateBasicConfig(state)) return false
        val config = state.toProfileItem(initialConfig)
        if (!validateCommonConfig(state, config)) return false
        if (!validateProtocolConfig(config)) return false

        val savedGuid = persistServer(editGuid, subscriptionId, config)
        onSaved(savedGuid, isRunning)
        return true
    }

    private fun persistServer(editGuid: String, subscriptionId: String?, config: ProfileItem): String {
        config.description = AngConfigManager.generateDescription(config)
        if (config.subscriptionId.isEmpty() && !subscriptionId.isNullOrEmpty()) {
            config.subscriptionId = subscriptionId
        }
        val savedGuid = MmkvManager.encodeServerConfig(editGuid, config)
        toastSuccess(R.string.toast_success)
        return savedGuid
    }

    fun deleteServer(guid: String, onDeleted: (String) -> Unit = {}): Boolean {
        if (guid.isEmpty() || guid == MmkvManager.getSelectServer()) {
            toast(R.string.toast_action_not_allowed)
            return false
        }
        MmkvManager.removeServer(guid)
        onDeleted(guid)
        return true
    }

    internal data class ProfileSaved(val guid: String) : ViewModelEvent
    internal object ProfileDeleted : ViewModelEvent

    /** Validate before scheduling a write so an editor can focus the offending field immediately. */
    internal fun saveOutbound(guid: String, subscriptionId: String?, config: ProfileItem): Int? {
        val error = if (config.remarks.isBlank()) R.string.server_lab_remarks
        else endpointError(config) ?: passwordError(config) ?: configError(config) ?: normalizeOutboundProtocol(config)
        if (error != null) {
            toast(error)
            return error
        }
        writeProfile("save", guid) {
            ProfileSaved(persistServer(guid, subscriptionId, config))
        }
        return null
    }

    internal fun policyFallbacks(): List<String> {
        val profiles = MmkvManager.decodeAllServerList().asSequence().mapNotNull(MmkvManager::decodeServerConfig)
            .filter { it.remarks.isNotBlank() && it.remarks == it.remarks.trim() }
            .distinctBy { it.remarks }
            .filterNot { it.configType.isComplexType() }
            .map { it.remarks }
        return (AppConfig.BUILTIN_OUTBOUND_TAGS + profiles).filter { it != AppConfig.TAG_PROXY }
    }

    internal fun saveGroup(guid: String, profile: ProfileItem) = writeProfile("save", guid) {
        if (profile.configType == EConfigType.PROXYCHAIN && !validateChain(guid, profile)) return@writeProfile null
        val savedGuid = when {
            guid.isEmpty() -> MmkvManager.encodeServerConfig(guid, profile)
            MmkvManager.updateServerConfig(guid, profile) -> guid
            else -> {
                toastError(R.string.toast_server_not_found_in_group)
                return@writeProfile null
            }
        }
        toastSuccess(R.string.toast_success)
        ProfileSaved(savedGuid)
    }

    private fun validateChain(guid: String, profile: ProfileItem): Boolean {
        val members = profile.proxyChainProfileList.orEmpty()
        if (members.any(String::isBlank)) {
            toast(R.string.server_proxy_chain_members_unselected)
            return false
        }
        if (members.size < 2) {
            toast(R.string.server_proxy_chain_members_insufficient)
            return false
        }
        val invalid = members - MmkvManager.proxyChainMemberRemarks(guid, profile)
        if (invalid.isEmpty()) return true
        toast(getString(R.string.server_proxy_chain_members_invalid, invalid.joinToString(", ")))
        return false
    }

    internal fun deleteOutbound(guid: String) = writeProfile("delete", guid) {
        if (deleteServer(guid)) ProfileDeleted else null
    }

    private fun writeProfile(operation: String, guid: String, write: () -> ViewModelEvent?) {
        if (_isLoading.value) return
        launchLoading {
            try {
                val result = withContext(Dispatchers.IO) { write() }
                if (result != null) _viewModelEvent.send(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to $operation profile (guid=$guid)", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun fetchCertificateFingerprint(temp: ProfileItem, state: ServerUiState) {
        if (state.address.isBlank()) {
            toast(R.string.server_lab_address)
            return
        }
        if (state.configType != EConfigType.HYSTERIA2 && (state.port.toIntOrNull() ?: 0) <= 0) {
            toast(R.string.server_lab_port)
            return
        }

        viewModelScope.launch {
            state.isFetchingCert = true
            try {
                val sha256 = withContext(Dispatchers.IO) {
                    CertificateFingerprintManager.fetchForManualFill(temp)
                }
                if (!state.matchesFingerprintRequest(temp)) return@launch
                if (sha256.isNullOrBlank()) {
                    toast(R.string.toast_fetch_cert_sha256_failed)
                } else {
                    state.pinnedCA256 = sha256
                    toastSuccess(R.string.toast_fetch_cert_sha256_success)
                }
            } finally {
                state.isFetchingCert = false
            }
        }
    }

    private fun ServerUiState.matchesFingerprintRequest(request: ProfileItem): Boolean =
        address == request.server && port == request.serverPort && sni == request.sni &&
            streamSecurity == request.security && pinnedCA256 == request.pinnedCA256 &&
            (configType != EConfigType.MASQUE || alpn == request.alpn)

    private fun endpointError(profile: ProfileItem): Int? = when {
        profile.server.isNullOrBlank() -> R.string.server_lab_address
        invalidPort(profile.configType, profile.serverPort) -> R.string.server_lab_port
        else -> null
    }

    internal suspend fun fetchCertificateFingerprint(profile: ProfileItem): String? {
        endpointError(profile)?.let {
            toast(it)
            return null
        }
        val sha256 = withContext(Dispatchers.IO) { CertificateFingerprintManager.fetchForManualFill(profile) }
        if (sha256.isNullOrBlank()) {
            toast(R.string.toast_fetch_cert_sha256_failed)
            return null
        }
        toastSuccess(R.string.toast_fetch_cert_sha256_success)
        return sha256
    }
}

private fun invalidPort(type: EConfigType, port: String?) =
    type != EConfigType.HYSTERIA2 && (port?.toIntOrNull() ?: 0) <= 0

internal const val DEFAULT_MASQUE_ALPN = "h3"

// The phone activities supply these protocol rules via validateProtocolConfig.
internal fun normalizeOutboundProtocol(config: ProfileItem): Int? {
    when (config.configType) {
        EConfigType.HYSTERIA2 -> if (config.security.isNullOrBlank()) config.security = AppConfig.TLS
        EConfigType.MASQUE -> {
            if (!config.headers.isNullOrBlank()) {
                val headers = JsonUtil.fromJsonSafe(config.headers.orEmpty(), JsonObject::class.java)
                if (headers == null || headers.entrySet().any { !it.value.isJsonPrimitive || !it.value.asJsonPrimitive.isString }) {
                    return R.string.sub_setting_request_headers
                }
            }
            val alpn = config.alpn.orEmpty().trim().ifEmpty { DEFAULT_MASQUE_ALPN }
            if (alpn != "h2" && alpn != DEFAULT_MASQUE_ALPN) return R.string.server_lab_stream_alpn
            config.security = AppConfig.TLS
            config.insecure = false
            config.alpn = alpn
        }
        else -> Unit
    }
    return null
}
