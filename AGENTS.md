# quietbox-android

Read [README.md](README.md) first: it says how to build it.

## Releases

- Set `versionName` in `app/build.gradle.kts` to the numbers of the tag, as the app compares it with the newest one: `0.4.0` for `v0.4-testing`, and raise `versionCode`. Pushing the tag builds the release, and stops if the two differ.
- Then fill in the release notes, which start with empty headings. The website and the "new version" window in the apps read them once they have items in Turkish and English, in [this form](https://github.com/quietbox-dpi/quietbox-dpi.github.io/blob/main/AGENTS.md#release-notes): `- **Setup is faster:** any explanation`, with a bold title that makes sense alone. Nothing has to be changed on the website.
