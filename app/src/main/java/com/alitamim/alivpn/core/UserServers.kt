package com.alitamim.alivpn.core

/** Servers supplied by the app owner. Tried before the ones fetched from Telegram. */
object UserServers {
    private val LINKS: List<String> = """
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@18.199.166.160:443#user-1
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6UTl5ZjY4YjFUVWJIOVdTSk1ySDZHMVU3anVwbW1PRzBSV1Voc256YlRUST0@18.203.126.22:443#user-2
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6Q2cyRHc0T2hkQlpocWJlTzlaVEEzZy9Hay9BdnNyWVpHaEFKZUduUUl4ND0@3.8.97.5:443#user-3
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@18.196.46.76:443#user-4
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@47.245.182.150:443#user-5
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6S05scjhDZUFxTzFrTmlmeUlRMjVTazJabFFMWTRpb1pjZXBHMFBWNlc2Zz0@54.217.35.119:443#user-6
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.247.88.63:19999#user-7
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.242.31.126:19999#user-8
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@178.83.209.171:19999#user-9
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@148.72.132.154:19999#user-10
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@140.150.199.26:19999#user-11
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@38.91.101.201:19999#user-12
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.204.92.9:19999#user-13
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.116.172.9:19999#user-14
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@79.137.99.183:19999#user-15
vmess://eyJhZGQiOiIxODYuMjQxLjExMi4zMiIsImFpZCI6IjAiLCJhbHBuIjoiIiwiZnAiOiIiLCJob3N0IjoiIiwiaWQiOiJiYWRmM2RhZC05NzAwLTQzZDUtYmM5Zi04M2JlN2Q5MzcxZTAiLCJpbnNlY3VyZSI6IjAiLCJuZXQiOiJ3cyIsInBhdGgiOiIvdGVzdCIsInBjcyI6IiIsInBvcnQiOiIxMzAxMiIsInBzIjoi8J+UsCBAcHJyb2ZpbGVfcHVycGxlICjYqtmE2q/Ysdin2YUpIiwic2N5IjoiYXV0byIsInNuaSI6IiIsInRscyI6IiIsInR5cGUiOiIiLCJ2IjoiMiIsInZjbiI6IiJ9
vmess://eyJhZGQiOiIxODUuMTIyLjEzMC4xNSIsImFpZCI6IjAiLCJhbHBuIjoiIiwiZnAiOiIiLCJob3N0IjoiIiwiaWQiOiI1YzA0MGYxZC00NWRiLTQzYmQtOGQ0Ni1lNDk1MGU0MzM3MzUiLCJpbnNlY3VyZSI6IjAiLCJuZXQiOiJ0Y3AiLCJwYXRoIjoiIiwicGNzIjoiIiwicG9ydCI6IjExMzcxIiwicHMiOiLwn5SwIEBwcnJvZmlsZV9wdXJwbGUgKNiq2YTar9ix2KfZhSkiLCJzY3kiOiJhdXRvIiwic25pIjoieG1maGxweS5jb20iLCJ0bHMiOiJ0bHMiLCJ0eXBlIjoibm9uZSIsInYiOiIyIiwidmNuIjoiIn0=
vless://5f2ed397-c31b-47c0-bc99-6301526de308@45.131.184.173:8443?security=reality&encryption=none&pbk=FdZlh9FC4ay9OGnKG6K_iNqhz1I3tWDfNZhxrDYuQl8&headerType=none&fp=firefox&type=tcp&flow=xtls-rprx-vision&sni=de8.devtalks.pro&sid=7da3ba09a037e956#user-18
vless://48ff2b70-e180-582f-8866-d9a2edeed5f5@51.158.206.98:23576?security=reality&encryption=none&pbk=1y5h2FGWKXTJ9xLPCqPo6Mw7RxoZzh6fGkEQKNxpZ3s&headerType=none&fp=chrome&type=tcp&flow=xtls-rprx-vision&sni=fuck.rkn&sid=01#user-19
vless://f81c63a7-2a9e-4d49-8c97-e32b23f8a54f@162.159.243.20:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-mlm
vless://2d9ff233-5fb5-4214-ba05-c8da5dd9b2f7@104.24.23.168:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-gozargah-1
vless://2d9ff233-5fb5-4214-ba05-c8da5dd9b2f7@104.19.78.188:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-gozargah-2
vless://dfab5284-e508-4ef8-b564-a8752408a6e6@141.101.123.210:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-netra-1
vless://dfab5284-e508-4ef8-b564-a8752408a6e6@104.24.163.158:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-netra-2
vless://dfab5284-e508-4ef8-b564-a8752408a6e6@162.159.92.164:443?encryption=none&security=tls&type=ws&host=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&sni=smart-gate-f83647-gw.staging-api-3099c8.workers.dev&fp=chrome&alpn=http%2F1.1&path=%2Fed5c1332d4f55fa4%3Fed%3D2560#user-netra-3
vless://c23c9520-ae93-4380-8328-921fd7bedc5f@45.145.56.45:443?security=tls&encryption=none&fp=chrome&type=grpc&sni=45.145.56.78#user-grpc
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6MEY4R2hIL2pEMjdPaStmYVYweHc0Y05jdjdWVlNhWHI1WldkVXhFZVBoRT0@54.194.98.102:443#user-alpha
""".trimIndent().lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun servers(): List<VlessServer> = LINKS.mapNotNull { VlessParser.parse(it) }

    /** Only servers whose port answers: up to four from the US lists first, then the owner's. */
    suspend fun reachable(): List<Pair<VlessServer, Int>> {
        val us = ServerTester.rank(UsSubscriptions.fetch()).take(4)
        val all = servers()
        return us + ServerTester.rank(all, maxServers = all.size)
    }
}
