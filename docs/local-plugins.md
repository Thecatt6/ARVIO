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
