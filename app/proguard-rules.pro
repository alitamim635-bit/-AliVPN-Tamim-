# AliVPN ProGuard rules. Add library-specific rules when VPN engines are integrated.

# Keep Android VPN service entry points and runtime callbacks.
-keep class kittoku.mvc.service.SoftEtherVpnService { *; }
-keep class com.alitamim.alivpn.AliVpnApplication { *; }
-keep class com.alitamim.alivpn.MainActivity { *; }
