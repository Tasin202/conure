# Contributing to Conure

Thanks for helping. Bug reports, fixes, translations and documentation are all welcome.

## Report a bug
Open an issue with your Android version, Android System WebView version, phone model, the Conure version,
and the steps to reproduce. Remove private addresses from screenshots.
For security problems, follow [SECURITY.md](SECURITY.md) instead.

## Suggest a feature
Open an issue first, so the idea can be discussed before you write code.

## Send a change
1. Fork the repository and create a branch.
2. Make one focused change.
3. Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`.
4. Try it on a device or emulator.
5. Open a pull request that says what changed and how you tested it.

## Ground rules
- Kotlin, native Android views, four-space indentation.
- Keep it small. A new dependency needs a clear reason and must be free software.
- No analytics, telemetry, ads or proprietary SDKs.
- No new network connection without the user's consent.
- Never bypass certificate errors or add JavaScript bridges.
- Add tests for URL handling and filter rules when you change them.

By contributing you agree that your work is licensed under GPL-3.0-or-later.
