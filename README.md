<img src="public/icon.svg" width="88" alt="">

# Tidecast

An open source IPTV player for Fire TV, Android TV and your computer. It is only a player: it includes no channels, playlists or provider logins. Use it with sources you have the right to watch.

![Home on Fire TV](docs/home.jpg)

| | |
|---|---|
| ![Live TV with the channel playing behind the tiles](docs/live.jpg) | ![Movies](docs/movies.jpg) |
| ![The menu in the Glass theme](docs/menu.jpg) | ![The PIN wheel](docs/pin.jpg) |

The pictures show the TV app with made-up titles and artwork from the test provider in this repository. The computer version has a different layout.

## What it does

- A home screen with rows for what you were watching, your list and every category. On TV, a title of the day is at the top, and the card you are on opens into a wide picture with its story
- On TV, the channel you are on plays live and muted in its card, and opens full screen without connecting again. You can turn that off
- Live TV with low delay, movies and series, and one search for all of them
- Story, cast, rating, seasons and episodes, when your provider sends them
- Profiles, each with its own sources, favourites, history and settings
- Parental codes: ask for 4 digits to open a profile, to change its settings, or both
- Several sources at once: switch between them or merge them into one list
- Five themes on TV: the sunset of the logo, true black, clear glass, light and aurora
- Hide categories you do not want, per profile and per source
- Pin categories to the top, put them in your own order, and find them by name or by source
- Programme guide, resume where you stopped, next episode plays by itself
- On TV, a short opening: the logo, a sound, and waves that wash up the screen and uncover the app. Settings can mute it or leave it out, and any key skips it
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

Press Up at the top, Left at the start of a row, or Back, for the bar with the sections. "Categories" in it lists the categories of the section you are in. Hold OK on a category (right-click in the list on a computer) to pin it to the top or hide it. Hidden ones come back in Settings, under the source's name. To change the order, press the up and down arrows next to the category search, press OK on a category, move it with Up and Down, and press OK again. On a computer, drag them. For a child's profile, set a code and turn on "Ask for the code to change its settings and sources", otherwise hidden categories can be shown again.

**Remote:** Down plays the next channel of the same category and Up the one before. After the last comes the first. A channel opened from your favourites steps through your favourites instead. OK shows the guide. Hold OK, or press Menu, to add something to My List. Back goes to the bar, then Home, then out. Play/Pause pauses live TV and then returns to live.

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

Copyright (C) 2026 juliano-gouveia. [GPL v3](LICENSE) with the [additional terms in NOTICE](NOTICE): you may use, change and share Tidecast, but you must credit this project with a link, publish your source code under the same licence, and give your version its own name and logo.

Tidecast uses [hls.js](https://github.com/video-dev/hls.js), [mpegts.js](https://github.com/xqq/mpegts.js) and [AndroidX Media3](https://github.com/androidx/media) and Leanback (Apache 2.0), and [Glide](https://github.com/bumptech/glide) (BSD, MIT and Apache 2.0).
