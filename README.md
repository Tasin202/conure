<p align="center">
  <img src="branding/conure-app-icon.png" width="128" alt="Conure logo">
</p>

<h1 align="center">Conure</h1>
<p align="center"><b>Browse without limits.</b><br>A small, private-minded web browser for Android 8.0 and newer.</p>

## Features
- Native start page with search, shortcuts, bookmarks, recent sites and backgrounds
- Tabs, private tabs (separate WebView profile) and recently closed tabs
- **Conure Shield**: blocks ad, tracker and deceptive domains, with a per-page counter and per-site allow list
- Brave Search by default; Google, DuckDuckGo or your own search URL
- Bookmarks with folders, history, downloads, link and image menus
- Light and dark themes, HTTPS-only mode, cookie, JavaScript and permission controls
- No Conure ads, analytics or accounts

## Limitations
- Pages are rendered by Android System WebView. Keep it updated.
- Blocking is by domain only, so some ads remain, including many video ads.
- Private browsing is not anonymity: websites, your network and your search engine still see you.
- Not yet available: sync, download pause/resume buttons, `blob:`/`data:` downloads, find in page,
  tab thumbnails, extensions.

## Build
Needs JDK 17 and Android SDK 36.

```sh
./gradlew testDebugUnitTest assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions builds it on every push to `main`.

## Documentation
- [Privacy](PRIVACY.md)
- [Security](SECURITY.md)
- [Contributing](CONTRIBUTING.md)
- [Code of conduct](CODE_OF_CONDUCT.md)
- [Changelog](CHANGELOG.md)
- [Publishing on F-Droid](docs/FDROID.md)
- [Architecture and future sync design](docs/ARCHITECTURE.md)

## Credits
Filter lists are downloaded on the device, not bundled:
[EasyList and EasyPrivacy](https://easylist.to/) by the EasyList authors (GPL-3.0 or CC BY-SA 3.0), and
[uBlock filters: Badware risks](https://github.com/uBlockOrigin/uAssets) (GPL-3.0).
The wordmark is set in Inter Display (SIL Open Font License), converted to outlines.

This project's initial code and logo were created with AI assistance (Claude).

## License
Copyright (C) 2026 Conure contributors.

Conure is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
License as published by the Free Software Foundation, either version 3 of the License, or (at your option)
any later version. It comes with no warranty. See [LICENSE](LICENSE).
