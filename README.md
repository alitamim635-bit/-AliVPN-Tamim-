# AliVPN

An independent Android VPN app project by Ali Tamim.

## Current status

The Persian Compose starter screen is in place. The feature/wireguard-engine branch adds the official WireGuard Android tunnel library and the required Java library desugaring and network permissions.

**Important:** Adding the engine dependency is not the same as a working VPN connection. The app still needs connection lifecycle code, a secure way to provision a valid WireGuard peer profile, and a reachable VPN server. TelegramConfigSource currently only discovers and encrypts candidate VLESS/VMess/Shadowsocks links; it is not connected to the UI or a proxy engine, and it does not test server reachability. No working VPN server or private peer configuration is included in this repository yet. The current screen remains a UI starter and does not establish a tunnel.

## Build

Open the **Actions** tab and select **Android Build**. A successful run uploads an artifact named AliVPN-debug.

## Planned work

- Implement and test the WireGuard connection lifecycle using Android's VPN permission flow.
- Add secure server/profile provisioning; never commit private keys or credentials.
- Add automatic server selection backed by a real, health-checked server list.
- Fetch candidate VLESS, VMess, and Shadowsocks links from the public Telegram preview for @ProxyMtAlpha; the first source adapter is in TelegramConfigSource.kt.
- Keep discovered raw profile links encrypted with an Android Keystore AES-GCM key.
- Integrate a maintained V2Ray/Xray core after the WireGuard path is verified.
- Add Persian and English localization.

## Security

Never commit passwords, private keys, API tokens, server credentials, or personal user data.
