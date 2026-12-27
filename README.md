<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="108" alt="Lyrically" />

# Lyrically

**Search, download, embed, edit, and view synced lyrics on Android.**

<p>
  <a href="https://t.me/lyricallyupdates"><img src="https://img.shields.io/badge/Telegram-Join%20Group-26A5E4?style=flat-square&logo=telegram&logoColor=white" alt="Telegram Group" /></a>
  <img src="https://img.shields.io/badge/Android-5.1%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 5.1+" />
  <img src="https://img.shields.io/badge/Material%203-Expressive-6750A4?style=flat-square&logo=materialdesign&logoColor=white" alt="Material 3 Expressive" />
  <a href="#license"><img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square" alt="License" /></a>
</p>

<p>
  <a href="#screenshots">Screenshots</a> &bull;
  <a href="#features">Features</a> &bull;
  <a href="#building">Building</a> &bull;
  <a href="#acknowledgements">Acknowledgements</a> &bull;
  <a href="#license">License</a>
</p>

</div>

---

## Screenshots

| Home | Lyrics Sheet | Lyrics View | Lyrics Editor |
|:---:|:---:|:---:|:---:|
| <img src="screenshots/home.png" width="240" alt="Home" /> | <img src="screenshots/lyrics_sheet.png" width="240" alt="Lyrics Sheet" /> | <img src="screenshots/lyrics_view.png" width="240" alt="Lyrics View" /> | <img src="screenshots/editor.png" width="240" alt="Lyrics Editor" /> |

---

## Features

- **Multi-provider search & fallback** across Apple Music, lrc.red, Musixmatch, LRCLIB, Deezer, YouTube Music, NetEase, QQ Music, KuGou, and Genius.
- **Download & embed lyrics** as `.lrc`, Enhanced LRC, or `.ttml`, with batch download support for your local library.
- **Live Lyrics View** synced to your media player with syllable timing, background vocals, animated artwork background, and visual customization.
- **Syllable Lyrics Editor** to time lyrics word-by-word or character-by-character with live preview and export.
- **Translation & Romanization** using Google Translate, custom OpenAI-compatible endpoints, or offline romanization.
- **Material 3 Expressive** with Light, Dark, Dynamic Color, and Pure Black themes.

> [!NOTE]
> AI helped port the Apple Music Android Lyrics View and others.

---

## Building

Requires **JDK 21** and **Android SDK 36** (`minSdk = 22`).

```bash
# Debug build
./gradlew :app:assembleDebug

# Release build
./gradlew :app:assembleRelease
```

<details>
<summary><b>Release Signing (Optional)</b></summary>

Add these to `local.properties` or set them as environment variables:

```properties
KEYSTORE_BASE64=...
KEYSTORE_PASSWORD=...
KEY_ALIAS=...
ALIAS_PASSWORD=...
```

</details>

---

## Acknowledgements

- **[Jereee](https://t.me/Jerejbg)**: Former designer who designed the app UI from v0.1 to v1.4.
- **[Grimmjow](https://github.com/grimmthejow)**: Big thanks for helping with the UI design and letting me use some components from [XMusic](https://github.com/FoedusProgramme/XMusic).
- **[Lambada10](https://github.com/Lambada10)**: Inspiration to start this project, inspired by the [SongSync](https://github.com/Lambada10/SongSync) project.
- **[Kyant0](https://github.com/Kyant0)**: For the [TagLib](https://github.com/Kyant0/TagLib) library used to read audio metadata and embed lyrics into audio files.
- **[pxeemo](https://github.com/pxeemo/LySy)**: Thanks for [LySy](https://github.com/pxeemo/LySy), which inspired the Lyrics Editor.
- **[lrc.red](https://lrc.red)**: Lyrics API providing TTML lyrics, search, and fetching.
- **[Gemini Neon](https://gemini.google.com)**: Huge thanks to this AI model for helping port the Apple Music Android Lyrics View and other parts of the app.

---

## License

This project is licensed under the [GPL-3.0 License](LICENSE).
