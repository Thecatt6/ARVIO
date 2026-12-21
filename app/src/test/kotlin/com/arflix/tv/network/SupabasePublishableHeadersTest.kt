package com.arflix.tv.network

import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import org.junit.Assert.*
import org.junit.Test
import com.arflix.tv.util.supabaseAuthStoreName

class SupabasePublishableHeadersTest {
    private val key = "sb_publishable_example_for_test_only"

    @Test fun anonymousRequestsUseApiKeyNotBearer() {
        val headers = HeadersBuilder().apply { set(HttpHeaders.Authorization, "Bearer $key") }
        normalizeSupabasePublishableHeaders(headers, key)
        assertEquals(key, headers["apikey"])
        assertNull(headers[HttpHeaders.Authorization])
    }

    @Test fun authenticatedRequestsKeepTheirJwt() {
        val headers = HeadersBuilder().apply { set(HttpHeaders.Authorization, "Bearer header.payload.signature") }
        normalizeSupabasePublishableHeaders(headers, key)
        assertEquals(key, headers["apikey"])
        assertEquals("Bearer header.payload.signature", headers[HttpHeaders.Authorization])
    }

    @Test fun legacyHeadersRemainUnchanged() {
        val headers = HeadersBuilder().apply { set(HttpHeaders.Authorization, "Bearer legacy") }
        normalizeSupabasePublishableHeaders(headers, "legacy")
        assertNull(headers["apikey"])
        assertEquals("Bearer legacy", headers[HttpHeaders.Authorization])
    }

    @Test fun projectSessionsAreIsolatedAndKeyRotationKeepsThem() {
        val a = supabaseAuthStoreName(true, "https://a.supabase.co")
        assertEquals(a, supabaseAuthStoreName(true, "https://a.supabase.co/"))
        assertNotEquals(a, supabaseAuthStoreName(true, "https://b.supabase.co"))
        assertNotEquals(a, supabaseAuthStoreName(false, "https://a.supabase.co"))
    }
}
