package com.arflix.tv.dlna

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import kotlinx.coroutines.runBlocking
import java.net.URLEncoder
import java.util.Locale

/** A media resource the server can stream to a TV, after resolving an ARVIO source. */
data class ResolvedDlnaMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val durationMs: Long? = null,
    val filename: String? = null,
)

/**
 * Minimal UPnP MediaServer HTTP side: device description, ContentDirectory Browse, media
 * resources and poster art. Bound to all interfaces so TVs on the same Wi-Fi can reach it;
 * it only ever serves the app's own catalog and never exposes files outside it.
 */
class DlnaHttpServer(
    port: Int,
    private val catalog: DlnaCatalog,
    private val resolver: suspend (DlnaCatalogItem) -> ResolvedDlnaMedia?,
    private val lanIp: () -> String?,
    private val uuid: String,
    private val friendlyName: String,
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri.trim().ifEmpty { "/" }
        return try {
            when {
                session.method == NanoHTTPD.Method.GET && uri == "/" ->
                    text(Response.Status.OK, "text/html; charset=utf-8", indexPage())

                session.method == NanoHTTPD.Method.GET && uri == "/description.xml" ->
                    text(Response.Status.OK, "text/xml; charset=utf-8", descriptionXml())

                session.method == NanoHTTPD.Method.GET && uri == "/ContentDirectory/scpd.xml" ->
                    text(Response.Status.OK, "text/xml; charset=utf-8", CONTENT_DIRECTORY_SCPD)

                session.method == NanoHTTPD.Method.GET && uri == "/ConnectionManager/scpd.xml" ->
                    text(Response.Status.OK, "text/xml; charset=utf-8", CONNECTION_MANAGER_SCPD)

                session.method == NanoHTTPD.Method.POST && uri == "/ContentDirectory/control" ->
                    handleBrowse(session)

                session.method == NanoHTTPD.Method.POST && uri == "/ConnectionManager/control" ->
                    handleConnectionManager()

                (session.method == NanoHTTPD.Method.GET || session.method == NanoHTTPD.Method.HEAD) &&
                    uri.startsWith("/media/") ->
                    serveMedia(session, uri, session.method == NanoHTTPD.Method.HEAD)

                session.method == NanoHTTPD.Method.GET && uri.startsWith("/art/") ->
                    serveArt(uri)

                else -> text(Response.Status.NOT_FOUND, "text/plain", "Not found")
            }
        } catch (t: Throwable) {
            text(Response.Status.INTERNAL_ERROR, "text/plain", "Server error")
        }
    }

    // ── ContentDirectory ──

    private fun handleBrowse(session: IHTTPSession): Response {
        val body = StringBuilder()
        runCatching {
            val files = HashMap<String, String>()
            session.parseBody(files)
            body.append(files["postData"].orEmpty())
        }
        val request = body.toString()
        val flag = regexTag(request, "BrowseFlag") ?: "BrowseDirectChildren"
        val objectId = regexTag(request, "ObjectID") ?: DlnaCatalog.ROOT_ID
        val start = regexTag(request, "StartingIndex")?.toIntOrNull() ?: 0
        val requested = regexTag(request, "RequestedCount")?.toIntOrNull() ?: 0

        val didl: String
        val returned: Int
        val total: Int
        if (flag.equals("BrowseMetadata", true)) {
            val item = catalog.item(objectId)
            if (item == null) {
                didl = ""
                returned = 0
                total = 0
            } else {
                didl = didlItem(item)
                returned = 1
                total = 1
            }
        } else {
            val children = catalog.childrenOf(objectId)
            val slice = if (requested <= 0) children else children.drop(start).take(requested)
            didl = slice.joinToString("") { didlItem(it) }
            returned = slice.size
            total = children.size
        }
        val result = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<u:BrowseResponse xmlns:u=\"urn:schemas-upnp-org:service:ContentDirectory:1\">" +
            "<Result>" + escapeXml(didlLite(didl)) + "</Result>" +
            "<NumberReturned>$returned</NumberReturned>" +
            "<TotalMatches>$total</TotalMatches>" +
            "<UpdateID>${catalog.version()}</UpdateID>" +
            "</u:BrowseResponse>"
        return text(Response.Status.OK, "text/xml; charset=utf-8", result)
    }

    private fun didlLite(body: String): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" " +
            "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">$body</DIDL-Lite>"

    private fun didlItem(item: DlnaCatalogItem): String {
        val id = escapeXml(item.id)
        val parent = escapeXml(item.parentId)
        val title = escapeXml(item.title)
        val klass = if (item.isContainer) "object.container" else "object.item.videoItem"
        return if (item.isContainer) {
            "<container id=\"$id\" parentID=\"$parent\" restricted=\"1\" childCount=\"${item.childCount}\">" +
                "<dc:title>$title</dc:title>" +
                "<upnp:class>$klass</upnp:class>" +
                "</container>"
        } else {
            val duration = item.durationMs?.let { " duration=\"${formatDuration(it)}\"" } ?: ""
            val size = item.stream?.sizeBytes
            val sizeAttr = size?.let { " size=\"$it\"" } ?: ""
            "<item id=\"$id\" parentID=\"$parent\" restricted=\"1\">" +
                "<dc:title>$title</dc:title>" +
                "<upnp:class>$klass</upnp:class>" +
                "<res protocolInfo=\"http-get:*:${escapeXml(item.mimeType ?: "video/mp4")}:*\"" +
                "$sizeAttr$duration>${escapeXml(mediaUrl(item))}</res>" +
                "</item>"
        }
    }

    private fun mediaUrl(item: DlnaCatalogItem): String {
        val ip = lanIp() ?: "127.0.0.1"
        val name = item.title
            .replace(Regex("[^A-Za-z0-9._-]+"), ".")
            .replace(Regex("\\.{2,}"), ".")
            .trim('.')
            .take(80)
            .ifBlank { "media" }
        val id = runCatching { URLEncoder.encode(item.id, "UTF-8") }.getOrDefault(item.id)
        return "http://$ip:$listeningPort/media/$id/$name"
    }

    private fun serveMedia(session: IHTTPSession, uri: String, headOnly: Boolean): Response {
        val segments = uri.trim('/').split('/')
        if (segments.size < 2) return text(Response.Status.NOT_FOUND, "text/plain", "Not found")
        val id = segments[1]
        val item = catalog.item(id)
            ?: return text(Response.Status.NOT_FOUND, "text/plain", "Not found")
        val resolved: ResolvedDlnaMedia? = if (!item.streamUrl.isNullOrBlank()) {
            ResolvedDlnaMedia(item.streamUrl!!, item.headers, item.mimeType)
        } else {
            runBlocking { resolver(item) }
        }
        if (resolved == null || resolved.url.isBlank()) {
            return text(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Stream unavailable")
        }
        return MediaProxy.response(
            url = resolved.url,
            headers = resolved.headers,
            rangeHeader = header(session, "range"),
            mimeType = resolved.mimeType ?: item.mimeType ?: "video/mp4",
            headOnly = headOnly,
        )
    }

    private fun serveArt(uri: String): Response {
        val id = uri.removePrefix("/art/").substringBefore('/')
        val item = catalog.item(id)
            ?: return text(Response.Status.NOT_FOUND, "text/plain", "Not found")
        val poster = item.posterUrl
            ?: return text(Response.Status.NOT_FOUND, "text/plain", "Not found")
        return MediaProxy.response(poster, emptyMap(), null, "image/jpeg", false)
    }

    private fun handleConnectionManager(): Response {
        val result = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<u:GetProtocolInfoResponse xmlns:u=\"urn:schemas-upnp-org:service:ConnectionManager:1\">" +
            "<Source>http-get:*:video:*</Source>" +
            "<Sink>http-get:*:video:*</Sink>" +
            "</u:GetProtocolInfoResponse>"
        return text(Response.Status.OK, "text/xml; charset=utf-8", result)
    }

    // ── Description / SCPD ──

    private fun descriptionXml(): String {
        val name = escapeXml(friendlyName)
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">" +
            "<specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<device>" +
            "<deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>" +
            "<friendlyName>$name</friendlyName>" +
            "<manufacturer>ARVIO</manufacturer>" +
            "<modelName>ARVIO</modelName>" +
            "<UDN>uuid:$uuid</UDN>" +
            "<serviceList>" +
            "<service>" +
            "<serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>" +
            "<serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>" +
            "<SCPDURL>/ContentDirectory/scpd.xml</SCPDURL>" +
            "<controlURL>/ContentDirectory/control</controlURL>" +
            "<eventSubURL>/ContentDirectory/event</eventSubURL>" +
            "</service>" +
            "<service>" +
            "<serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>" +
            "<serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>" +
            "<SCPDURL>/ConnectionManager/scpd.xml</SCPDURL>" +
            "<controlURL>/ConnectionManager/control</controlURL>" +
            "<eventSubURL>/ConnectionManager/event</eventSubURL>" +
            "</service>" +
            "</serviceList>" +
            "</device>" +
            "</root>"
    }

    private fun indexPage(): String =
        "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>" +
            "${escapeXml(friendlyName)}</title></head><body><h1>${escapeXml(friendlyName)}</h1>" +
            "<p>ARVIO DLNA media server</p></body></html>"

    // ── helpers ──

    private fun header(session: IHTTPSession, name: String): String? =
        session.headers.entries
            .firstOrNull { it.key.equals(name, ignoreCase = true) }
            ?.value

    private fun regexTag(xml: String, tag: String): String? =
        Regex("<$tag>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.getOrNull(1)?.trim()

    private fun text(status: Response.Status, mime: String, content: String): Response =
        newFixedLengthResponse(status, mime, content)

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private companion object {
        val CONTENT_DIRECTORY_SCPD = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">" +
            "<specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<actionList>" +
            "<action><name>Browse</name><argumentList>" +
            "<argument><name>ObjectID</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_ObjectID</relatedStateVariable></argument>" +
            "<argument><name>BrowseFlag</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_BrowseFlag</relatedStateVariable></argument>" +
            "<argument><name>Filter</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Filter</relatedStateVariable></argument>" +
            "<argument><name>StartingIndex</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Index</relatedStateVariable></argument>" +
            "<argument><name>RequestedCount</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument>" +
            "<argument><name>SortCriteria</name><direction>in</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_SortCriteria</relatedStateVariable></argument>" +
            "<argument><name>Result</name><direction>out</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Result</relatedStateVariable></argument>" +
            "<argument><name>NumberReturned</name><direction>out</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument>" +
            "<argument><name>TotalMatches</name><direction>out</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_Count</relatedStateVariable></argument>" +
            "<argument><name>UpdateID</name><direction>out</direction>" +
            "<relatedStateVariable>A_ARG_TYPE_UpdateID</relatedStateVariable></argument>" +
            "</argumentList></action>" +
            "</actionList>" +
            "<serviceStateTable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_ObjectID</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_BrowseFlag</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_Filter</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_Index</name>" +
            "<dataType>ui4</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_Count</name>" +
            "<dataType>ui4</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_SortCriteria</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"no\"><name>A_ARG_TYPE_Result</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"yes\"><name>A_ARG_TYPE_UpdateID</name>" +
            "<dataType>ui4</dataType></stateVariable>" +
            "</serviceStateTable>" +
            "</scpd>"

        val CONNECTION_MANAGER_SCPD = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">" +
            "<specVersion><major>1</major><minor>0</minor></specVersion>" +
            "<actionList>" +
            "<action><name>GetProtocolInfo</name><argumentList>" +
            "<argument><name>Source</name><direction>out</direction>" +
            "<relatedStateVariable>SourceProtocolInfo</relatedStateVariable></argument>" +
            "<argument><name>Sink</name><direction>out</direction>" +
            "<relatedStateVariable>SinkProtocolInfo</relatedStateVariable></argument>" +
            "</argumentList></action>" +
            "</actionList>" +
            "<serviceStateTable>" +
            "<stateVariable sendEvents=\"yes\"><name>SourceProtocolInfo</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "<stateVariable sendEvents=\"yes\"><name>SinkProtocolInfo</name>" +
            "<dataType>string</dataType></stateVariable>" +
            "</serviceStateTable>" +
            "</scpd>"
    }
}
