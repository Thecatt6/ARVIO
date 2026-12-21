package com.arflix.tv.data.api

import com.google.gson.Gson
import retrofit2.http.POST
import retrofit2.http.GET
import org.junit.Assert.*
import org.junit.Test

class TraktOAuthContractTest {
    private val gson = Gson()

    @Test fun oauthUsesAuthHostButProfileUsesDataHost() {
        val methods = TraktApi::class.java.methods.associateBy { it.name }
        assertEquals("https://auth.trakt.tv/oauth/device/code", methods.getValue("getDeviceCode").getAnnotation(POST::class.java).value)
        assertEquals("https://auth.trakt.tv/oauth/device/token", methods.getValue("pollToken").getAnnotation(POST::class.java).value)
        assertEquals("https://auth.trakt.tv/oauth/token", methods.getValue("refreshToken").getAnnotation(POST::class.java).value)
        assertEquals("users/me", methods.getValue("getMe").getAnnotation(GET::class.java).value)
    }

    @Test fun nativeRequestsDoNotSerializeClientSecrets() {
        val code = gson.toJsonTree(DeviceCodeRequest("test-id")).asJsonObject
        assertEquals(setOf("client_id"), code.keySet())
        val poll = gson.toJsonTree(TokenPollRequest("test-code", "test-id")).asJsonObject
        assertEquals(setOf("code", "client_id"), poll.keySet())
        assertEquals("test-code", poll.get("code").asString)
        val refresh = gson.toJsonTree(RefreshTokenRequest("test-refresh", "test-id")).asJsonObject
        assertEquals(setOf("refresh_token", "client_id", "grant_type"), refresh.keySet())
        assertEquals("refresh_token", refresh.get("grant_type").asString)
    }
}
