package com.rounder.app

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.rounder.app.StreamApp.Group.INDIA
import com.rounder.app.StreamApp.Group.MUSIC
import com.rounder.app.StreamApp.Group.WORLD

/**
 * A streaming service Rounder can open: one of the built-in ones below, or a website the person added
 * themselves. The first seven are in the sidebar from the start. Names are saved on the phone, so
 * don't rename one.
 *
 * @param accent a colour from its brand, for the launch glow and the mark beside its logo
 * @param group null for a website the person added
 * @param logo its own app icon; `.github/get-logos.js` fetches the current ones. 0 if it has none.
 * @param playsOnlyOnDesktop its phone site won't play video and points at its own app instead, so
 *   it is asked for the full site, still laid out for the phone's width
 * @param ownApp the package of its own app, where some plans only play there
 */
class StreamApp private constructor(
    val name: String,
    val label: String,
    val url: String,
    val accent: Int,
    val group: Group?,
    @DrawableRes val logo: Int,
    val playsOnlyOnDesktop: Boolean = false,
    val ownApp: String? = null,
) {
    enum class Group(@StringRes val title: Int) {
        INDIA(R.string.group_india), WORLD(R.string.group_world), MUSIC(R.string.group_music)
    }

    /** Added by the person, rather than built in. */
    val isOwn: Boolean get() = group == null

    /** Audio carries on when another service is in front. */
    val keepsPlaying: Boolean get() = group == MUSIC

    fun icon(context: Context): Drawable = if (logo != 0) context.getDrawable(logo)!! else SiteIcon.of(context, this)

    // Websites are read from the settings each time, so the same one can be more than one object.
    override fun equals(other: Any?) = other is StreamApp && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name

    companion object {
        val NETFLIX = StreamApp("NETFLIX", "Netflix", "https://www.netflix.com/", 0xFFE50914.toInt(), WORLD, R.drawable.logo_netflix, playsOnlyOnDesktop = true)
        val YOUTUBE = StreamApp("YOUTUBE", "YouTube", "https://www.youtube.com/", 0xFFFF0000.toInt(), WORLD, R.drawable.logo_youtube)
        val HOTSTAR = StreamApp("HOTSTAR", "JioHotstar", "https://www.hotstar.com/in", 0xFF3898FF.toInt(), INDIA, R.drawable.logo_hotstar, ownApp = "in.startv.hotstar")
        val STREMIO = StreamApp("STREMIO", "Stremio", "https://web.stremio.com/", 0xFF7B5BF5.toInt(), WORLD, R.drawable.logo_stremio)
        val ZEE5 = StreamApp("ZEE5", "ZEE5", "https://www.zee5.com/", 0xFFA855F7.toInt(), INDIA, R.drawable.logo_zee5)
        val PRIME = StreamApp("PRIME", "Prime Video", "https://www.primevideo.com/", 0xFF00A8E1.toInt(), WORLD, R.drawable.logo_prime, playsOnlyOnDesktop = true)
        val SPOTIFY = StreamApp("SPOTIFY", "Spotify", "https://open.spotify.com/", 0xFF1DB954.toInt(), MUSIC, R.drawable.logo_spotify)

        val SONYLIV = StreamApp("SONYLIV", "SonyLIV", "https://www.sonyliv.com/", 0xFFF5A623.toInt(), INDIA, R.drawable.logo_sonyliv)
        val SUNNXT = StreamApp("SUNNXT", "Sun NXT", "https://www.sunnxt.com/", 0xFFE4572E.toInt(), INDIA, R.drawable.logo_sunnxt)
        val AHA = StreamApp("AHA", "aha", "https://www.aha.video/", 0xFFFF5A1F.toInt(), INDIA, R.drawable.logo_aha)
        val MANORAMAMAX = StreamApp("MANORAMAMAX", "manoramaMAX", "https://www.manoramamax.com/", 0xFFD9232E.toInt(), INDIA, R.drawable.logo_manoramamax)
        val HOICHOI = StreamApp("HOICHOI", "hoichoi", "https://www.hoichoi.tv/", 0xFFE0162B.toInt(), INDIA, R.drawable.logo_hoichoi)
        val LIONSGATE = StreamApp("LIONSGATE", "Lionsgate Play", "https://lionsgateplay.com/", 0xFFB88A1B.toInt(), INDIA, R.drawable.logo_lionsgate)
        val SHEMAROOME = StreamApp("SHEMAROOME", "ShemarooMe", "https://www.shemaroome.com/", 0xFFC2185B.toInt(), INDIA, R.drawable.logo_shemaroome)
        val EROSNOW = StreamApp("EROSNOW", "Eros Now", "https://erosnow.com/", 0xFF8E24AA.toInt(), INDIA, R.drawable.logo_erosnow)
        val ETVWIN = StreamApp("ETVWIN", "ETV Win", "https://www.etvwin.com/", 0xFF2E7DD1.toInt(), INDIA, R.drawable.logo_etvwin)
        val CHAUPAL = StreamApp("CHAUPAL", "Chaupal", "https://chaupal.tv/", 0xFFEF6C00.toInt(), INDIA, R.drawable.logo_chaupal)
        val FANCODE = StreamApp("FANCODE", "FanCode", "https://www.fancode.com/", 0xFFF4511E.toInt(), INDIA, R.drawable.logo_fancode)

        val CRUNCHYROLL = StreamApp("CRUNCHYROLL", "Crunchyroll", "https://www.crunchyroll.com/", 0xFFFF5E00.toInt(), WORLD, R.drawable.logo_crunchyroll)
        val APPLETV = StreamApp("APPLETV", "Apple TV", "https://tv.apple.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_appletv)
        val DISNEY = StreamApp("DISNEY", "Disney+", "https://www.disneyplus.com/", 0xFF1B4DD8.toInt(), WORLD, R.drawable.logo_disney)
        val HBOMAX = StreamApp("HBOMAX", "HBO Max", "https://www.hbomax.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_hbomax)
        val HULU = StreamApp("HULU", "Hulu", "https://www.hulu.com/", 0xFF1CE783.toInt(), WORLD, R.drawable.logo_hulu)
        val PARAMOUNT = StreamApp("PARAMOUNT", "Paramount+", "https://www.paramountplus.com/", 0xFF2F81FF.toInt(), WORLD, R.drawable.logo_paramount)
        val PEACOCK = StreamApp("PEACOCK", "Peacock", "https://www.peacocktv.com/", 0xFFFCCC12.toInt(), WORLD, R.drawable.logo_peacock)
        val MUBI = StreamApp("MUBI", "MUBI", "https://mubi.com/", 0xFFFFFFFF.toInt(), WORLD, R.drawable.logo_mubi)
        val PLEX = StreamApp("PLEX", "Plex", "https://watch.plex.tv/", 0xFFEBAF00.toInt(), WORLD, R.drawable.logo_plex)
        val TUBI = StreamApp("TUBI", "Tubi", "https://tubitv.com/", 0xFF8B3DFF.toInt(), WORLD, R.drawable.logo_tubi)
        val PLUTO = StreamApp("PLUTO", "Pluto TV", "https://pluto.tv/", 0xFFFFF200.toInt(), WORLD, R.drawable.logo_pluto)
        val VIKI = StreamApp("VIKI", "Viki", "https://www.viki.com/", 0xFF1F9CF0.toInt(), WORLD, R.drawable.logo_viki)
        val TWITCH = StreamApp("TWITCH", "Twitch", "https://www.twitch.tv/", 0xFF9146FF.toInt(), WORLD, R.drawable.logo_twitch)
        val KICK = StreamApp("KICK", "Kick", "https://kick.com/", 0xFF53FC19.toInt(), WORLD, R.drawable.logo_kick)
        val DAILYMOTION = StreamApp("DAILYMOTION", "Dailymotion", "https://www.dailymotion.com/", 0xFF00AAFF.toInt(), WORLD, R.drawable.logo_dailymotion)

        val YTMUSIC = StreamApp("YTMUSIC", "YouTube Music", "https://music.youtube.com/", 0xFFFF0000.toInt(), MUSIC, R.drawable.logo_ytmusic)
        val JIOSAAVN = StreamApp("JIOSAAVN", "JioSaavn", "https://www.jiosaavn.com/", 0xFF2BC5B4.toInt(), MUSIC, R.drawable.logo_jiosaavn)
        val GAANA = StreamApp("GAANA", "Gaana", "https://gaana.com/", 0xFFE72C30.toInt(), MUSIC, R.drawable.logo_gaana)
        val AMAZONMUSIC = StreamApp("AMAZONMUSIC", "Amazon Music", "https://music.amazon.in/", 0xFF25D1DA.toInt(), MUSIC, R.drawable.logo_amazonmusic)
        val APPLEMUSIC = StreamApp("APPLEMUSIC", "Apple Music", "https://music.apple.com/", 0xFFFA243C.toInt(), MUSIC, R.drawable.logo_applemusic)
        val SOUNDCLOUD = StreamApp("SOUNDCLOUD", "SoundCloud", "https://soundcloud.com/", 0xFFFF5500.toInt(), MUSIC, R.drawable.logo_soundcloud)
        val DEEZER = StreamApp("DEEZER", "Deezer", "https://www.deezer.com/", 0xFFA238FF.toInt(), MUSIC, R.drawable.logo_deezer)
        val TIDAL = StreamApp("TIDAL", "TIDAL", "https://listen.tidal.com/", 0xFFFFFFFF.toInt(), MUSIC, R.drawable.logo_tidal)

        /** Every built-in service, in the order of the list. */
        val entries = listOf(
            NETFLIX, YOUTUBE, HOTSTAR, STREMIO, ZEE5, PRIME, SPOTIFY, SONYLIV,
            SUNNXT, AHA, MANORAMAMAX, HOICHOI, LIONSGATE, SHEMAROOME, EROSNOW, ETVWIN,
            CHAUPAL, FANCODE, CRUNCHYROLL, APPLETV, DISNEY, HBOMAX, HULU, PARAMOUNT,
            PEACOCK, MUBI, PLEX, TUBI, PLUTO, VIKI, TWITCH, KICK,
            DAILYMOTION, YTMUSIC, JIOSAAVN, GAANA, AMAZONMUSIC, APPLEMUSIC, SOUNDCLOUD, DEEZER,
            TIDAL,
        )

        val STARTERS = entries.take(7)

        /** Services that became part of another one. MX Player's site now sends people to Prime Video. */
        private val MOVED = mapOf("MXPLAYER" to PRIME)

        /** A built-in service. [Settings.named] knows the person's own websites too. */
        fun named(name: String?) = entries.find { it.name == name } ?: MOVED[name]

        private val OWN_ACCENTS = intArrayOf(0xFF4F8CFF.toInt(), 0xFF22B07D.toInt(), 0xFFE0588A.toInt(), 0xFFE08A3C.toInt(), 0xFF9A6BF2.toInt(), 0xFF2FA8B8.toInt())

        fun own(name: String, label: String, url: String) =
            StreamApp(name, label, url, OWN_ACCENTS[Math.floorMod(name.hashCode(), OWN_ACCENTS.size)], group = null, logo = 0)
    }
}
