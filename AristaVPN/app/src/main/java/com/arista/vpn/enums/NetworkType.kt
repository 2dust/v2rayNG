package com.arista.vpn.enums

enum class NetworkType(val type: String) {
    TCP("tcp"),
    KCP("kcp"),
    WS("ws"),
    HTTP_UPGRADE("httpupgrade"),
    XHTTP("xhttp"),
    HTTP("http"),
    H2("h2"),

    //QUIC("quic"),
    GRPC("grpc"),
    HYSTERIA("hysteria"),
    MASQUE("masque"),
    XDRIVE("xdrive");

    companion object {
        fun fromString(type: String?) = entries.find { it.type == type } ?: TCP
    }
}
