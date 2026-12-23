# Local plugins (sideload build)

Open Settings → Plugins → Add repository → Import local file. Select a JavaScript
provider (.js), or a ZIP containing a root manifest.json and JavaScript files.
The selected file is copied into app-private storage, so its original location
is no longer required. Providers are disabled on import; review and enable only
code you trust. No HTTP addon server is required.

Example manifest.json for a ZIP:

```json
{
  "name": "My local providers",
  "version": "1.0.0",
  "scrapers": [
    {
      "id": "test",
      "name": "Test",
      "version": "1.0.0",
      "filename": "provider.js",
      "supportedTypes": ["movie", "tv"]
    }
  ]
}
```

Scripts must implement the existing ARVIO JavaScript provider contract. This
is not a Node.js runtime and cannot directly execute a Stremio SDK server,
install npm packages, or execute CS3 DEX files. Port providers to ARVIO's
QuickJS API first.

Packages accept at most 5 MiB compressed and expanded content, 64 ZIP entries
and 32 providers. Imports are device-specific. Exact duplicate packages are
rejected; to install an updated file, import the new file and remove the old
repository manually. A device must have an Android document picker. The Play
build does not expose local importing.

## Porting Stremio-Lab providers

See [tools/local-provider](../tools/local-provider/README.md) for a ready-to-import
open-film demo and a generator for explicitly authorized HTTP stream APIs.

## Declarative addon settings

A JavaScript provider can declare its settings without executing code, on one
line within the first 20 lines of the script (local .js, ZIP or HTTP JS provider):

```js
// @arvio-settings [{"key":"language","label":"Language","type":"choice","options":["it","en"],"default":"it"},{"key":"enabled","label":"Enable example","type":"boolean","default":true}]
module.exports.getStreams = async function (id, type) {
    const language = SCRAPER_SETTINGS.language;
    // Return authorized streams using this setting.
    return [];
};
```

Open Settings → Plugins → Addon settings → Configure. Supported field types:
`text`, `password`, `boolean`, `integer`, `choice` (options array), and
`json` (a JSON object or array stored as a string, parse with JSON.parse).
Optional fields: `description`, `required`, `default`. The app merges typed
defaults with saved settings; older providers without a declaration continue
to run, but cannot display their own custom form. Passwords are masked in the
form, stored in the app's local preferences (not an encrypted credentials vault)
and not synchronized to the cloud. Never embed a password as a default.
No provider-defined Android UI or arbitrary JavaScript is evaluated for the form.

## Signed local package updates (opt-in)

New local JS or ZIP packages may declare a publisher and immutable update feed.
The original file is the trust anchor: only import a file whose publisher and
code you trust. Automatic updates start **off** for each repository. Open
Settings → Plugins → Signed addon updates to check/install manually or enable
a background check approximately every 24 hours when connected. Android may
defer background work. Packages without a declaration are not polled.

For standalone JS, place a one-line declaration among the first 24 lines:

```js
// @arvio-update {"id":"dev.example.provider","version":1,"feedUrl":"https://updates.example.org/release.json","publicKey":"P256_SPKI_DER_HEX"}
```

For ZIP, declare the same object as the root `update` field in manifest.json.
Use a strictly increasing positive integer version, the same ID, public key,
feed URL, package format and provider IDs in every release. The update feed and
package URL must be canonical public HTTPS, on the same origin, without
redirects, authentication, query strings or fragments. Older unsigned imports
are not silently converted to signed ones.

The feed is a JSON object with `id`, `version`, `format` (js/zip), `packageUrl`,
`sha256` (lowercase hex), and `signature` (lowercase DER ECDSA hex). Sign UTF-8
text joined with LF (no trailing LF): ARVIO-LOCAL-UPDATE-V1, ID, version,
format, package URL, SHA-256. Use SHA256withECDSA with a P-256 key. The app
verifies the signature before downloading the package, verifies SHA-256,
validates package metadata and stages code files before committing all
metadata together. Updates retain installed provider IDs, enable flags
(subject to manifest disable), and previously saved settings. A failed
verification retains the existing installation. This is signature checking,
not a sandbox for untrusted publisher code: signed releases can change what
the provider does, including how it uses its existing settings.

