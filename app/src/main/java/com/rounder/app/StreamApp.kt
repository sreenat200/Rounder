package com.rounder.app

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.rounder.app.StreamApp.Group.INDIA
import com.rounder.app.StreamApp.Group.MUSIC
import com.rounder.app.StreamApp.Group.WORLD

/**
 * A streaming service Rounder can open. The first seven are in the sidebar from the start; people
 * add the others themselves. Names are saved on the phone, so don't rename an entry.
 *
 * @param icon the service's logo, or 0 to draw [mark] on a tile of its [accent] colour
 * @param playsOnlyOnDesktop its phone site won't play video and points at its own app instead, so
 *   it is asked for the full site, still laid out for the phone's width
 */
enum class StreamApp(
    val label: String,
    val url: String,
    val accent: Int,
    val group: Group,
    @DrawableRes val icon: Int = 0,
    val mark: String = "",
    val playsOnlyOnDesktop: Boolean = false,
) {
    NETFLIX("Netflix", "https://www.netflix.com/", 0xFFE50914.toInt(), WORLD, R.drawable.ic_netflix, playsOnlyOnDesktop = true),
    YOUTUBE("YouTube", "https://www.youtube.com/", 0xFFFF0000.toInt(), WORLD, R.drawable.ic_youtube),
    HOTSTAR("JioHotstar", "https://www.hotstar.com/in", 0xFF3898FF.toInt(), INDIA, R.drawable.ic_hotstar),
    STREMIO("Stremio", "https://web.stremio.com/", 0xFF7B5BF5.toInt(), WORLD, R.drawable.ic_stremio),
    ZEE5("ZEE5", "https://www.zee5.com/", 0xFFA855F7.toInt(), INDIA, R.drawable.ic_zee5),
    PRIME("Prime Video", "https://www.primevideo.com/", 0xFF00A8E1.toInt(), WORLD, R.drawable.ic_prime, playsOnlyOnDesktop = true),
    SPOTIFY("Spotify", "https://open.spotify.com/", 0xFF1DB954.toInt(), MUSIC, R.drawable.ic_spotify),

    SONYLIV("SonyLIV", "https://www.sonyliv.com/", 0xFFF5A623.toInt(), INDIA, mark = "LIV"),
    SUNNXT("Sun NXT", "https://www.sunnxt.com/", 0xFFE4572E.toInt(), INDIA, mark = "Sun"),
    AHA("aha", "https://www.aha.video/", 0xFFFF5A1F.toInt(), INDIA, mark = "aha"),
    MANORAMAMAX("manoramaMAX", "https://www.manoramamax.com/", 0xFFD9232E.toInt(), INDIA, mark = "mM"),
    MXPLAYER("MX Player", "https://www.mxplayer.in/", 0xFF1F7AE0.toInt(), INDIA, mark = "MX"),
    HOICHOI("hoichoi", "https://www.hoichoi.tv/", 0xFFE0162B.toInt(), INDIA, mark = "ho"),
    LIONSGATE("Lionsgate Play", "https://lionsgateplay.com/", 0xFFB88A1B.toInt(), INDIA, mark = "LG"),
    SHEMAROOME("ShemarooMe", "https://www.shemaroome.com/", 0xFFC2185B.toInt(), INDIA, mark = "SM"),
    EROSNOW("Eros Now", "https://erosnow.com/", 0xFF8E24AA.toInt(), INDIA, mark = "EN"),
    ETVWIN("ETV Win", "https://www.etvwin.com/", 0xFF2E7DD1.toInt(), INDIA, mark = "Win"),
    CHAUPAL("Chaupal", "https://chaupal.tv/", 0xFFEF6C00.toInt(), INDIA, mark = "Ch"),
    FANCODE("FanCode", "https://www.fancode.com/", 0xFFF4511E.toInt(), INDIA, mark = "FC"),

    CRUNCHYROLL("Crunchyroll", "https://www.crunchyroll.com/", 0xFFFF5E00.toInt(), WORLD, R.drawable.ic_crunchyroll),
    APPLETV("Apple TV", "https://tv.apple.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.ic_appletv),
    DISNEY("Disney+", "https://www.disneyplus.com/", 0xFF1B4DD8.toInt(), WORLD, mark = "D+"),
    HBOMAX("HBO Max", "https://www.hbomax.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.ic_hbomax),
    HULU("Hulu", "https://www.hulu.com/", 0xFF1CE783.toInt(), WORLD, mark = "hu"),
    PARAMOUNT("Paramount+", "https://www.paramountplus.com/", 0xFF2F81FF.toInt(), WORLD, R.drawable.ic_paramount),
    PEACOCK("Peacock", "https://www.peacocktv.com/", 0xFFFCCC12.toInt(), WORLD, mark = "Pk"),
    MUBI("MUBI", "https://mubi.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.ic_mubi),
    PLEX("Plex", "https://watch.plex.tv/", 0xFFEBAF00.toInt(), WORLD, R.drawable.ic_plex),
    TUBI("Tubi", "https://tubitv.com/", 0xFF8B3DFF.toInt(), WORLD, R.drawable.ic_tubi),
    PLUTO("Pluto TV", "https://pluto.tv/", 0xFFFFF200.toInt(), WORLD, mark = "Pl"),
    VIKI("Viki", "https://www.viki.com/", 0xFF1F9CF0.toInt(), WORLD, mark = "vi"),
    TWITCH("Twitch", "https://www.twitch.tv/", 0xFF9146FF.toInt(), WORLD, R.drawable.ic_twitch),
    KICK("Kick", "https://kick.com/", 0xFF53FC19.toInt(), WORLD, R.drawable.ic_kick),
    DAILYMOTION("Dailymotion", "https://www.dailymotion.com/", 0xFF00AAFF.toInt(), WORLD, R.drawable.ic_dailymotion),

    YTMUSIC("YouTube Music", "https://music.youtube.com/", 0xFFFF0000.toInt(), MUSIC, R.drawable.ic_ytmusic),
    JIOSAAVN("JioSaavn", "https://www.jiosaavn.com/", 0xFF2BC5B4.toInt(), MUSIC, mark = "Sa"),
    GAANA("Gaana", "https://gaana.com/", 0xFFE72C30.toInt(), MUSIC, mark = "ga"),
    AMAZONMUSIC("Amazon Music", "https://music.amazon.in/", 0xFF25D1DA.toInt(), MUSIC, mark = "am"),
    APPLEMUSIC("Apple Music", "https://music.apple.com/", 0xFFFA243C.toInt(), MUSIC, R.drawable.ic_applemusic),
    SOUNDCLOUD("SoundCloud", "https://soundcloud.com/", 0xFFFF5500.toInt(), MUSIC, R.drawable.ic_soundcloud),
    DEEZER("Deezer", "https://www.deezer.com/", 0xFFA238FF.toInt(), MUSIC, R.drawable.ic_deezer),
    TIDAL("TIDAL", "https://listen.tidal.com/", 0xFFFFFFFF.toInt(), MUSIC, R.drawable.ic_tidal);

    enum class Group(@StringRes val title: Int) {
        INDIA(R.string.group_india), WORLD(R.string.group_world), MUSIC(R.string.group_music)
    }

    /** Audio carries on when another service is in front. */
    val keepsPlaying: Boolean get() = group == MUSIC

    fun drawable(context: Context): Drawable = if (icon != 0) context.getDrawable(icon)!! else MarkDrawable(mark, accent)

    companion object {
        val STARTERS = entries.take(7)

        fun named(name: String?) = entries.find { it.name == name }
    }
}
