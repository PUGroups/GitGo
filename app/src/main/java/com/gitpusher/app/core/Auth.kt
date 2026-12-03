package com.gitpusher.app.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URLEncoder

class DeviceCode(val deviceCode: String, val userCode: String, val url: String, val expiresIn: Int, val interval: Int)

sealed class Poll {
    class Success(val token: String) : Poll()
    class Wait(val interval: Int) : Poll()
    class Failed(val code: String) : Poll()
}

/** GitHub OAuth Device Flow. The user types email and password on github.com only; the app never sees them. */
class DeviceAuth(private val transport: Transport, private val clientId: String) {
    private fun form(url: String, fields: Map<String, String>): JsonObject {
        val body = fields.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val res = transport.send("POST", url, mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded", "User-Agent" to "GitGoUp"), body)
        return try { JsonParser.parseString(res.body).asJsonObject } catch (e: Exception) { throw IOException("GitHub HTTP ${res.status}") }
    }

    fun start(): DeviceCode {
        // "workflow" is required to push files under .github/workflows.
        val j = form("https://github.com/login/device/code", mapOf("client_id" to clientId, "scope" to "repo workflow delete_repo"))
        if (!j.has("device_code")) throw ApiException(0, j.get("error")?.asString ?: "Invalid client ID")
        return DeviceCode(j["device_code"].asString, j["user_code"].asString, j["verification_uri"].asString, j["expires_in"].asInt, j["interval"]?.asInt ?: 5)
    }

    fun poll(code: DeviceCode, interval: Int): Poll {
        val j = form(
            "https://github.com/login/oauth/access_token",
            mapOf("client_id" to clientId, "device_code" to code.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"),
        )
        j.get("access_token")?.let { return Poll.Success(it.asString) }
        return when (val error = j.get("error")?.asString ?: "unknown_error") {
            "authorization_pending" -> Poll.Wait(interval)
            "slow_down" -> Poll.Wait(j.get("interval")?.asInt ?: (interval + 5))
            else -> Poll.Failed(error)
        }
    }
}
