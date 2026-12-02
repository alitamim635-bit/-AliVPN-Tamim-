# sing-box Android integration plan

This document is the implementation checklist for wiring the upstream `io.nekohasekai.libbox` runtime into AliVPN. It is intentionally not a claim that the tunnel is already implemented.

## Upstream reference

- Runtime artifact: `com.github.singbox-android:libbox:1.14.7`.
- Reference Android implementation: `SagerNet/sing-box-for-android`, especially `bg/VPNService.kt`, `bg/BoxService.kt`, and `bg/PlatformInterfaceWrapper.kt`.
- Keep the runtime version and reference API in sync. Do not copy isolated methods from a different libbox version.

## Required integration sequence

1. Initialize libbox in the Android application process using the initialization API documented by the exact 1.14.7 artifact; configure writable app data/cache directories and required runtime paths.
2. Implement the complete `io.nekohasekai.libbox.PlatformInterface` contract. At minimum, interface discovery and monitoring, socket protection, TUN creation, DNS/network information, and lifecycle callbacks must be handled correctly.
3. In `VpnService.openTun(TunOptions)`, verify VPN consent, apply MTU, IPv4/IPv6 addresses, DNS, routes and package allow/deny lists from the supplied options, establish the Android TUN with `Builder.establish()`, retain the `ParcelFileDescriptor`, and return its descriptor to libbox.
4. Protect the engine's outbound sockets with `VpnService.protect(fd)` so the proxy transport does not route recursively into its own TUN.
5. Run the engine in a foreground service with a persistent notification and the correct Android foreground-service declaration/permissions for supported OS versions.
6. Start the engine with a validated sing-box configuration and an actual selected profile. Report connected only after the engine reports successful service start; TCP port reachability alone is not sufficient.
7. On stop, revoke, error, or process shutdown: stop/close the command server, close the TUN descriptor exactly once, unregister network callbacks, remove notification, and publish the stopped/error state.
8. Handle network changes, IPv4/IPv6-only networks, DNS, reconnect, battery restrictions, and Android VPN revocation.

## Acceptance tests before release

- Gradle resolves the exact libbox AAR and assembles debug and release variants.
- Android VPN consent appears and is handled without claiming a tunnel is active.
- A known-good test profile completes a proxy handshake and starts the libbox service.
- `VpnService` establishes a TUN and normal device traffic passes through the selected proxy.
- DNS resolves through the intended route; IPv4 and IPv6 behavior is explicitly tested.
- Stop, revoke, airplane mode, Wi-Fi/mobile handoff, invalid profile, and server failure all leave the device with working ordinary connectivity.
- The UI only shows connected while the engine service is confirmed running.
- No private profile URI, UUID, password, key, or server credential is written to logs or committed to Git.

## Current limitation

AliVPN currently discovers public Telegram share links, encrypts stored raw links with Android Keystore AES-GCM, converts supported links to outbound JSON, and ranks candidates using a TCP connect probe. The app does not yet implement the libbox `PlatformInterface`, TUN bridge, engine start/stop lifecycle, or proxy-level health checks. Therefore it is not yet a functional VPN client.

Public free proxy endpoints are third-party operated and may be malicious, unstable, or unavailable. Never promise privacy or anonymity based on their use.

## Licensing

Before distributing an APK that bundles libbox, comply with the upstream GPL-3.0 license, including applicable corresponding-source and notice obligations.