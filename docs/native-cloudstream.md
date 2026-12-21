# Native CloudStream extensions (experimental)

The Android sideload flavor includes the CloudStream 4.7.0 library and runs DEX
extensions locally in its existing plugin runtime. The Play flavor and web app
do not execute CS3 code.

## Usage

1. Build or install the sideload APK, not the Play version.
2. Open Settings → Plugins & Extensions, then Add Repository.
3. Enter a trusted CloudStream repository manifest (`repo.json`, `plugins.json`, or supported repository shortcode).
4. Enable only the extensions you trust. New CS3 extensions are disabled by default.
5. On a TMDB movie or series, open the sources list. Plugin results appear alongside existing sources as they finish.
6. Use Refresh on a repository to update extensions and Test on an enabled extension for a diagnostic result.

This is not a security sandbox: third-party DEX code runs with the application's
permissions. A failed download leaves a previously working archive in place.
Disabling an extension stops new direct executions; code already executing cannot
always be interrupted by a cooperative coroutine timeout. Restart the app after
disabling or updating a plugin if it has registered persistent callbacks.

## Scope of this initial change

- Native source resolution for TMDB-backed movies and series, using the existing
  Details and Player plugin orchestration.
- Repository lists, relative URLs, installation, refresh, explicit activation,
  multiple MainAPI providers, and stream headers / HTTP subtitle URLs.
- No native provider home catalogs, custom settings activities, DRM, or web bridge
  yet. Extensions requiring newer CloudStream ABI or Android activity-specific
  APIs may not work. Subtitle-specific HTTP headers are not supported yet.
- Only use sources you are authorized to access.

## Verification

Run `./gradlew :app:testSideloadDebugUnitTest :app:compilePlayDebugKotlin`.
On a dedicated Android device or emulator, test with a trusted extension that
returns a known authorized media URL. Verify new extensions are disabled,
enable and test it, verify both native and Stremio sources in Details and Player,
play an HLS or MP4 sample with subtitles, refresh, and remove the repository.
Check that a failed refresh does not destroy the last working extension.
