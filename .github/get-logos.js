// Fetches each service's own app icon and prints it as "LOGO <name> <app title> <base64 png>".
// Falls back to the icon its website gives for the home screen.
const ids = {
  NETFLIX: "com.netflix.mediaclient", YOUTUBE: "com.google.android.youtube", HOTSTAR: "in.startv.hotstar",
  STREMIO: "com.stremio.one", ZEE5: "com.graymatrix.did", PRIME: "com.amazon.avod.thirdpartyclient",
  SPOTIFY: "com.spotify.music", SONYLIV: "com.sonyliv", SUNNXT: "com.suntv.sunnxt", AHA: "ahaflix.tv",
  MANORAMAMAX: "com.mmtv.manoramamax.android", MXPLAYER: "com.mxtech.videoplayer.ad", HOICHOI: "com.viewlift.hoichoi",
  LIONSGATE: "com.lionsgateplay.videoapp", SHEMAROOME: "com.saranyu.shemarooworld", EROSNOW: "com.erosnow",
  ETVWIN: "com.etvwin.mobile", CHAUPAL: "com.chaupal", FANCODE: "com.dream11sportsguru",
  CRUNCHYROLL: "com.crunchyroll.crunchyroid", APPLETV: "com.apple.atve.androidtv.appletv", DISNEY: "com.disney.disneyplus",
  HBOMAX: "com.wbd.stream", HULU: "com.hulu.plus", PARAMOUNT: "com.cbs.app", PEACOCK: "com.peacocktv.peacockandroid",
  MUBI: "com.mubi", PLEX: "com.plexapp.android", TUBI: "com.tubitv", PLUTO: "tv.pluto.android", VIKI: "com.viki.android",
  TWITCH: "tv.twitch.android.app", KICK: "com.kick.mobile", DAILYMOTION: "com.dailymotion.dailymotion",
  YTMUSIC: "com.google.android.apps.youtube.music", JIOSAAVN: "com.jio.media.jiobeats", GAANA: "com.gaana",
  AMAZONMUSIC: "com.amazon.mp3", APPLEMUSIC: "com.apple.android.music", SOUNDCLOUD: "com.soundcloud.android",
  DEEZER: "deezer.android.app", TIDAL: "com.aspiro.tidal",
};
const fs = require("fs");
const urls = Object.fromEntries([...fs.readFileSync(__dirname + "/../app/src/main/java/com/rounder/app/StreamApp.kt", "utf8")
  .matchAll(/^ {4}([A-Z0-9]+)\("([^"]+)", "(https:[^"]+)"/gm)].map((m) => [m[1], { label: m[2], url: m[3] }]));
const get = (url) => fetch(url, { signal: AbortSignal.timeout(20000), headers: { "accept-language": "en-IN", "user-agent": "Mozilla/5.0 (X11; Linux x86_64; rv:162.0) Gecko/20100101 Firefox/162.0" } });
const plain = (text) => text.replace(/&amp;/g, "&").replace(/[^\w+.&' -]/g, "").trim().replace(/\s+/g, "_").slice(0, 50);

async function fromStore(query, isSearch) {
  const page = await get(isSearch ? `https://play.google.com/store/search?c=apps&hl=en&gl=IN&q=${encodeURIComponent(query)}` : `https://play.google.com/store/apps/details?hl=en&gl=IN&id=${query}`);
  if (!page.ok) throw new Error(`store ${page.status}`);
  const html = await page.text();
  if (isSearch) {
    const id = html.match(/\/store\/apps\/details\?id=([\w.]+)/)?.[1];
    if (!id) throw new Error("not found in store");
    return fromStore(id, false);
  }
  const icon = html.match(/property="og:image" content="([^"]+)"/)[1].replace(/=[swh]\d.*$/, "") + "=s256-rw";
  return [html.match(/property="og:title" content="([^"]+)"/)[1].replace(/ - Apps on Google Play/, ""), icon.replace("-rw", "")];
}

async function fromSite(url) {
  const page = await get(url);
  const html = await page.text();
  const links = [...html.matchAll(/<link[^>]+>/g)].map((m) => m[0]).filter((l) => /rel="?(apple-touch-icon|icon|shortcut icon)/.test(l));
  const size = (l) => (/apple-touch/.test(l) ? 180 : +(l.match(/sizes="?(\d+)/)?.[1] ?? 1));
  const best = links.sort((a, b) => size(b) - size(a))[0]?.match(/href="?([^"\s>]+)/)?.[1];
  if (!best) throw new Error("no site icon");
  return ["(site)", new URL(best, page.url).href];
}

(async () => {
  for (const [name, { label, url }] of Object.entries(urls)) {
    const problems = [];
    for (const attempt of [() => fromStore(ids[name], false), () => fromStore(label, true), () => fromSite(url)]) {
      try {
        const [title, icon] = await attempt();
        const image = await get(icon);
        if (!image.ok) throw new Error(`icon ${image.status}`);
        console.log(`LOGO ${name} ${plain(title)} ${Buffer.from(await image.arrayBuffer()).toString("base64")}`);
        break;
      } catch (error) {
        problems.push(error.message);
      }
    }
    if (problems.length) console.log(`NOTE ${name} ${problems.join("; ")}`);
  }
})();
