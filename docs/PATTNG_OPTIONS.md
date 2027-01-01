# PattNG / Xray core options in Narcic

Inventory taken 2027-01-01 from PattNG `ProfileItem` and
patterniha/Xray-core `infra/conf` (476 distinct JSON option names;
raw-JSON profiles carry every one of them unchanged).

## PattNG-specific options

| Option | Import | Export | Profile | Edit UI | Xray config | Aether | Roundtrip test |
|---|---|---|---|---|---|---|---|
| dialMode incl. Decoy222/oob/ttl | yes | yes | yes | presets + custom | sockopt.dialMode | exit sockopt | PattNgOptionsTest |
| finalMask incl. fragment/merge/noise | yes (fm) | yes | yes | presets + raw JSON | finalmask; fragment masks dropped only for Decoy222 | exit finalmask, same rule | PattNgOptionsTest, PattNgFinalMaskTest |
| cipherSuites | yes (cs) | yes | yes | presets | tls/realitySettings | MASQUE --tls-ciphers | PattNgOptionsTest |
| curvePreferences | yes (cp) | yes | yes | presets | tls/realitySettings | MASQUE --tls-groups | PattNgOptionsTest |
| fingerprint incl. unsafe/hello | yes (fp) | yes | yes | picker | tls/realitySettings | fingerprint picker | PattNgOptionsTest |
| enableSessionResumption | yes (esr=1) | yes | yes | switch | tlsSettings | n/a (not an Aether exit option) | PattNgOptionsTest |
| tcpUserTimeout | yes (tut) | yes | yes | numeric field | sockopt.tcpUserTimeout | exit sockopt + tut link param | PattNgOptionsTest |
| browserDialerMode (OkHttp/WebView) | yes | yes | yes | picker | runtime only, see below | n/a | link roundtrip only |
| targetStrategy | yes (target) | yes | yes | picker | outbound targetStrategy | exit domainStrategy + target link param | PattNgOptionsTest |
| echConfigList / echOutbound | yes | yes | yes | fields | tlsSettings | ECH fields | EchOutboundTest |
| verifyPeerCertByName / pinnedPeerCertSha256 | yes | yes | yes | fields | tlsSettings | n/a | existing tests |
| mldsa65Verify | yes (pqv) | yes | yes | field | realitySettings | n/a | existing tests |
| xdrive settings | yes | yes | yes | field | xdriveSettings | n/a | existing tests |
| mux / xmux | global settings | n/a | global | settings UI | mux/xmux | n/a | existing tests |

## Known gaps, stated plainly

- browserDialerMode is preserved in profile, link and editor, but the
  OkHttp/WebView browser-dialer runtime services are not implemented
  in Narcic yet, so picking it does not change dialling today.
- Per-profile mux fields from PattNG (muxEnabled, muxMaxInnerConns,
  muxXudpMaxInnerConns, muxXudpProxyUDP443, muxMaxReuseTimes,
  muxXudpMaxReuseTimes) are global settings in Narcic, not per-profile.
- PattNG policy-group and proxy-chain profile fields map to Narcic's
  own chain/AutoSelect profiles, not to share-link parameters.
- Every other core JSON option (transports, sockopt, routing, DNS,
  policy, observatory, balancers, finalmask mask types, etc.) is
  available through raw-JSON profiles and is passed to the core
  unchanged; it does not have a dedicated editor field.
