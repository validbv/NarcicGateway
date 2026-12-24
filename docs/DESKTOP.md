# Desktop: what was fixed

## Logs
The engines' output used to go to a terminal (`println`) that nobody sees, so Settings → Log was empty for Xray,
sing-box (OpenVPN, OpenConnect, Hysteria …), Tor, Psiphon, the TUN helpers and the DNS tunnels. Everything now goes
through `DesktopLog` into the in-app log with the tag the log screen filters by (Xray, SingBox, Aether, Tor,
Psiphon, Tun, SystemProxy, Desktop, MasterDns / Dnstt / VayDns). A command that fails (`exec`) is logged with its
name and its first line of output, never its arguments.

## System proxy (`core/SystemProxy.kt`)
* It used to point Windows (`host:port`), macOS (web proxy) and GNOME (http/https) at the engine's **SOCKS** port as if
  it were an HTTP proxy, so browsers got a SOCKS server where they expected HTTP and nothing loaded. Now SOCKS is set
  (`socks=` on Windows), and HTTP too only when the core really has an HTTP inbound.
* What was set before is saved first and put back on disconnect (it used to be switched off, erasing the user's own
  proxy). The saved copy is on disk, so a crash or a kill is put right at the next start (`recoverIfNeeded`).
* Windows programs that are already running are told about the change (WinINET refresh).
* macOS uses the service of the default route, not the first one in the list.

## Connections
* Xray and sing-box are "connected" only once their local port answers a SOCKS greeting (before: once the process had
  been alive for 300 ms), and a watchdog tears everything down — including the system proxy — if the core dies later.
* **Aether** now runs the real Aether core (`bin/<os>/aether`, built by the `aether` job of `desktop-natives.yml`),
  registers its WARP identity the first time, starts the exit proxy and waits for the core to be ready. Before, the
  desktop built a sing-box WireGuard outbound from placeholder keys and said "connected" with a dead tunnel. If the
  core is not bundled the app says so.

## Still the same
WhiteDNS is Android only on desktop; the choice of VPN (TUN) mode falling back to the system proxy when TUN cannot
start is unchanged, but it is now written to the log.

## IKEv2 / SSTP / SoftEther on desktop

* **IKEv2 on macOS** generates a private `.mobileconfig` (EAP-MSCHAPv2 or PSK, bundled CA payload when the
  profile has one) and opens it for install — macOS has no silent install for user profiles. The app then
  polls for the `NarcicGetway-IKEv2` service, starts it with `scutil --nc start`, and only reports
  "connected" once `scutil --nc status` says Connected. Later connects reuse the installed profile when it
  still matches the selected server/credential; disconnect is `scutil --nc stop` plus a DNS cache flush.
* **SSTP on macOS is experimental.** macOS has no native SSTP client, so the app drives an installed
  `sstpc` + `pppd` pair as root (`brew install sstp-client`). The password is never in process arguments:
  it lives in a private (0600) pppd options file that the root wrapper deletes on exit. Certificate
  verification is mandatory in this mode — trust-all profiles are refused with a message pointing at
  IKEv2 or OpenVPN on TCP 443 to the same server. The wrapper snapshots/restores the primary DNS service
  and removes any stale ppp default route on cleanup. Linux uses the same sstpc+pppd path via `pkexec`.
* **SoftEther native is optional and Windows/Linux only.** Direct `softether://` profiles drive an
  installed SoftEther VPN Client service through `vpncmd` (virtual adapter `NARCIC`, temporary account
  deleted on disconnect, password fed on stdin). Nothing is bundled or installed silently; a missing
  client is a clear error. macOS cannot host the TAP adapter (utun is L3-only), so there the same server
  is reached through its OpenVPN function (VPN Gate profiles already do this) or L2TP/IPsec.
