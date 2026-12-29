package com.v2ray.ang.dto

import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.v2ray.ang.AppConfig
import com.v2ray.ang.enums.EConfigType

data class V2rayConfig(
    var remarks: String? = null,
    var stats: Any? = null,
    val log: LogBean,
    var policy: PolicyBean? = null,
    val inbounds: ArrayList<InboundBean>,
    var outbounds: ArrayList<OutboundBean>,
    var dns: DnsBean? = null,
    val routing: RoutingBean,
    val api: Any? = null,
    val transport: Any? = null,
    val reverse: Any? = null,
    var fakedns: Any? = null,
    val browserForwarder: Any? = null,
    var observatory: Any? = null,
    var burstObservatory: Any? = null
) {

    data class LogBean(
        val access: String? = null,
        val error: String? = null,
        var loglevel: String? = null,
        val dnsLog: Boolean? = null
    )

    data class InboundBean(
        var tag: String,
        var port: Int?,
        var protocol: String,
        var listen: String? = null,
        var settings: InSettingsBean? = null,
        var sniffing: SniffingBean? = null,
        val streamSettings: Any? = null,
        val allocate: Any? = null
    ) {

        data class InSettingsBean(
            var auth: String? = null,
            var udp: Boolean? = null,
            var userLevel: Int? = null,
            var accounts: List<SocksAccountBean>? = null,
            var name: String? = null,

            var mtu: Int? = null
        ) {
            data class SocksAccountBean(
                var user: String = "",
                var pass: String = ""
            )
        }

        data class SniffingBean(
            var enabled: Boolean,
            val destOverride: ArrayList<String>,
            val metadataOnly: Boolean? = null,
            var routeOnly: Boolean? = null
        )
    }

    data class OutboundBean(
        var tag: String = "proxy",
        var protocol: String,
        var settings: OutSettingsBean? = null,
        var streamSettings: StreamSettingsBean? = null,
        val sendThrough: String? = null,
        var targetStrategy: String? = null
    ) {
        data class OutSettingsBean(
            /*Common */
            var address: Any? = null,
            var port: Int? = null,
            var level: Int? = null,
            var email: String? = null,
            /*HTTP/SOCKS*/
            var user: String? = null,
            var pass: String? = null,
            var headers: Map<String, String>? = null,
            /*VMess/VLESS*/
            var id: String? = null,
            var security: String? = null,
            var encryption: String? = null,
            /*VLESS*/
            var flow: String? = null,
            /*Trojan/Shadowsocks*/
            var password: String? = null,
            /*Shadowsocks*/
            var method: String? = null,
            /*Hysteria/Hysteria2*/
            var version: Int? = null,
            /*Wireguard*/
            var secretKey: String? = null,
            val peers: List<WireGuardBean>? = null,
            var reserved: List<Int>? = null,
            var mtu: Int? = null,
            var remoteDNS: List<String>? = null,
            var multiplex: MuxBean? = null,
            /*Freedom*/
            var firewall: List<FreedomFirewallBean>? = null,
        ) {
            data class FreedomFirewallBean(
                var action: String? = null,
                var network: Any? = null,
                var port: Any? = null,
                var ip: List<String>? = null,
                var delay: Any? = null,
                var logLevel: String? = null,
                var reply: ReplyBean? = null,
            ) {
                data class ReplyBean(
                    var type: String = "none",
                    var customResponseData: String? = null,
                )
            }

            data class WireGuardBean(
                var publicKey: String = "",
                var preSharedKey: String? = null,
                var endpoint: String = ""
            )

            data class MuxBean(
                var maxInnerConns: Int? = null,
                var xudpMaxInnerConns: Int? = null,
                var xudpProxyUDP443: String? = null,
                var maxReuseTimes: Int? = null,
                var xudpMaxReuseTimes: Int? = null,
            )
        }

        data class StreamSettingsBean(
            var network: String? = AppConfig.DEFAULT_NETWORK,
            var method: String? = null,
            var security: String? = null,
            var rawSettings: TcpSettingsBean? = null,
            var tcpSettings: TcpSettingsBean? = null,
            var kcpSettings: KcpSettingsBean? = null,
            var wsSettings: WsSettingsBean? = null,
            var httpupgradeSettings: HttpupgradeSettingsBean? = null,
            var xhttpSettings: XhttpSettingsBean? = null,
            var httpSettings: HttpSettingsBean? = null,
            var tlsSettings: TlsSettingsBean? = null,
            var quicSettings: QuicSettingBean? = null,
            var realitySettings: TlsSettingsBean? = null,
            var grpcSettings: GrpcSettingsBean? = null,
            var hysteriaSettings: HysteriaSettingsBean? = null,
            var masqueSettings: MasqueSettingsBean? = null,
            var xdriveSettings: XdriveSettingsBean? = null,
            var finalmask: Any? = null,
            val dsSettings: Any? = null,
            var sockopt: SockoptBean? = null
        ) {

            data class TcpSettingsBean(
                var header: HeaderBean = HeaderBean(),
                val acceptProxyProtocol: Boolean? = null
            ) {
                data class HeaderBean(
                    var type: String = "none",
                    var request: RequestBean? = null,
                    var response: Any? = null
                ) {
                    data class RequestBean(
                        var path: List<String> = ArrayList(),
                        var headers: HeadersBean = HeadersBean(),
                        val version: String? = null,
                        val method: String? = null
                    ) {
                        data class HeadersBean(
                            var Host: List<String>? = ArrayList(),
                            @SerializedName("User-Agent")
                            val userAgent: List<String>? = null,
                            @SerializedName("Accept-Encoding")
                            val acceptEncoding: List<String>? = null,
                            val Connection: List<String>? = null,
                            val Pragma: Any? = null
                        )
                    }
                }
            }

            data class KcpSettingsBean(
                var mtu: Int = 1350,
                var tti: Int = 50,
                var uplinkCapacity: Int = 12,
                var downlinkCapacity: Int = 100,
                var congestion: Boolean = false,
                var readBufferSize: Int = 1,
                var writeBufferSize: Int = 1
            )

            data class WsSettingsBean(
                var path: String? = null,
                var host: String? = null,
                var headers: Map<String, String>? = null,
                val maxEarlyData: Int? = null,
                val useBrowserForwarding: Boolean? = null,
                val acceptProxyProtocol: Boolean? = null
            )

            data class HttpupgradeSettingsBean(
                var path: String? = null,
                var host: String? = null,
                val acceptProxyProtocol: Boolean? = null
            )

            data class XhttpSettingsBean(
                var path: String? = null,
                var host: String? = null,
                var mode: String? = null,
                var extra: Any? = null,
            )

            data class HttpSettingsBean(
                var host: List<String> = ArrayList(),
                var path: String? = null
            )

            data class SockoptBean(
                var TcpNoDelay: Boolean? = null,
                var tcpKeepAliveIdle: Int? = null,
                var tcpFastOpen: Boolean? = null,
                var tproxy: String? = null,
                var mark: Int? = null,
                var dialerProxy: String? = null,
                var domainStrategy: String? = null,
                var addressPortStrategy: String? = null,
                var happyEyeballs: HappyEyeballsBean? = null,
            )

            data class HappyEyeballsBean(
                var prioritizeIPv6: Boolean? = null,
                var maxConcurrentTry: Int? = 4,
                var tryDelayMs: Int? = 250, // ms
                var interleave: Int? = null,
            )

            data class TlsSettingsBean(
                var allowInsecure: Boolean = false,
                var serverName: String? = null,
                val alpn: List<String>? = null,
                val minVersion: String? = null,
                val maxVersion: String? = null,
                val preferServerCipherSuites: Boolean? = null,
                val cipherSuites: String? = null,
                val fingerprint: String? = null,
                val certificates: List<Any>? = null,
                val disableSystemRoot: Boolean? = null,
                val enableSessionResumption: Boolean? = null,
                var echConfigList: String? = null,
                var verifyPeerCertByName: String? = null,
                var pinnedPeerCertSha256: String? = null,
                val rejectUnknownSni: Boolean? = null,
                val curvePreferences: List<String>? = null,
                val echSockopt: SockoptBean? = null,
                val useSystemCA: Boolean? = null,
                // REALITY settings
                var publicKey: String? = null,
                var shortId: String? = null,
                var spiderX: String? = null,
                var mldsa65Verify: String? = null
            )

            data class QuicSettingBean(
                var security: String = "none",
                var key: String = "",
                var header: HeaderBean = HeaderBean()
            ) {
                data class HeaderBean(var type: String = "none")
            }

            data class GrpcSettingsBean(
                var serviceName: String = "",
                var authority: String? = null,
                var multiMode: Boolean? = null,
                var idle_timeout: Int? = null,
                var health_check_timeout: Int? = null
            )

            data class HysteriaSettingsBean(
                var version: Int,
                var auth: String? = null
            )

            data class MasqueSettingsBean(
                var host: String? = null,
                var path: String? = null,
                var user: String? = null,
                var pass: String? = null,
                var headers: Map<String, String>? = null,
                var warp: WarpBean? = null
            ) {
                data class WarpBean(
                    var privateKey: String,
                    var publicKey: String,
                    var address: List<String>
                )
            }

            /**
             * Mirrors Xray-core `XDriveConfig` (infra/conf/transport_method.go). Every field is
             * optional so that a user-supplied extra JSON object can be deserialized into it.
             */
            data class XdriveSettingsBean(
                var service: String? = null,
                var remoteFolder: String? = null,
                var secrets: List<String>? = null,
                var segmentBytes: Int? = null,
                var flushIntervalMs: Int? = null,
                var pollIntervalMs: Int? = null,
                var maxPollIntervalMs: Int? = null,
                var sessionTtlSeconds: Int? = null,
                var concurrency: Int? = null,
                var eagerWindowMs: Int? = null,
                var holeTimeoutMs: Int? = null,
                var template: JsonObject? = null,
                var s3: S3Bean? = null,
                var xmux: XmuxSettingsBean? = null
            ) {
                data class S3Bean(
                    var endpoint: String? = null,
                    var region: String? = null,
                    var bucket: String? = null,
                    var pathStyle: Boolean? = null
                )

                data class XmuxSettingsBean(
                    var maxConnections: Any? = null,
                    var maxConcurrency: Any? = null,
                    var cMaxReuseTimes: Any? = null,
                    var hMaxRequestTimes: Any? = null,
                    var hMaxReusableSecs: Any? = null,
                    var hKeepAlivePeriod: Any? = null
                )
            }

            //https://xtls.github.io/config/transport.html#finalmaskobject
            data class FinalMaskBean(
                var tcp: List<MaskBean>? = null,
                var udp: List<MaskBean>? = null,
                var quicParams: QuicParamsBean? = null
            ) {
                data class MaskBean(
                    var type: String,
                    var settings: MaskSettingsBean? = null
                ) {
                    data class MaskSettingsBean(
                        val password: String? = null,
                        val header: String? = null,
                        val value: String? = null,
                        // udphot
                        val mode: String? = null,
                        val interval: String? = null,
                        val remotePorts: String? = null,
                        // fragment
                        val packets: String? = null,
                        val length: String? = null,
                        val delay: String? = null,
                        val maxSplit: String? = null,
                        // noise
                        val reset: Int? = null,
                        val noise: List<NoiseMaskBean>? = null,
                        // Lua script file (.lua path); only with "noise"
                        val script: String? = null,
                        val packetSize: String? = null
                    ) {
                        data class NoiseMaskBean(
                            val rand: String? = null,
                            // val randRange: String? = null,
                            // val type: String? = null,
                            // val packet: String? = null,
                            val delay: String? = null,
                        )
                    }
                }

                data class QuicParamsBean(
                    var congestion: String? = null,
                    var brutalUp: String? = null,
                    var brutalDown: String? = null,
                )
            }
        }

        fun getServerAddress(): String? {
            return if (protocol.equals(EConfigType.WIREGUARD.name, true)) {
                settings?.peers?.firstOrNull()?.endpoint?.substringBeforeLast(":")
            } else {
                settings?.address as? String
            }
        }

        fun getServerPort(): Int? {
            return if (protocol.equals(EConfigType.WIREGUARD.name, true)) {
                settings?.peers?.firstOrNull()?.endpoint?.substringAfterLast(":")?.toIntOrNull()
            } else {
                settings?.port
            }
        }

        fun ensureSockopt(): StreamSettingsBean.SockoptBean {
            val stream = streamSettings ?: StreamSettingsBean().also {
                streamSettings = it
            }

            val sockopt = stream.sockopt ?: StreamSettingsBean.SockoptBean().also {
                stream.sockopt = it
            }

            return sockopt
        }
    }

    data class DnsBean(
        var servers: ArrayList<Any>? = null,
        var hosts: Map<String, Any>? = null,
        val clientIp: String? = null,
        val disableCache: Boolean? = null,
        val queryStrategy: String? = null,
        val disableFallbackIfMatch: Boolean? = null,
        var serveStale: Boolean? = null,
        var enableParallelQuery: Boolean? = null,
        val tag: String? = null,
        // Lua script file (.lua path)
        var script: String? = null
    ) {
        data class ServersBean(
            var address: String = "",
            var port: Int? = null,
            var domains: List<String>? = null,
            var expectIPs: List<String>? = null,
            val clientIp: String? = null,
            val skipFallback: Boolean? = null,
            val finalQuery: Boolean? = null,
            val tag: String? = null,
        )
    }

    data class RoutingBean(
        var domainStrategy: String,
        var domainMatcher: String? = null,
        var rules: ArrayList<RulesBean>,
        var balancers: List<BalancerBean>? = null,
        // Lua script file (.lua path); cannot be used with domainStrategy/rules
        var script: String? = null
    ) {

        data class RulesBean(
            var type: String = "field",
            var ip: List<String>? = null,
            var domain: List<String>? = null,
            var process: List<String>? = null,
            var outboundTag: String? = null,
            var balancerTag: String? = null,
            var port: String? = null,
            val sourcePort: String? = null,
            val network: String? = null,
            val source: List<String>? = null,
            val user: List<String>? = null,
            var inboundTag: List<String>? = null,
            val protocol: List<String>? = null,
            val attrs: String? = null,
            val domainMatcher: String? = null
        )

        data class BalancerBean(
            val tag: String,
            val selector: List<String>,
            val fallbackTag: String? = null,
            val strategy: StrategyObject? = null
        )

        data class StrategyObject(
            val type: String = "random", // "random" | "roundRobin" | "leastPing" | "leastLoad"
            val settings: StrategySettingsObject? = null
        )

        data class StrategySettingsObject(
            val expected: Int? = null,
            val maxRTT: String? = null,
            val tolerance: Double? = null,
            val baselines: List<String>? = null,
            val costs: List<CostObject>? = null
        )

        data class CostObject(
            val regexp: Boolean = false,
            val match: String,
            val value: Double
        )
    }

    data class PolicyBean(
        var levels: Map<String, LevelBean>,
        var system: Any? = null
    ) {
        data class LevelBean(
            var handshake: Int? = null,
            var connIdle: Int? = null,
            var uplinkOnly: Int? = null,
            var downlinkOnly: Int? = null,
            val statsUserUplink: Boolean? = null,
            val statsUserDownlink: Boolean? = null,
            var bufferSize: Int? = null
        )
    }

    data class ObservatoryObject(
        val subjectSelector: List<String>,
        val probeUrl: String,
        val probeInterval: String,
        val enableConcurrency: Boolean = false
    )

    data class BurstObservatoryObject(
        val subjectSelector: List<String>,
        val pingConfig: PingConfigObject
    ) {
        data class PingConfigObject(
            val destination: String,
            val connectivity: String? = null,
            val httpMethod: String? = null,
            val interval: String,
            val sampling: Int,
            val timeout: String? = null
        )
    }

    data class FakednsBean(
        var ipPool: String = "198.18.0.0/15",
        var poolSize: Int = 10000
    ) // roughly 10 times smaller than total ip pool

    fun getProxyOutbound(): OutboundBean? {
        outbounds.forEach { outbound ->
            EConfigType.entries.forEach {
                if (outbound.protocol.equals(it.name, true)) {
                    return outbound
                }
            }
        }
        return null
    }

    fun getAllProxyOutbound(): List<OutboundBean> {
        return outbounds.filter { outbound ->
            EConfigType.entries.any { it.name.equals(outbound.protocol, ignoreCase = true) }
        }
    }
}