See [the publisher tool](../tools/local-provider/README.md#publish-signed-updates)
for generating keys and signed feeds. Never include private signing keys
in a repository or an addon.

## Local catalog, metadata and stream resources (experimental)

Import `tools/local-provider/demo-local-addon.js` and enable it under Plugins.
The Home catalog, search, native detail and stream requests use the same local
resource handler, with no HTTP listener. Restart the app or refresh Home if the
catalog has not appeared yet. The demo uses an openly licensed Blender film.

A local JS file (or JS entry in a ZIP) may declare a one-line `// @arvio-addon`
JSON manifest in the first 24 lines, as in the demo. This is separate from the
optional `@arvio-settings` and `@arvio-update` declarations. Supported media types
are `movie`, `series`; resources are `catalog`, `meta`, `stream`; catalog extras
are `search`, `skip`. Metadata requires explicit `idPrefixes`. The provider
exports `module.exports.handleResource = async ({ resource, type, id, extra }) => ...`.
Return `{metas:[...]}`, `{meta: {...}}` (or `null`) and `{streams:[...]}` for the
respective resources. These follow the existing Stremio response models in
`StreamApi.kt`. `extra` values are strings. Existing `getStreams` providers are
unchanged; resource-mode providers must use `handleResource` instead. Do not
return arbitrary URLs from untrusted sources or access content without permission.

This is not a Node.js emulator. Port filesystem, environment, Node networking,
buffer and server dependencies to injected settings and the native fetch bridge;
use strict public-only fetch for authorized HTTP endpoints. State is recreated for
each resource call. Virtual addon entries are derived from locally installed files,
not installed via remote URLs. Remove the package under Plugins; disabling a
provider under Addons removes it from the active addon list but keeps the local package; re-enable it under Plugins.
Resource-mode support is experimental until verified on Android. No website-specific
adapter is bundled. Catalog order may sync like other catalog preferences, but
local scripts must be installed independently on each device.

## GitHub release channel (ARVIO-Local fork)

The sideload build supports optional automatic updates for standalone unsigned
JS packages matching the public release
[Thecatt6/ARVIO-Local-Extensions](https://github.com/Thecatt6/ARVIO-Local-Extensions/releases/tag/extensions-latest).
Import the individual JS from that release using its exact original filename.
In Settings → Plugins → Local addon updates, select **Check & install** or turn
on **Automatic updates** for each installed package you trust. Enabling the
toggle verifies and binds the matching release asset before scheduling.
This does not install new providers automatically. ZIPs and signed publishers
do not use this channel.

The fixed release manifest is fetched natively over HTTPS, and only GitHub's
release CDN redirects are accepted. Each package is size and SHA-256 checked
before staging; the version can never decrease after initial binding. Identity,
enabled flags and saved scraper settings are retained. The feed is **not
ECDSA-signed**: opting in trusts the GitHub repository and its maintainers,
rather than an independent publisher key. On the first explicit check,
a matching filename/contract can replace an older imported script whose
original release version is not known. Avoid opting in for unrelated custom
scripts with the same name. Automatic checks run approximately every 24h on
unmetered network with sufficient battery. The repo must remain public;
no credentials are embedded in the APK.

## Publishing ARVIO APK updates manually

The sideload app checks the latest stable release of
https://github.com/Thecatt6/ARVIO (not the upstream repository). Android
still requires user confirmation to install a downloaded APK.

For each new version:
1. Increase `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build the sideload release APK, signed with the same key as the installed
   app, retaining the application ID. Do not upload a debug or Play APK.
3. On GitHub, create a release with a matching numeric tag (e.g. `v2.6.2`
   for `versionName = "2.6.2"`) and attach the signed APK. Prefer a universal
   APK, or explicit ABI names if supplying multiple builds.
4. Publish as a stable release and mark it Latest, then check from the app.
   No publishing workflow is required. If no release is published, a manual
   check reports that no release is available yet.

An APK with a different signature cannot update an existing installation.

### Browse and install from GitHub

Settings → Plugins → Add repository → **Browse GitHub extensions** lists
verified manifest entries (including examples separately). Install one JS at
a time without using the Android file picker. An already installed matching
package is marked Installed. If the selected release changes while the catalog
is open, refresh and select again. New installations stay disabled until you
enable them; automatic updates remain a separate opt-in. The app does not
install other assets or automatically execute newly downloaded code.

### Account extension library (personal Supabase)

In the GitHub extension catalog, select **Sync extension library** on each device
while signed in to the same personal Supabase account. It saves the identifiers
of installed catalog extensions and displays previously saved extensions with a
**Restore** action. Restoring downloads the current verified release asset, not
code from the database, and keeps the extension disabled until explicitly enabled.

This is an additive library backup (manual by default): uninstalling on one device never
uninstalls on another. An unlinked manually imported JS must match the current
release SHA-256 to be recognized; arbitrary local files and independently signed
packages are intentionally excluded. The library does not upload JS, per-addon settings, URLs, credentials,
or enable/auto-update decisions. Entries unavailable in the current
release are counted but cannot be restored.

It uses the existing authenticated `pull_account_sync_items` and
`push_account_sync_items` RPCs with scope `arvio_local_extension_library_v1`,
profile ID `account`, and one identifier per row. No SQL migration is necessary
if the personal bootstrap and verification scripts have already been applied.

Use **Check installed files** in the catalog to check standalone JavaScript
packages against the locally recorded package digest. Missing or damaged files
are reported without executing code. Archive packages and unknown digest formats
are not verified by this check. An integrity match does not establish that the
script is safe or that its streams work.


**Automatic library sync** is optional on each device and bound to the signed-in
account. When enabled, the application refreshes the library after login or local
installation changes (debounced by three seconds) and every 30 minutes while
its process remains active. Previously linked IDs are backed up without fetching
GitHub; an unlinked standalone import is recognized only by the verified catalog.
The last successful sync is shown in the catalog. Signing out clears consent.
Automatic sync refreshes the bookmark list, but does not install or activate code;
use Restore individually on the receiving device. These small authenticated RPC
requests do not require a separate server or schema migration.

### Portable settings backup

For catalog-linked standalone JS extensions, the settings editor can explicitly
back up and restore portable options. Authors must declare `"cloudBackup": true`
on individual boolean or choice fields. Example:

```js
// @arvio-settings [{"key":"showExtras","label":"Show extras","type":"boolean","default":false,"cloudBackup":true}]
```

Only declared boolean and enumerated choice values are accepted, even if an
author attempts to mark a password, arbitrary text, integer or JSON field.
Authors must never mark sensitive options as portable. Backup stores the current
draft of those options for the signed-in account; restore fills the draft only
and requires Save to apply. Unknown values and incompatible schema choices are
ignored. Existing extensions without this declaration are unchanged. This
manual feature uses a separate scope `arvio_local_extension_settings_v1` and is
never part of the automatic library upload. The app's stream-grouping preference
also participates in the existing account preference sync.

### Local session statistics

The catalog shows aggregate requests, requests with results, empty/error
responses and average elapsed time for installed local JavaScript extensions
as they are normally used. An empty response can simply mean no matching result;
large or unknown payload shapes are counted as requests without classifying
their content. The statistics do not test playback, rank providers, or initiate
network requests. They are bounded, held only in memory and reset on sign-out,
plugin reset or the catalog's Reset session statistics action. No titles,
media identifiers, URLs or response contents are retained or sent to Supabase.

## Torrent streams (sideload, external TorrServer)

Sideload builds can play torrent results returned by `getStreams` (or
`// @arvio-addon` `stream` handlers) through TorrServer when
**Settings → Playback → P2P torrents** is enabled (off by default). When that
switch is off, torrent streams from plugins are hidden and no TorrServer
request is sent.

Each torrent item may return either an `infoHash` without `url`, a `magnet:`
URI, a bare btih hash, or a direct `.torrent` URL:

```js
return [
    {
        title: "Example Movie 2160p",
        infoHash: "0123456789abcdef0123456789abcdef01234567",
        fileIdx: 0,
        sources: ["tracker:udp://tracker.opentrackr.org:1337/announce"],
        quality: "4K",
        size: "12.4 GB",
        language: "it",
        seeders: 42,
        peers: 7,
        filename: "Example.Movie.2160p.mkv",
        description: "Multi audio"
    }
];
```

Optional torrent fields: `fileIdx` (or `fileIndex`, 0-based index for multi-file
packs), `sources` or `trackers` (HTTP(S)/UDP tracker URLs, with or without the
`tracker:` prefix), `filename` (or `behaviorHints.filename`), `seeders`,
`peers`, and `description`. Missing trackers from `sources`/`trackers` are
appended to `magnet:` links before forwarding them to TorrServer (the configured
URL, or `http://127.0.0.1:8090` / `http://localhost:8090` on the device). When
switching streams or closing the player, the app sends a best-effort
`{"action":"drop","hash":"..."}` request to TorrServer so its active cache and
peer session are released without deleting saved entries from a shared server.
