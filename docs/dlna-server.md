# DLNA media server and casting

ARVIO can act as a **DLNA/UPnP MediaServer** on the local network and as a **cast source**
for Chromecast and DLNA renderers. Both live in the `main` source set, so every flavor has
them; the switch is per device and OFF by default.

## Settings → Playback → DLNA media server

Turning the switch on starts:

- an HTTP server on the phone (default port **8096**, tried 8096–8098 if busy), serving
  `description.xml`, a ContentDirectory `Browse` action, media resources and poster art;
- an SSDP advertiser on `239.255.255.250:1900` (`NOTIFY ssdp:alive` on start,
  `ssdp:byebye` on stop, replies to `M-SEARCH` for `ssdp:all`, `upnp:rootdevice`,
  `MediaServer:1`, `ContentDirectory:1` and the device UUID).

The server binds to all interfaces and only serves the app's own catalog. It never exposes
arbitrary files. When the switch is off nothing is advertised and no server is started.

### What the TV sees

The catalog is filled by the player from the current title:

- a container named after the title, holding its resolved streams;
- an **In riproduzione** container holding the stream actually playing.

Selecting an item resolves it through the same path as playback (`StreamRepository`
resolution, including debrid/TorrServer), so the TV gets the same URL and headers the
phone would use. Loopback URLs (TorrServer on `127.0.0.1:8090`) are rewritten to the phone's
LAN address so the TV can reach them.

### Casting media to a TV

The cast button in the player now works for every source the player can play:

- plain remote URLs are handed to the TV as before;
- sources that need request headers (Authorization, Referer, …) are served by the phone's
  local HTTP server and the TV receives that URL;
- loopback TorrServer URLs are rewritten to the phone's LAN address.

The cast chooser already lists Google Cast devices (MediaRouter) and DLNA renderers (SSDP)
together.

## Scope and limitations

- The server runs in the app process: keep ARVIO open while browsing from the TV. A
  foreground service that keeps it alive in the background is a possible follow-up.
- The catalog reflects the title currently loaded in the player, not the whole library.
- No new permissions are needed: `INTERNET`, `ACCESS_WIFI_STATE`,
  `CHANGE_WIFI_MULTICAST_STATE` and `WAKE_LOCK` are already declared.

## Tests

`app/src/test/kotlin/com/arflix/tv/dlna/` covers the catalog, the title→catalog mapping,
SSDP message formatting and the HTTP server (description, `Browse` SOAP, media proxying).
