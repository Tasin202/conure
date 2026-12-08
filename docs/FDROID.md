# Publishing on F-Droid

## Before you submit
- [ ] The repository is **public** and holds the source files (not only `project.zip`).
- [ ] The application ID is final. It cannot change after publication. F-Droid advises one based on a domain
      you control, for example `io.github.yourname.conure`.
- [ ] The latest GitHub Actions run is green (it also builds the release variant).
- [ ] You have tested the app on a real device.
- [ ] 2 to 6 real screenshots are in `fastlane/metadata/android/en-US/images/phoneScreenshots/`,
      named `1.png`, `2.png`, and so on.
- [ ] A release tagged `v1.0.0` exists: **Releases > Draft a new release > Choose a tag > `v1.0.0` > Publish**.

## Submit (on gitlab.com)
1. Create a GitLab account and fork <https://gitlab.com/fdroid/fdroiddata>.
2. In your fork, create a branch named after the application ID.
3. Add `metadata/<application id>.yml`, copied from `docs/fdroid-metadata.yml` with `USERNAME` replaced.
4. Open a merge request titled `New App: <application id>`.
5. Wait for the automated pipeline, fix what it reports, and answer reviewer questions.
   Tell them the code was written with AI assistance if asked or if the template asks.

Official guide: <https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/>

## Possible labels
Reviewers decide on Anti-Features. `NonFreeNet` could be applied because the default search engine is a
proprietary service.

## Later releases
Raise `versionCode` and `versionName` in `app/build.gradle.kts`, add
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, then publish a matching `v` tag.
