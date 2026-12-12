# AliVPN – Roadmap: real connection with Xray

Status: the app is currently a UI starter. This roadmap turns it into a working VPN client.
Rule: never commit server configs, UUIDs, keys or passwords. Configs are fetched at runtime.

## Phase 1 – Engine
- [ ] Add a recent Xray core as an AAR (e.g. AndroidLibXrayLite). Must support `xhttp`, `reality`, `mlkem768x25519plus`.
- [ ] Build only `arm64-v8a` to keep the APK small.

## Phase 2 – Android VPN service
- [ ] `AliVpnService : VpnService` as a foreground service with a notification.
- [ ] Ask permission with `VpnService.prepare()`.
- [ ] Exclude the app itself with `addDisallowedApplication` to avoid routing loops.

## Phase 3 – Tunnel
- [ ] Xray exposes a local SOCKS inbound on 127.0.0.1.
- [ ] A tun2socks layer (e.g. hev-socks5-tunnel) forwards the TUN interface to that SOCKS port.

## Phase 4 – Config parser
- [ ] Convert `vless://`, `vmess://` (base64 JSON) and `ss://` links into Xray JSON outbounds.
- [ ] Handle: security (reality/tls), pbk, sid, sni, fp, flow, type (tcp/ws/grpc/xhttp), encryption.

## Phase 5 – Config source
- [ ] Fetch a subscription URL at runtime.
- [ ] Store in `EncryptedSharedPreferences`; nothing in the repo.
- [ ] Telegram channels shown in the UI: @prrofile_purple, @V2ray_Alpha, @ConfigYab_FREE.

## Phase 6 – Auto best ping
- [ ] Real-delay test through each server's own Xray outbound (`generate_204`), in parallel.
- [ ] 3–5 s timeout, drop failures, pick the lowest latency.
- [ ] On disconnect, fail over to the next best server. Re-test every few minutes.

## Phase 7 – UI
- [ ] Server list with ping values, "Best server" button.
- [ ] Speed/traffic from the Xray stats API.

## Phase 8 – Build and test
- [ ] GitHub Actions builds the APK.
- [ ] Connection must be tested on a real phone.
