package com.rounder.app

import android.net.Uri

private val HOST = Regex("""([\p{L}\p{N}_-]+\.)+\p{L}[\p{L}\p{N}-]+""")
private val AT_HOME = Regex("""localhost|(127|10)(\.\d{1,3}){3}|192\.168(\.\d{1,3}){2}|172\.(1[6-9]|2\d|3[01])(\.\d{1,3}){2}""")

/**
 * What someone typed, as a full address, or null if it isn't one. Sites on the internet always get a
 * secure connection. A server at home, such as Jellyfin, usually has none, so there it is optional.
 */
fun webAddress(typed: String): String? {
    val text = typed.trim()
    if (text.any(Char::isWhitespace)) return null
    val hasScheme = "://" in text
    val address = Uri.parse(if (hasScheme) text else "https://$text")
    val scheme = address.scheme?.lowercase()
    val host = address.host?.lowercase().orEmpty()
    if (scheme != "http" && scheme != "https" || address.userInfo != null) return null
    val atHome = AT_HOME.matches(host)
    if (!atHome && !HOST.matches(host)) return null
    val secure = !atHome || hasScheme && scheme == "https"
    return address.buildUpon().scheme(if (secure) "https" else "http").build().toString()
}

/** The part of an address people recognise. */
fun siteName(url: String) = Uri.parse(url).host.orEmpty().removePrefix("www.")
