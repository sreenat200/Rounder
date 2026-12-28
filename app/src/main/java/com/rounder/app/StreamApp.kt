package com.rounder.app

import androidx.annotation.DrawableRes

/**
 * One streaming service in the switcher.
 *
 * @param desktopSite start in desktop mode, for services whose mobile page only advertises their own app
 * @param keepsPlaying audio carries on when another service is in front
 */
enum class StreamApp(
    val label: String,
    val url: String,
    val accent: Int,
    @DrawableRes val icon: Int,
    val desktopSite: Boolean = false,
    val keepsPlaying: Boolean = false,
) {
    NETFLIX("Netflix", "https://www.netflix.com/", 0xFFE50914.toInt(), R.drawable.ic_netflix, desktopSite = true),
    YOUTUBE("YouTube", "https://www.youtube.com/", 0xFFFF0000.toInt(), R.drawable.ic_youtube),
    HOTSTAR("JioHotstar", "https://www.hotstar.com/in", 0xFF3898FF.toInt(), R.drawable.ic_hotstar),
    STREMIO("Stremio", "https://web.stremio.com/", 0xFF7B5BF5.toInt(), R.drawable.ic_stremio),
    ZEE5("ZEE5", "https://www.zee5.com/", 0xFFA855F7.toInt(), R.drawable.ic_zee5),
    PRIME("Prime Video", "https://www.primevideo.com/", 0xFF00A8E1.toInt(), R.drawable.ic_prime, desktopSite = true),
    SPOTIFY("Spotify", "https://open.spotify.com/", 0xFF1DB954.toInt(), R.drawable.ic_spotify, keepsPlaying = true),
}
