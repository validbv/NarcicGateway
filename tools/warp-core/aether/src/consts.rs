pub const API_URL: &str = "https://api.cloudflareclient.com";
pub const API_VERSION: &str = "v0a4471";

/// Default ClientHello name for every MASQUE handshake. Cloudflare filtered the old
/// `www.cloudflare.com` on IPv4 (2026-12), while `chatgpt.com` kept completing both
/// HTTP/3 and HTTP/2 CONNECT, so it is the default the core ships with.
pub const CONNECT_SNI: &str = "chatgpt.com";
pub const L4_CONNECT_SNI: &str = "chatgpt.com";

/// Other white names that answered on the MASQUE edge, offered as alternates.
pub const MASQUE_SNI_ALTERNATES: &[&str] = &["www.cloudflare.com", "cloudflareaccess.com"];

/// Name of the environment variable the app sets to override the MASQUE SNI.
pub const MASQUE_SNI_ENV: &str = "AETHER_MASQUE_SNI";

static MASQUE_SNI_OVERRIDE: std::sync::OnceLock<Option<String>> = std::sync::OnceLock::new();

/// The override once read from the environment, `None` when unset or unusable.
fn masque_sni_override() -> Option<&'static str> {
    MASQUE_SNI_OVERRIDE
        .get_or_init(|| {
            std::env::var(MASQUE_SNI_ENV)
                .ok()
                .and_then(|raw| sanitize_sni(&raw))
        })
        .as_deref()
}

/// A ClientHello server name must be a bare lowercase host name: the MASQUE edge
/// answers different certificates per SNI, so a malformed name would simply fail
/// the handshake instead of falling back to the default.
fn sanitize_sni(raw: &str) -> Option<String> {
    let host = raw.trim().trim_end_matches('.').to_ascii_lowercase();
    if host.is_empty()
        || host.len() > 253
        || !host.contains('.')
        || host
            .chars()
            .any(|c| !(c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_'))
    {
        return None;
    }
    Some(host)
}

/// SNI for the QUIC/HTTP-3 MASQUE handshakes.
pub fn masque_sni() -> String {
    masque_sni_override().unwrap_or(CONNECT_SNI).to_string()
}

/// SNI for the HTTP/2 (TCP) MASQUE handshakes.
pub fn l4_connect_sni() -> String {
    masque_sni_override().unwrap_or(L4_CONNECT_SNI).to_string()
}

/// True while the process still uses the built-in SNI, so certificate pinning
/// keeps working; a custom SNI gets a certificate the pins do not know.
pub fn masque_sni_is_default() -> bool {
    masque_sni_override().is_none()
}
pub const CONNECT_URI: &str = "https://cloudflareaccess.com";

pub const ECH_PUBLIC_NAME: &str = "cloudflare-ech.com";

pub const DEFAULT_MODEL: &str = "PC";
pub const DEFAULT_LOCALE: &str = "en_US";

pub const KEY_TYPE_MASQUE: &str = "secp256r1";
pub const TUN_TYPE_MASQUE: &str = "masque";

pub const UA_REGISTER: &str = "WARP for Android";
pub const CF_CLIENT_VERSION: &str = "a-6.35-4471";

pub const ALPN_H3: &[u8] = b"h3";

pub const CF_CONNECT_PROTOCOL: &str = "cf-connect-ip";

pub const H3_DATAGRAM_00: u64 = 0x276;

pub const CONNECT_IP_CONTEXT_ID: u64 = 0;

pub const CDN_ANYCAST_POOL: &[&str] = &[
    "104.16.0.0",
    "104.17.0.0",
    "104.18.0.0",
    "104.19.0.0",
    "104.20.0.0",
    "104.21.0.0",
    "104.22.0.0",
    "104.24.0.0",
    "104.25.0.0",
    "104.26.0.0",
    "104.27.0.0",
    "104.28.0.0",
    "172.64.0.0",
    "172.65.0.0",
    "172.66.0.0",
    "172.67.0.0",
    "188.114.96.0",
    "188.114.97.0",
    "188.114.98.0",
    "188.114.99.0",
];

pub const QUIC_PORT: u16 = 443;

/// SHA-256 SPKI hashes of Cloudflare MASQUE edge certificates.
/// Used for certificate pinning to prevent MITM attacks while allowing
/// SslVerifyMode::NONE at the library level (required because Cloudflare
/// edges serve different certs per SNI and some are self-signed).
///
/// Format: raw 32-byte hex (no base64, no colons).
pub const MASQUE_PINS: &[&[u8]] = &[
    // chatgpt.com — the built-in SNI; signed by Google Trust Services WE1
    b"\x0f\x56\xd8\xf6\xd9\x10\x52\xe0\x1c\x99\x3c\x57\x07\x6d\x02\x12\x09\xb9\x6e\x7d\x90\x9b\x6a\x20\x17\x08\x7f\x6e\x7b\xe1\x61\xf8",
    // masque.cloudflareclient.com — self-signed by Cloudflare (2024-02-27 Self-Signed Root)
    // Returned when SNI is empty or unrecognized
    b"\xeb\x59\x1b\x36\xab\x26\xba\x61\x7e\x98\x37\x19\x18\xc1\x0b\xcd\xea\xe3\x74\x2d\xb6\xe7\x65\x43\xf9\x4b\xe5\x24\xdc\xe1\xd5\x55",
    // cloudflareaccess.com — signed by Google Trust Services WE1
    // Returned when SNI=cloudflareaccess.com
    b"\x3f\xbb\x1d\x74\x52\xd3\x2b\x38\x81\xeb\x4b\x5d\x48\x42\x14\x45\xb6\xb9\xd8\xf5\x22\x59\x59\xf0\x33\x53\x2d\x50\x26\x37\xb0\x40",
];
