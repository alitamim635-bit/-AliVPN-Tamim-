# AliVPN

An independent Android VPN app project by Ali Tamim.

## Current status

The Persian Compose starter screen and automatic discovery of public Telegram share links are implemented. The app stores discovered raw profile links encrypted with Android Keystore AES-GCM and performs a basic TCP reachability ranking.

The feature branch now declares the Android sing-box libbox 1.14.7 runtime dependency from the upstream singbox-android/libbox JitPack project. The upstream project distributes its matching AAR through GitHub Releases and documents the JitPack dependency.

**Important:** Declaring the libbox dependency does not mean a working VPN connection exists. The app still needs the libbox service bridge, Android VPN/TUN descriptor integration, foreground-service lifecycle, configuration validation, and real-device testing. TCP reachability is not a proxy handshake and does not prove a profile works. No working VPN server or private peer configuration is included in this repository. Do not display a connected state until the engine reports a live tunnel.

## Build

Open the **Actions** tab and select **Android Build**. A successful run uploads an artifact named AliVPN-debug.

## Planned work

- Integrate the libbox runtime with Android VpnService and a TUN file descriptor.
- Implement foreground service start/stop, engine callbacks, error reporting, and reconnect handling.
- Validate generated sing-box configurations before starting the engine.
- Add secure profile provisioning; never commit private keys or credentials.
- Add automatic server selection based on successful proxy-level health checks, not TCP port checks alone.
- Keep network-aware background refresh of public Telegram candidates with Android WorkManager; Android may defer execution under battery and background limits.
- Fetch candidate VLESS, VMess, Shadowsocks, and Trojan links from public Telegram previews for @ProxyMtAlpha, @prrofile_purple, @EMS_VPN, and @ConfigYab_FREE.
- Keep discovered raw profile links encrypted with an Android Keystore AES-GCM key.
- Test on a physical Android device before describing the app as functional.

## Licensing

The upstream singbox-android/libbox project is licensed under GPL-3.0. Distributing an app that bundles this library requires reviewing and complying with the applicable GPL obligations, including providing corresponding source code and license notices as required. This repository's distribution terms must be made GPL-compatible before distributing a build containing libbox.

## Security

Never commit passwords, private keys, API tokens, server credentials, or personal user data. Public free proxy profiles are operated by third parties; do not assume they provide privacy, anonymity, or trustworthy traffic handling.


Latest SoftEther integration source revision: `d482d47ac7fc2ade181f43aa0413b2ef1ea661ad`.
