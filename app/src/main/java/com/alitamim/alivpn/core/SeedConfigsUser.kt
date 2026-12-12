package com.alitamim.alivpn.core

/** Configs supplied by the app owner (always part of the candidate pool). */
object SeedConfigsUser {
    val LINKS: List<String> = """
vless://3d8554fe-5048-49cb-851c-b5f7074dd83b@132.243.242.246:9543?security=reality&encryption=none&pbk=M6Ck7wUfOLhQl4582CBnaXwscPEP6SCpdEkUDzoj4Fc&headerType=none&type=tcp&flow=xtls-rprx-vision&sni=storage.yandexcloud.net&sid=123abcdf#%40V2ray_Alpha%F0%9F%8F%88%201
vmess://eyJhZGQiOiIyMTYuMTA2LjE4Ny4xMzciLCJhaWQiOiIwIiwiYWxwbiI6IiIsImZwIjoiIiwiaG9zdCI6ImF2Z29iZWF0Lm9yZyIsImlkIjoiZWU3MTYyMzgtMDgwOC00ZGI1LWE2YmUtMTQ1ZGFiNDc1MTE0IiwiaW5zZWN1cmUiOiIwIiwibmV0Ijoid3MiLCJwYXRoIjoiL2xpbmt2d3MiLCJwb3J0IjoiNDQzIiwicHMiOiJAVjJyYXlfQWxwaGHwn4+IIDIiLCJzY3kiOiJhdXRvIiwic25pIjoiYXZnb2JlYXQub3JnIiwidGxzIjoidGxzIiwidHlwZSI6Ii0tLSIsInYiOiIyIn0=
vless://0a6d793d-c0a7-4085-ab1e-7a8273c6516e@196.240.4.23:443?mode=auto&path=%2F&security=tls&encryption=none&insecure=0&fp=chrome&type=xhttp&allowInsecure=0&sni=0a6d793d.ferrin.uk#%40V2ray_Alpha%F0%9F%8F%88%203
vless://24491fcb-f180-4e9f-b091-36cfb2d918ce@194.58.68.192:443?security=reality&encryption=none&pbk=6bJTn_PjVC0zVkzv3157U0M1AbCc-W04t3Gh7mBgp3k&headerType=none&type=tcp&flow=xtls-rprx-vision&sni=www.nos.nl&sid=1d8356aceee5f73a#%40V2ray_Alpha%F0%9F%8F%88%204
vless://0d4fee0a-feb3-47c9-96d8-b44cd0d0969d@179.254.160.10:8445?mode=auto&path=%2FEemSRXHD_7c8nGP8CzK00yKi&security=tls&encryption=none&insecure=0&type=xhttp&allowInsecure=0&sni=de.minon.pro#%40V2ray_Alpha%F0%9F%8F%88%205
vless://e3a5bf36-5607-4fc7-bd56-a11d335e204b@153.56.229.45:443?security=reality&encryption=none&pbk=a2q7VwSkDG3F08gwMePswHnrmklQmTRx37KPIg4H2FY&headerType=none&type=tcp&sni=db66aft.ch1.h1clayd.click&sid=8e80a263986b5eac#%40V2ray_Alpha%F0%9F%8F%88%206
vless://fbe22815-0718-4eae-816f-e91c67d15b54@191.217.215.228:2096?path=%2Fcdn%2Fv3%2Flive%3Fed%23Telegram---PLANB_NET---PLANB_NET---PLANB_NET---PLANB_NET&security=tls&encryption=none&insecure=0&fp=firefox&type=ws&allowInsecure=0&sni=st3b6e5.rumedia-cdn.com#%40V2ray_Alpha%F0%9F%8F%887
vless://adbd32cd-5086-413b-bb93-66b01ac33f7c@voucherportal.cleanfoodshop.org:443?path=%2Fmedia%2Fws%2F&security=tls&encryption=none&insecure=0&fp=firefox&type=ws&allowInsecure=0&sni=voucherportal.cleanfoodshop.org#%40V2ray_Alpha%F0%9F%8F%88%208
vless://55bd4521-3f45-4749-9855-6f37d0140984@48.102.204.17:2083?security=reality&encryption=none&pbk=YgWl7PTPUyepnWLa9bAy7P5KJP2aAqhBZ8btviIqFEY&headerType=none&type=tcp&flow=xtls-rprx-vision&sni=www.amd.com&sid=28dc0db9e90f71b4#%40V2ray_Alpha%F0%9F%8F%88%209
vless://4c687ae5-3a56-4269-950c-ea7306db566d@miva.netvia.ir:443?mode=auto&security=tls&alpn=h3%2Ch2%2Chttp%2F1.1&encryption=none&insecure=0&fp=chrome&type=xhttp&allowInsecure=0&sni=nevra.netvia.ir#%40V2ray_Alpha%F0%9F%8F%88%2010
vless://9370669d-86f1-49d6-9fa6-4a6e655ea46a@sunop.pirersina.ir:2020?mode=gun&security=reality&encryption=mlkem768x25519plus.native.0rtt.96JkbaqUwVk29tRhH5MW7neR1RnGdjZBr7ZHtsFrBRg&pbk=SCykltD1r3UCCKD44mKoIUwXPL28dsQpW1577v5CynA&fp=chrome&type=grpc&sni=gtv1.com&sid=f989a7a54bb0a943#%F0%9F%94%B0%20%40prrofile_purple
vless://4bc774b9-d313-4db1-badf-8c11fca077ac@hozix.ge.takrah.xyz:22?security=none&encryption=mlkem768x25519plus.native.0rtt.9zPrclhhr5_5JCWC6uT0eeqxxfBqRnjKxVQ-XDtW1UE&host=hubspot.com&headerType=http&type=tcp#%F0%9F%94%B0%20%40prrofile_purple
vless://023d7c46-110f-47af-93a9-d479838b1fdf@bala.ishizaki.ir:4443?mode=stream-one&path=%2F&security=reality&encryption=none&pbk=yOnTlo4AiRC0ZtYg5HZ_NTXjGF5ef_9iuk6ux5nIlBg&fp=chrome&type=xhttp&sni=aparat.com&sid=620987e824116db0#%F0%9F%94%B0%20%40prrofile_purple
vless://a9326747-fcd9-466d-b451-9495457edfae@ultrade9.scalenot.com:443?security=reality&encryption=none&pbk=569wS1NplrATtDNPloCVs9H6kA2W05ab9KNMO7LFIhs&headerType=none&fp=firefox&type=tcp&flow=xtls-rprx-vision&sni=storage.yandexcloud.net&sid=54861d36#%F0%9F%94%B0%20%40prrofile_purple
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6OHlPM0FOV2VmdXVHczFsUktYRUNRQTFGRWh4bFdGVjJwcFFNY0JhWm81WT0@18.196.125.99:443#%F0%9F%94%B0%20%40prrofile_purple
vless://8f017030-79f8-4b7c-9762-02bc0aad07df@200.165.226.254:25570?security=reality&encryption=none&pbk=qB_eMu3ZO_wGITnyIqJ7Kt39-h9oHFnHlQQEqA-r3VA&headerType=none&fp=firefox&type=tcp&flow=xtls-rprx-vision&sni=kookas.fi&sid=43dcff53849b81e6#%F0%9F%94%B0%20%40prrofile_purple
vless://4bc774b9-d313-4db1-badf-8c11fca077ac@hozix.ge.takrah.xyz:22?security=&encryption=mlkem768x25519plus.native.0rtt.9zPrclhhr5_5JCWC6uT0eeqxxfBqRnjKxVQ-XDtW1UE&host=hubspot.com&headerType=http&type=tcp#%F0%9F%94%B0%20%40prrofile_purple
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6K1N3dXdzN212UjRwYkE2alhRTUQyak5QZzBBOXhYL096dSthSFlUTWR2Zz0@35.181.166.81:443#%F0%9F%94%B0%20%40prrofile_purple
ss://MjAyMi1ibGFrZTMtY2hhY2hhMjAtcG9seTEzMDU6MEY4R2hIL2pEMjdPaStmYVYweHc0Y05jdjdWVlNhWHI1WldkVXhFZVBoRT0@54.75.77.41:443#%F0%9F%94%B0%20%40prrofile_purple
""".trimIndent().lines().map { it.trim() }.filter {
        it.startsWith("vless://") || it.startsWith("vmess://") || it.startsWith("trojan://") || it.startsWith("ss://")
    }
}
