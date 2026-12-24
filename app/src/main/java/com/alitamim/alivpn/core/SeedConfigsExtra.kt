package com.alitamim.alivpn.core

/** More built-in fallback configs (trojan and shadowsocks) from the ConfigYab_FREE channel. */
object SeedConfigsExtra {
    val LINKS: List<String> = """
trojan://afb659e0-ffab-471e-b682-696f8c5b3c47@t29.emnode.top:3232?security=tls&sni=t29.emnode.top&fp=chrome#@ConfigYab_FREE
trojan://afb659e0-ffab-471e-b682-696f8c5b3c47@t21.emnode.top:8773?security=tls&sni=t21.emnode.top&fp=chrome#@ConfigYab_FREE
trojan://afb659e0-ffab-471e-b682-696f8c5b3c47@156.226.174.41:3232?security=tls&sni=t29.emnode.top#@ConfigYab_FREE
trojan://wmE07TDrSE4z1-c6weJurQP827HLp6wQ@31.77.138.59:443?security=tls&sni=fl.global-cdn.org&alpn=h2&fp=firefox&type=grpc&serviceName=ajv#@ConfigYab_FREE
ss://2022-blake3-chacha20-poly1305:0F8GhH%2FjD27Oi+faV0xw4cNcv7VVSaXr5ZWdUxEePhE=@34.241.13.130:443#@ConfigYab_FREE
ss://2022-blake3-chacha20-poly1305:+Swuws7mvR4pbA6jXQMD2jNPg0A9xX%2FOzu+aHYTMdvg=@13.38.77.84:443#@ConfigYab_FREE
ss://2022-blake3-chacha20-poly1305:Cg2Dw4OhdBZhqbeO9ZTA3g%2FGk%2FAvsrYZGhAJeGnQIx4=@18.133.222.237:443#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTptZmhxMWtkc3V5eTU1aW5x@51.77.144.182:8080#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpuY0lrdWJtb0RHc2xBQQ==@208.69.78.133:443#@ConfigYab_FREE
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0=@79.127.184.75:19999#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpTV0JKMmVPQ3JMSmtBQUE=@136.176.66.193:443#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpxSXRHOFN1ZVlRY1A=@108.181.121.170:443#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpncHczY2hiaTFicXVjZTBz@54.39.96.233:8080#@ConfigYab_FREE
ss://YWVzLTI1Ni1nY206ekROVmVkUkZQUWV4Rzl2@51.222.141.125:445#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTo5ZHRrc3hoeWRqYmprZzB3@198.100.154.175:8080#@ConfigYab_FREE
ss://YWVzLTI1Ni1nY206Rm9PaUdsa0FBOXlQRUdQ@15.204.246.132:7307#@ConfigYab_FREE
ss://YWVzLTI1Ni1nY206a0RXdlhZWm9UQmNHa0M0@15.204.246.108:8881#@ConfigYab_FREE
# User-provided fallback configs (VMess + Shadowsocks)
vmess://eyJhZGQiOiIxODUuMTIyLjEzMC4xNSIsImFpZCI6IjAiLCJhbHBuIjoiIiwiZnAiOiIiLCJob3N0IjoiIiwiaWQiOiI1YzA0MGYxZC00NWRiLTQzYmQtOGQ0Ni1lNDk1MGU0MzM3MzUiLCJpbnNlY3VyZSI6IjAiLCJuZXQiOiJ0Y3AiLCJwYXRoIjoiIiwicGNzIjoiIiwicG9ydCI6IjExMzcxIiwicHMiOiLwn5SwIEBwcnJvZmlsZV9wdXJwbGUgKNiq2YTar9ix2KfZhSkiLCJzY3kiOiJhdXRvIiwic25pIjoieG1maGxweS5jb20iLCJ0bHMiOiJ0bHMiLCJ0eXBlIjoibm9uZSIsInYiOiIyIiwidmNuIjoiIn0=
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.247.88.63:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@151.242.31.126:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@178.83.209.171:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@148.72.132.154:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@140.150.199.26:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@38.91.101.201:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.204.92.9:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WlJwZ2FCZUd4dEVOSVhndmhwa1pCS3o5R25XUlMyZFljeDlPK2EyaXdOND0@185.116.172.9:19999#@prrofile_purple
ss://YWVzLTI1Ni1nY206WTZSOXBBdHZ4eHptR0M=@51.222.155.113:5601#@ConfigYab_FREE
ss://YWVzLTI1Ni1nY206ZzVNZUQ2RnQzQ1dsSklk@51.222.155.32:5003#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTpsUHFZN3ZQMUZRNkVONDdjVXF3MmE1dFpYQV9HQXFGXw==@80.253.251.2:1080#@ConfigYab_FREE
ss://Y2hhY2hhMjAtaWV0Zi1wb2x5MTMwNTo2eXpjR3hMYWx4MFQ=@108.181.88.2:443#@ConfigYab_FREE
""".trimIndent().lines().map { it.trim() }.filter { it.startsWith("ss://") || it.startsWith("trojan://") || it.startsWith("vmess://") }
}
