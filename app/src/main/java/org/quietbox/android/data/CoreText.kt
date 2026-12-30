package org.quietbox.android.data

import org.quietbox.android.R

/** What quietbox-core says in English, in the language of the app. `text` looks a string resource up. */
object CoreText {
    const val SCAN_PROFILE = "Automatic"
    const val CUSTOM_CATEGORY = "Custom sites"

    fun shownProfile(storedName: String, text: (Int) -> String): String =
        if (storedName == SCAN_PROFILE) text(R.string.profile_automatic) else storedName

    fun storedProfile(shownName: String, text: (Int) -> String): String =
        if (shownName == text(R.string.profile_automatic)) SCAN_PROFILE else shownName

    /** Null for a category the app does not know. */
    fun category(name: String): Int? = when (name) {
        "Gaming & Community" -> R.string.category_gaming
        "Developer, Links & Hosting" -> R.string.category_developer
        "eSIM Stores", "eSIM stores" -> R.string.category_esim
        "Radio, Audio & Media" -> R.string.category_media
        "Sports & Tickets" -> R.string.category_sports
        "News & Reference" -> R.string.category_news
        CUSTOM_CATEGORY -> R.string.category_custom
        "VPN providers" -> R.string.category_vpn
        "Crypto exchanges" -> R.string.category_crypto
        else -> null
    }

    // Longer substrings precede shorter ones so partial replacements do not corrupt full phrases.
    internal val errors: List<Pair<String, Int>> = listOf(
        "android requires stream options (--split-pos or --tlsrec)" to R.string.error_android_stream,
        "no usable DNS server answered" to R.string.error_no_dns,
        "invalid recommended DNS server" to R.string.error_recommended_dns,
        "empty strategy" to R.string.error_empty_strategy,
        "unsupported option" to R.string.error_unsupported_option,
        "unsupported desync mode" to R.string.error_unsupported_mode,
        "unsupported fooling" to R.string.error_unsupported_fooling,
        "only one split mode is allowed" to R.string.error_one_split_mode,
        "--dpi-desync is missing" to R.string.error_desync_missing,
        "fakes need --dpi-desync-ttl or --dpi-desync-fooling" to R.string.error_fakes_need,
        "repeats must be 1-64" to R.string.error_repeats,
        "split modes only support a positive number as seqovl" to R.string.error_seqovl,
        "needs --split-pos or --tlsrec" to R.string.error_needs_split,
        "altorder must be 0-3 plus 0, 8 or 16" to R.string.error_altorder,
        "more than 64 split positions" to R.string.error_many_positions,
        "invalid split position" to R.string.error_position,
        "invalid number" to R.string.error_number,
        "invalid fake-tls-mod" to R.string.error_fake_tls_mod,
        "expected 0xHEX, got" to R.string.error_hex,
        "invalid '" to R.string.error_value,
        "invalid DoH address" to R.string.error_doh_address,
        "invalid DoT port" to R.string.error_dot_port,
        "invalid DoT host" to R.string.error_dot_host,
        "expected https://…, tls://… or an IP address" to R.string.error_server_format,
        "Permission denied" to R.string.error_permission,
        "No such file or directory" to R.string.error_no_file,
        "No space left on device" to R.string.error_no_space,
    )

    fun error(message: String, text: (Int) -> String): String =
        errors.fold(message) { acc, (english, id) -> acc.replace(english, text(id)) }

    fun modeLabel(profileName: String, streamMode: String, text: (Int) -> String): String {
        val origin = text(if (profileName == SCAN_PROFILE) R.string.profile_automatic else R.string.profile_custom)
        return if (streamMode.isBlank()) origin else "$origin · $streamMode"
    }
}
