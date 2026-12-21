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
