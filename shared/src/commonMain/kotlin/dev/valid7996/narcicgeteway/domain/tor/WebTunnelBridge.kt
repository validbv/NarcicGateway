package dev.valid7996.narcicgeteway.domain.tor

data class WebTunnelBridge(
    val raw: String,
    val address: String,
    val port: Int,
    val url: String,
) {
    val endpoint: String get() = "$address:$port"

    val fingerprint: String
        get() = raw.split(Regex("\\s+")).drop(2)
            .firstOrNull { it.length == 40 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }
            ?.uppercase()
            .orEmpty()

    val label: String
        get() {
            val noScheme = url.substringAfter("://", url)
            val authority = noScheme.substringBefore('/')
            val host = authority.substringBefore(':').trim()
            return host.ifBlank { endpoint }
        }

    fun torrcLine(): String =
        "Bridge ${WebTunnelBridgeParser.ipv4PlaceholderLine(raw.removePrefix("Bridge ").trim())}"
}

object WebTunnelBridgeParser {
    private val ENDPOINT = Regex(
        """^(webtunnel)\s+(\[[0-9a-fA-F:]+\]|[^:\s]+):(\d+)\s+(.*)$""",
        RegexOption.IGNORE_CASE,
    )

    fun parseAll(raw: String): List<WebTunnelBridge> =
        raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull(::parseLine)
            .toList()

    fun parseLine(raw: String): WebTunnelBridge? {
        val line = raw.trim().removePrefix("Bridge ").trim()
        if (line.isEmpty()) return null
        val parts = line.split(Regex("\\s+"))
        if (parts.isEmpty()) return null
        if (!parts[0].equals("webtunnel", ignoreCase = true)) return null
        val endpoint = parts.getOrNull(1) ?: return null
        val host = endpoint.substringBeforeLast(':').trim().trim('[', ']')
        val port = endpoint.substringAfterLast(':').toIntOrNull() ?: return null
        val url = parts.drop(2)
            .firstOrNull { it.startsWith("url=", ignoreCase = true) }
            ?.substringAfter('=')
            .orEmpty()
        if (host.isBlank() || port !in 1..65_535 || url.isBlank()) return null
        return WebTunnelBridge(
            raw = line,
            address = host,
            port = port,
            url = url,
        )
    }

    /**
     * OnionHop dummy RFC 3849 IPv6 in the bridge IP field is not dialed, yet Tor still prefers
     * it and rejects on IPv4-only links. Rewrite documentation IPv6 placeholders to deterministic TEST-NET-1.
     */
    fun ipv4PlaceholderLine(line: String): String {
        val match = ENDPOINT.matchEntire(line) ?: return line
        val host = match.groupValues[2].trim().trim('[', ']')
        if (!isDocumentationIpv6(host)) return line
        val port = match.groupValues[3]
        val rest = match.groupValues[4]
        return "webtunnel ${documentationIpv4(host + rest)}:$port $rest"
    }

    fun isDocumentationIpv6(host: String): Boolean =
        host.startsWith("2001:db8:", ignoreCase = true) ||
            host.equals("2001:db8::", ignoreCase = true) ||
            host.startsWith("2001:0db8:", ignoreCase = true)

    fun documentationIpv4(seed: String): String {
        var hash = 0
        seed.lowercase().forEach { hash = hash * 31 + it.code }
        val octet = (hash.and(0x7fffffff) % 254) + 1
        return "192.0.2.$octet"
    }
}
