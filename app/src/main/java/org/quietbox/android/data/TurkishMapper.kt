package org.quietbox.android.data

/**
 * Translates English identifiers and error messages returned by `quietbox-core` and
 * `quietbox-common` into Turkish, preserving compatibility with the shared TOML config format.
 */
object TurkishMapper {
    const val SCAN_PROFILE = "Automatic"
    private const val SCAN_PROFILE_SHOWN = "Otomatik"
    const val CUSTOM_CATEGORY = "Custom sites"

    fun shownProfile(storedName: String): String =
        if (storedName == SCAN_PROFILE) SCAN_PROFILE_SHOWN else storedName

    fun storedProfile(shownName: String): String =
        if (shownName == SCAN_PROFILE_SHOWN) SCAN_PROFILE else shownName

    fun category(name: String): String = when (name) {
        "Gaming & Community" -> "Oyun ve Topluluk"
        "Developer, Links & Hosting" -> "Yazılım ve Bağlantı"
        "eSIM Stores", "eSIM stores" -> "eSIM Mağazaları"
        "Radio, Audio & Media" -> "Radyo, Ses ve Medya"
        "Sports & Tickets" -> "Spor ve Bilet"
        "News & Reference" -> "Haber ve Kaynak"
        CUSTOM_CATEGORY -> "Özel Siteler"
        "VPN providers" -> "VPN Sağlayıcıları"
        "Crypto exchanges" -> "Kripto Borsaları"
        else -> name
    }

    // Longer substrings precede shorter ones so partial replacements do not corrupt full phrases.
    private val errorReplacements: List<Pair<String, String>> = listOf(
        "android requires stream options (--split-pos or --tlsrec)" to
            "Android için akış seçeneklerini kullanın (--split-pos veya --tlsrec)",
        "no usable DNS server answered" to
            "hiçbir DNS sunucusundan düzgün yanıt alınamadı; internet bağlantınızı kontrol edin",
        "invalid recommended DNS server" to "geçersiz DNS sunucusu",
        "empty strategy" to "bayraklar boş olamaz",
        "unsupported option" to "desteklenmeyen seçenek",
        "unsupported desync mode" to "desteklenmeyen desync modu",
        "unsupported fooling" to "desteklenmeyen fooling türü",
        "only one split mode is allowed" to "yalnızca bir bölme modu kullanılabilir",
        "--dpi-desync is missing" to "--dpi-desync eksik",
        "fakes need --dpi-desync-ttl or --dpi-desync-fooling" to
            "sahte paketler için --dpi-desync-ttl veya --dpi-desync-fooling gerekli",
        "repeats must be 1-64" to "tekrar sayısı 1-64 arasında olmalı",
        "split modes only support a positive number as seqovl" to
            "bölme modlarında seqovl pozitif bir sayı olmalı",
        "needs --split-pos or --tlsrec" to "--split-pos veya --tlsrec gerekli",
        "altorder must be 0-3 plus 0, 8 or 16" to "altorder 0-3 ile 0, 8 veya 16'nın toplamı olmalı",
        "more than 64 split positions" to "en fazla 64 bölme konumu girilebilir",
        "invalid split position" to "geçersiz bölme konumu",
        "invalid number" to "geçersiz sayı",
        "invalid fake-tls-mod" to "geçersiz fake-tls-mod",
        "expected 0xHEX, got" to "0xHEX biçiminde olmalı, girilen:",
        "invalid '" to "geçersiz değer '",
        "invalid DoH address" to "Geçersiz DoH adresi",
        "invalid DoT port" to "Geçersiz DoT portu",
        "invalid DoT host" to "Geçersiz DoT sunucusu",
        "expected https://…, tls://… or an IP address" to "https://…, tls://… veya bir IP adresi girin",
        "Permission denied" to "İzin verilmedi",
        "No such file or directory" to "Dosya veya klasör bulunamadı",
        "No space left on device" to "Diskte yer kalmadı",
    )

    fun error(message: String): String =
        errorReplacements.fold(message) { acc, (en, tr) -> acc.replace(en, tr) }

    fun modeLabel(profileName: String, streamMode: String): String {
        val origin = if (profileName == SCAN_PROFILE) "Otomatik" else "Özel"
        return if (streamMode.isBlank()) origin else "$origin · $streamMode"
    }
}
