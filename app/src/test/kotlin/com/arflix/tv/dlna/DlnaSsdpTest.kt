package com.arflix.tv.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaSsdpTest {

    private val uuid = "11111111-2222-3333-4444-555555555555"

    @Test
    fun readsSearchTargetFromMsearch() {
        val request = "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
        assertEquals("urn:schemas-upnp-org:device:MediaServer:1", DlnaSsdp.mSearchTarget(request))
        assertNull(DlnaSsdp.mSearchTarget("NOTIFY * HTTP/1.1\r\n\r\n"))
    }

    @Test
    fun responseCarriesLocationStAndUsn() {
        val response = DlnaSsdp.buildResponse(
            "http://192.168.1.5:8096/description.xml",
            DlnaSsdp.USN_DEVICE,
            uuid,
        )
        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(response.contains("LOCATION: http://192.168.1.5:8096/description.xml"))
        assertTrue(response.contains("ST: urn:schemas-upnp-org:device:MediaServer:1"))
        assertTrue(response.contains("USN: uuid:$uuid"))
    }

    @Test
    fun notifyCarriesNtsAndTarget() {
        val notify = DlnaSsdp.buildNotify(
            "http://192.168.1.5:8096/description.xml",
            DlnaSsdp.USN_ROOT,
            uuid,
            "ssdp:byebye",
        )
        assertTrue(notify.startsWith("NOTIFY * HTTP/1.1"))
        assertTrue(notify.contains("NTS: ssdp:byebye"))
        assertTrue(notify.contains("NT: upnp:rootdevice"))
        assertTrue(notify.contains("USN: uuid:$uuid::upnp:rootdevice"))
    }

    @Test
    fun usnFormatsPerTarget() {
        assertEquals("uuid:$uuid", DlnaSsdp.usnFor(DlnaSsdp.USN_DEVICE, uuid))
        assertEquals("uuid:$uuid::upnp:rootdevice", DlnaSsdp.usnFor(DlnaSsdp.USN_ROOT, uuid))
        assertEquals("uuid:$uuid", DlnaSsdp.usnFor("uuid:$uuid", uuid))
    }

    @Test
    fun matchesOnlyRequestedTarget() {
        assertTrue(DlnaSsdp.matches(DlnaSsdp.USN_DEVICE, DlnaSsdp.USN_DEVICE, uuid))
        assertTrue(DlnaSsdp.matches(DlnaSsdp.USN_DEVICE, "ssdp:all", uuid))
        assertTrue(DlnaSsdp.matches(DlnaSsdp.USN_DEVICE, "uuid:$uuid", uuid))
        assertFalse(DlnaSsdp.matches(DlnaSsdp.USN_ROOT, DlnaSsdp.USN_DEVICE, uuid))
        assertFalse(DlnaSsdp.matches(DlnaSsdp.USN_DEVICE, "uuid:other", uuid))
    }
}
