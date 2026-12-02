# AliVPN

An independent Android VPN app project by Ali Tamim.

## Current status

The Persian Compose starter screen is in place. The feature/wireguard-engine branch adds the official WireGuard Android tunnel library and the required Java library desugaring and network permissions.

**Important:** Adding the engine dependency is not the same as a working VPN connection. The app still needs connection lifecycle code, a secure way to provision a valid WireGuard peer profile, and a reachable VPN server. TelegramConfigSource discovers candidate VLESS/VMess/Shadowsocks/Trojan links, encrypts them with Android Keystore AES-GCM, and performs a basic TCP reachability ranking. This is not a protocol handshake and does not prove a proxy works. It is not connected to a bundled proxy engine. No working VPN server or private peer configuration is included in this repository yet. The current screen remains a UI starter and does not establish a tunnel.

## Build

Open the **Actions** tab and select **Android Build**. A successful run uploads an artifact named AliVPN-debug.

## Planned work

- Implement and test the WireGuard connection lifecycle using Android's VPN permission flow.
- Add secure server/profile provisioning; never commit private keys or credentials.
- Add automatic server selection backed by a real, health-checked server list.
- Schedule a network-aware background refresh of public Telegram candidates every six hours with Android WorkManager; Android may defer execution under battery and background limits.
- Fetch candidate VLESS, VMess, Shadowsocks, and Trojan links from public Telegram previews for @ProxyMtAlpha, @prrofile_purple, @EMS_VPN, and @ConfigYab_FREE.
- Keep discovered raw profile links encrypted with an Android Keystore AES-GCM key.
- Integrate a maintained V2Ray/Xray core after the WireGuard path is verified.
- Add Persian and English localization.

## Security

Never commit passwords, private keys, API tokens, server credentials, or personal user data.
