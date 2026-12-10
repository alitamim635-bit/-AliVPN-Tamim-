package com.alitamim.alivpn.vpn

/**
 * JNI bridge to libhev-socks5-tunnel.so. The native library is compiled in CI with
 * -DPKGNAME=com/alitamim/alivpn/vpn, so this class name and package MUST NOT change,
 * and the method signatures must match the native registration exactly.
 */
class TProxyService {
    companion object {
        @JvmStatic
        @Suppress("FunctionName")
        external fun TProxyStartService(configPath: String, fd: Int): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        external fun TProxyStopService(): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        external fun TProxyIsRunning(): Boolean

        @JvmStatic
        @Suppress("FunctionName")
        external fun TProxyGetStats(): LongArray?

        init {
            System.loadLibrary("hev-socks5-tunnel")
        }
    }
}
