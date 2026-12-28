package com.rounder.app

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.rounder.app.StreamApp.Group.INDIA
import com.rounder.app.StreamApp.Group.MUSIC
import com.rounder.app.StreamApp.Group.WORLD

/**
 * A streaming service Rounder can open. The first seven are in the sidebar from the start; people
 * add the others themselves. Names are saved on the phone, so don't rename an entry.
 *
 * @param accent a colour from its brand, for the launch glow and the mark beside its logo
 * @param logo its own app icon; `.github/get-logos.js` fetches the current ones
 * @param playsOnlyOnDesktop its phone site won't play video and points at its own app instead, so
 *   it is asked for the full site, still laid out for the phone's width
 * @param ownApp the package of its own app, where some plans only play there
 */
enum class StreamApp(
    val label: String,
    val url: String,
    val accent: Int,
    val group: Group,
    @DrawableRes val logo: Int,
    val playsOnlyOnDesktop: Boolean = false,
    val ownApp: String? = null,
) {
    NETFLIX("Netflix", "https://www.netflix.com/", 0xFFE50914.toInt(), WORLD, R.drawable.logo_netflix, playsOnlyOnDesktop = true),
    YOUTUBE("YouTube", "https://www.youtube.com/", 0xFFFF0000.toInt(), WORLD, R.drawable.logo_youtube),
    HOTSTAR("JioHotstar", "https://www.hotstar.com/in", 0xFF3898FF.toInt(), INDIA, R.drawable.logo_hotstar, ownApp = "in.startv.hotstar"),
    STREMIO("Stremio", "https://web.stremio.com/", 0xFF7B5BF5.toInt(), WORLD, R.drawable.logo_stremio),
    ZEE5("ZEE5", "https://www.zee5.com/", 0xFFA855F7.toInt(), INDIA, R.drawable.logo_zee5),
    PRIME("Prime Video", "https://www.primevideo.com/", 0xFF00A8E1.toInt(), WORLD, R.drawable.logo_prime, playsOnlyOnDesktop = true),
    SPOTIFY("Spotify", "https://open.spotify.com/", 0xFF1DB954.toInt(), MUSIC, R.drawable.logo_spotify),

    SONYLIV("SonyLIV", "https://www.sonyliv.com/", 0xFFF5A623.toInt(), INDIA, R.drawable.logo_sonyliv),
    SUNNXT("Sun NXT", "https://www.sunnxt.com/", 0xFFE4572E.toInt(), INDIA, R.drawable.logo_sunnxt),
    AHA("aha", "https://www.aha.video/", 0xFFFF5A1F.toInt(), INDIA, R.drawable.logo_aha),
    MANORAMAMAX("manoramaMAX", "https://www.manoramamax.com/", 0xFFD9232E.toInt(), INDIA, R.drawable.logo_manoramamax),
    HOICHOI("hoichoi", "https://www.hoichoi.tv/", 0xFFE0162B.toInt(), INDIA, R.drawable.logo_hoichoi),
    LIONSGATE("Lionsgate Play", "https://lionsgateplay.com/", 0xFFB88A1B.toInt(), INDIA, R.drawable.logo_lionsgate),
    SHEMAROOME("ShemarooMe", "https://www.shemaroome.com/", 0xFFC2185B.toInt(), INDIA, R.drawable.logo_shemaroome),
    EROSNOW("Eros Now", "https://erosnow.com/", 0xFF8E24AA.toInt(), INDIA, R.drawable.logo_erosnow),
    ETVWIN("ETV Win", "https://www.etvwin.com/", 0xFF2E7DD1.toInt(), INDIA, R.drawable.logo_etvwin),
    CHAUPAL("Chaupal", "https://chaupal.tv/", 0xFFEF6C00.toInt(), INDIA, R.drawable.logo_chaupal),
    FANCODE("FanCode", "https://www.fancode.com/", 0xFFF4511E.toInt(), INDIA, R.drawable.logo_fancode),

    CRUNCHYROLL("Crunchyroll", "https://www.crunchyroll.com/", 0xFFFF5E00.toInt(), WORLD, R.drawable.logo_crunchyroll),
    APPLETV("Apple TV", "https://tv.apple.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_appletv),
    DISNEY("Disney+", "https://www.disneyplus.com/", 0xFF1B4DD8.toInt(), WORLD, R.drawable.logo_disney),
    HBOMAX("HBO Max", "https://www.hbomax.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_hbomax),
    HULU("Hulu", "https://www.hulu.com/", 0xFF1CE783.toInt(), WORLD, R.drawable.logo_hulu),
    PARAMOUNT("Paramount+", "https://www.paramountplus.com/", 0xFF2F81FF.toInt(), WORLD, R.drawable.logo_paramount),
    PEACOCK("Peacock", "https://www.peacocktv.com/", 0xFFFCCC12.toInt(), WORLD, R.drawable.logo_peacock),
    MUBI("MUBI", "https://mubi.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_mubi),
    PLEX("Plex", "https://watch.plex.tv/", 0xFFEBAF00.toInt(), WORLD, R.drawable.logo_plex),
    TUBI("Tubi", "https://tubitv.com/", 0xFF8B3DFF.toInt(), WORLD, R.drawable.logo_tubi),
    PLUTO("Pluto TV", "https://pluto.tv/", 0xFFFFF200.toInt(), WORLD, R.drawable.logo_pluto),
    VIKI("Viki", "https://www.viki.com/", 0xFF1F9CF0.toInt(), WORLD, R.drawable.logo_viki),
    TWITCH("Twitch", "https://www.twitch.tv/", 0xFF9146FF.toInt(), WORLD, R.drawable.logo_twitch),
    KICK("Kick", "https://kick.com/", 0xFF53FC19.toInt(), WORLD, R.drawable.logo_kick),
    DAILYMOTION("Dailymotion", "https://www.dailymotion.com/", 0xFF00AAFF.toInt(), WORLD, R.drawable.logo_dailymotion),

    YTMUSIC("YouTube Music", "https://music.youtube.com/", 0xFFFF0000.toInt(), MUSIC, R.drawable.logo_ytmusic),
    JIOSAAVN("JioSaavn", "https://www.jiosaavn.com/", 0xFF2BC5B4.toInt(), MUSIC, R.drawable.logo_jiosaavn),
    GAANA("Gaana", "https://gaana.com/", 0xFFE72C30.toInt(), MUSIC, R.drawable.logo_gaana),
    AMAZONMUSIC("Amazon Music", "https://music.amazon.in/", 0xFF25D1DA.toInt(), MUSIC, R.drawable.logo_amazonmusic),
    APPLEMUSIC("Apple Music", "https://music.apple.com/", 0xFFFA243C.toInt(), MUSIC, R.drawable.logo_applemusic),
    SOUNDCLOUD("SoundCloud", "https://soundcloud.com/", 0xFFFF5500.toInt(), MUSIC, R.drawable.logo_soundcloud),
    DEEZER("Deezer", "https://www.deezer.com/", 0xFFA238FF.toInt(), MUSIC, R.drawable.logo_deezer),
    TIDAL("TIDAL", "https://listen.tidal.com/", 0xFFFFFFFF.toInt(), MUSIC, R.drawable.logo_tidal);

    enum class Group(@StringRes val title: Int) {
        INDIA(R.string.group_india), WORLD(R.string.group_world), MUSIC(R.string.group_music)
    }

    /** Audio carries on when another service is in front. */
    val keepsPlaying: Boolean get() = group == MUSIC

    companion object {
        val STARTERS = entries.take(7)

        /** Services that became part of another one. MX Player's site now sends people to Prime Video. */
        private val MOVED = mapOf("MXPLAYER" to PRIME)

        fun named(name: String?) = entries.find { it.name == name } ?: MOVED[name]
    }
}
