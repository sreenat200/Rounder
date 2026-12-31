package com.rounder.browser

import java.net.URLEncoder

class SearchEngine(val id: String, val name: String, private val address: String, val logo: Int = 0) {
    fun find(words: String) = address.replace("%s", URLEncoder.encode(words, "UTF-8"))
}

val SEARCH_ENGINES = listOf(
    SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s", R.drawable.logo_duckduckgo),
    SearchEngine("google", "Google", "https://www.google.com/search?q=%s", R.drawable.logo_google),
    SearchEngine("bing", "Bing", "https://www.bing.com/search?q=%s", R.drawable.logo_bing),
    SearchEngine("brave", "Brave", "https://search.brave.com/search?q=%s", R.drawable.logo_brave),
    SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=%s", R.drawable.logo_ecosia),
    SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?q=%s", R.drawable.logo_startpage),
)

fun searchEngine(prefs: Prefs): SearchEngine =
    if (prefs.search == "custom" && "%s" in prefs.customSearch) SearchEngine("custom", "Your own", prefs.customSearch)
    else SEARCH_ENGINES.firstOrNull { it.id == prefs.search } ?: SEARCH_ENGINES.first()

private val IP = Regex("""\d{1,3}(\.\d{1,3}){3}""")
private val HOST = Regex("""([\p{L}\p{N}_]([\p{L}\p{M}\p{N}_-]*[\p{L}\p{M}\p{N}])?\.)+\p{L}[\p{L}\p{M}\p{N}-]+\.?""")

/** What the person typed, as an address if it looks like one and as a search if it doesn't. */
fun addressFor(typed: String, engine: SearchEngine): String {
    val text = typed.trim()
    val scheme = text.substringBefore(":", "").lowercase()
    if (scheme in setOf("http", "https", "view-source", "moz-extension") && text.length > scheme.length + 3) return text
    if (text == "about:blank" || text == "about:config") return text
    if (!text.contains(Regex("\\s"))) {
        val host = text.substringBefore("/").substringBefore("?").substringBefore("#").substringBefore(":")
        val port = text.substringBefore("/").substringAfter(":", "")
        val validPort = port.isEmpty() || port.toIntOrNull() in 1..65535
        if (validPort && (host == "localhost" || IP.matches(host))) return "http://$text" // home servers rarely have https
        if (validPort && HOST.matches(host)) return "https://$text"
    }
    return engine.find(text)
}

fun hostOf(url: String): String {
    // Browsers read a backslash as a slash, so "https://evil.com\@bank.com" is evil.com.
    val place = url.removePrefix("view-source:").substringAfter("://", "").takeWhile { it !in "/\\?#" }.substringAfterLast("@").lowercase()
    return if (place.startsWith("[")) place.substringBefore("]") + "]" else place.substringBeforeLast(":")
}

/** The host as shown to people. */
fun siteOf(url: String): String = hostOf(url).removePrefix("www.").removePrefix("m.").ifEmpty { url }

/** [site] without a language in front: "wikipedia.org" for "en.wikipedia.org". */
fun nameOf(site: String): String {
    val rest = site.substringAfter(".", "")
    return if (site.indexOf('.') == 2 && '.' in rest && !rest.startsWith("co.") && !rest.startsWith("com.")) rest else site
}

fun isWeb(url: String) = url.startsWith("https://") || url.startsWith("http://")
