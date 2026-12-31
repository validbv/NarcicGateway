package dev.valid7996.narcicgeteway.domain.config

object LocalPorts {
    const val XRAY_SOCKS = 10808

    const val XRAY_HTTP = 10809

    const val SNI_SPOOF = 10811

    const val DESKTOP_METRICS = 10817

    const val SHIM = 10820

    const val PSIPHON_SOCKS = 10830
    const val PSIPHON_HTTP = 10831

    const val SSH = 10840
    const val SSH_MAX = 10849

    const val DNS_TUNNEL = 10850
    const val DNS_TUNNEL_MAX = 10859

    const val MASTER_DNS = 10860
    const val MASTER_DNS_MAX = 10869

    const val WHITE_DNS = 10910
    const val WHITE_DNS_MAX = 10919

    const val MHRV_HTTP = 10900
    const val MHRV_SOCKS = 10901

    const val SSH_OVER_DNS = 10870
    const val SSH_OVER_DNS_MAX = 10879

    const val TOR_SOCKS = 9250

    const val AETHER_SOCKS = 10890

    /**
     * The loopback SOCKS inbound of the minimal Xray exit the Aether core dials out through. It sits three
     * above [AETHER_SOCKS], past the two ports after it that the core's own, Tor's and Psiphon's listeners
     * may take (see AetherCommands.buildArguments): on 10891 it collided with them whenever a carrier ran.
     */
    const val AETHER_EXIT = AETHER_SOCKS + 3

    const val LAN_SOCKS = 10880

    const val CHAIN_CARRIER = 10895

    const val NARCISSUS_SOCKS = 10920
    const val NARCISSUS_API = 10921

    const val URNWORK_SOCKS = 10930

    const val GEPH_SOCKS = 10940
    const val GEPH_CONTROL = 10941

    const val WARP_SOCKS = 10950
    const val WARP_CHAIN_SOCKS = 10951

    const val GOLE_NARGES_SOCKS = 10960
    const val GOLE_NARGES_HTTP = 10961

    /** Mixed SOCKS/HTTP inbound of the Lantern (Radiance, novpn) core; one port serves both. */
    const val LANTERN_SOCKS = 10970

    /** Local SOCKS5 front of the VeePN guest HTTPS-proxy engine. */
    const val VEEPN_SOCKS = 10980

    /** Local SOCKS5 front of the MITM domain-fronting engine. */
    const val MITM_SOCKS = 10990

    fun isInternal(port: Int): Boolean =
        port == XRAY_SOCKS || port == XRAY_HTTP || port == SNI_SPOOF || port == DESKTOP_METRICS ||
            port == SHIM || port == PSIPHON_SOCKS || port == PSIPHON_HTTP || port == TOR_SOCKS || port in AETHER_SOCKS..AETHER_EXIT ||
            port in SSH..SSH_MAX || port in DNS_TUNNEL..DNS_TUNNEL_MAX ||
            port in MASTER_DNS..MASTER_DNS_MAX || port in WHITE_DNS..WHITE_DNS_MAX || port == MHRV_HTTP || port == MHRV_SOCKS || port in SSH_OVER_DNS..SSH_OVER_DNS_MAX ||
            port == NARCISSUS_SOCKS || port == NARCISSUS_API || port == URNWORK_SOCKS ||
            port == GEPH_SOCKS || port == GEPH_CONTROL || port == WARP_SOCKS || port == WARP_CHAIN_SOCKS ||
            port == GOLE_NARGES_SOCKS || port == GOLE_NARGES_HTTP || port == LANTERN_SOCKS || port == VEEPN_SOCKS || port == MITM_SOCKS


    fun localProxyPort(requested: Int): Int =
        if (requested == XRAY_SOCKS || requested in 1024..65534 && !isInternal(requested) && !isInternal(requested + 1)) requested
        else XRAY_SOCKS

    fun lanSocksPort(requested: Int): Int =
        if (requested in 1024..65534 && !isInternal(requested) && !isInternal(requested + 1)) requested
        else LAN_SOCKS
}
