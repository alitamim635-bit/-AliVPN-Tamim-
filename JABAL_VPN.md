# جبل VPN (Jabal VPN)

فیلترشکن رایگان و متن‌باز برای اندروید. این شاخه (`jabal-vpn`) جدا از شاخه‌های دیگر پروژه است.

## حالت‌های اتصال (هدف)

| حالت | هسته‌ی متن‌باز (باید بررسی شود) |
|------|------------------|
| WireGuard / WARP | wireguard-go + Cloudflare WARP |
| WoW (Warp-in-Warp) | bepass-org/warp-plus |
| MASQUE | usque |
| Psiphon | Psiphon-Labs/psiphon-tunnel-core |
| Tor | tor-android (Guardian Project) |

## معماری

- هسته‌های Go با `gomobile` به AAR تبدیل می‌شوند.
- `VpnService` ترافیک را به هسته‌ی انتخاب‌شده می‌دهد.
- رابط کاربری با Jetpack Compose: دکمه‌ی اتصال، انتخاب حالت، سرعت و IP.

## پس‌زمینه

عکس پس‌زمینه را در این مسیر بگذارید:

`app/src/main/res/drawable/bg_home.jpg`

## مراحل

1. WireGuard/WARP کامل و پایدار
2. WoW
3. MASQUE
4. Psiphon و Tor
5. تست روی گوشی واقعی قبل از هر بیلد APK
