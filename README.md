# Tidecast

An open source IPTV player for Fire TV, Android TV and your computer. It is only a player: it includes no channels, playlists or provider logins. Use it with sources you have the right to watch.

## What it does

- Live TV with low delay, movies and series, with search, favourites and recently watched
- Profiles, each with its own sources, favourites, history and settings
- Parental codes: ask for 4 digits to open a profile, to change its settings, or both
- Several sources at once: switch between them or merge them into one list
- Hide categories you do not want, per profile and per source
- Pin categories to the top, put them in your own order, and find them by name or by source
- Programme guide, resume where you stopped, next episode plays by itself
- Lists refresh by themselves (every 6 hours unless you change it) or when you ask
- The TV app looks for a new version here when it opens. You can turn that off

## Ways to add channels

| Source | What you enter | TV | Computer |
|---|---|---|---|
| Login | Xtream Codes server, username and password | Yes | Yes |
| Link | An M3U playlist. Links that contain a login are turned into one | Yes | Yes |
| File | An M3U file | No | Yes |
| TV tuner | The address of an HDHomeRun compatible tuner on your network | Yes | Yes |
| One channel | A single HLS, MPEG-TS or video address | Yes | Yes |

M3U playlists can have an XMLTV guide on the computer version. On TV, the guide works with logins only.

## Fire TV and Android TV

Needs Android 6 or newer. Fire TV models that run Vega OS cannot install Android apps.

1. Download the APK from [Releases](https://github.com/juliano-gouveia/tidecast/releases/latest).
2. Install it with the Downloader app, or with `adb install -r Tidecast-FireTV.apk`.
3. To let it update itself, allow Tidecast under "Install unknown apps". Android asks you to confirm each update.

Hold OK on a category (right-click on a computer) to pin it to the top or hide it. Hidden ones come back in Settings, under the source's name. To change the order, press Reorganise next to the category search, press OK on a category, move it with Up and Down, and press OK again. On a computer, drag them. For a child's profile, set a code and turn on "Ask for the code to change its settings and sources", otherwise hidden categories can be shown again.

**Remote:** Up and Down change channel. OK shows the guide. Hold OK, or press Menu, to add a favourite. Play/Pause pauses live TV and then returns to live.

## Computer

Needs [Node.js](https://nodejs.org) 20 or newer. [ffmpeg](https://ffmpeg.org) is optional and converts streams the browser cannot play.

```
git clone https://github.com/juliano-gouveia/tidecast
cd tidecast
npm install
npm start
```

Then open http://localhost:4780. On Windows you can double-click `start.cmd` instead, which also fetches updates first. Page Up and Page Down change channel, F toggles full screen.

## Privacy

Tidecast has no accounts, ads or tracking. Logins are stored on your device, unencrypted, in the app's private storage or your browser. The computer version only accepts connections from the same computer. The TV app asks GitHub for new versions when it opens, unless you turn that off.

Codes are stored as salted hashes. They keep children out, but on a computer someone who knows browsers well can get around them. A lost code cannot be looked up: on TV, the only fix is clearing the app's data.

## Development

- `npm run mock` starts a fake provider with test patterns at http://localhost:4790 (login demo / demo). It needs ffmpeg.
- `cd android` then `gradlew assembleRelease` builds the TV app. You need JDK 21 and the Android SDK. Without a `keystore.properties` file the APK is unsigned.
- If you publish your own version, change the address in `Updater.java`. Updates must be signed with the same key as the installed app.

## Licence

[MIT](LICENSE). Tidecast uses [hls.js](https://github.com/video-dev/hls.js), [mpegts.js](https://github.com/xqq/mpegts.js) and [AndroidX Media3](https://github.com/androidx/media) (Apache 2.0), and [Glide](https://github.com/bumptech/glide) (BSD, MIT and Apache 2.0).
