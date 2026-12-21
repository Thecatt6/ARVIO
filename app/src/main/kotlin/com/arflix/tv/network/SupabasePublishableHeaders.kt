package com.arflix.tv.network

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders

/**
 * Supabase Kotlin 2.x can put the public API key in both headers for anonymous
 * requests. New publishable keys are opaque and are not user JWTs.
 * Preserve authenticated session JWTs, including asymmetric JWTs.
 */
internal fun normalizeSupabasePublishableHeaders(headers: HeadersBuilder, key: String) {
    if (!key.startsWith("sb_publishable_")) return
    headers.set("apikey", key)
    if (headers.getAll(HttpHeaders.Authorization) == listOf("Bearer $key")) {
        headers.remove(HttpHeaders.Authorization)
    }
}

internal fun publishableSupabaseHeaders(key: String) =
    createClientPlugin("SupabasePublishableHeaders") {
        onRequest { request, _ ->
            normalizeSupabasePublishableHeaders(request.headers, key)
        }
    }
