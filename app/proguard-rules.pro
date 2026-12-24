# AliVPN ProGuard rules.

# Keep Android VPN service entry points and runtime callbacks.
-keep class kittoku.mvc.service.SoftEtherVpnService { *; }
-keep class com.alitamim.alivpn.AliVpnApplication { *; }
-keep class com.alitamim.alivpn.MainActivity { *; }
-keep class com.alitamim.alivpn.AliVpnService { *; }

# sing-box libbox is called from native code (gomobile).
-keep class io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
