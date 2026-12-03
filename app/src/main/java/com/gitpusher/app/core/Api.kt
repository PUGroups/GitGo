package com.gitpusher.app.core

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException

class HttpResult(val status: Int, val body: String, val headers: Map<String, String>)

/** The only thing the core needs from the platform. Header names in the result are lower-case. */
fun interface Transport {
    fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult
}

class ApiException(val status: Int, message: String) : Exception(message)

class Response(val status: Int, val json: JsonElement, val headers: Map<String, String>) {
    val ok get() = status in 200..299
    val obj: JsonObject get() = json.asJsonObject
    val message: String get() = (json as? JsonObject)?.get("message")?.asString ?: "HTTP $status"
}

// serializeNulls: GitHub deletes a file only when the tree entry carries "sha": null.
val gson = GsonBuilder().serializeNulls().disableHtmlEscaping().create()

class GitHubApi(private val transport: Transport, private val token: String, private val pause: (Long) -> Unit = Thread::sleep) {
    fun raw(method: String, path: String, body: Any? = null): Response {
        var tries = 0
        while (true) {
            val res = try {
                transport.send(
                    method, "https://api.github.com$path",
                    mapOf("Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28", "User-Agent" to "GitGoUp"),
                    body?.let { gson.toJson(it) },
                )
            } catch (e: IOException) {
                if (++tries < 4) { pause(800L * tries); continue }
                throw ApiException(0, "Network error: ${e.message}")
            }
            if (res.status >= 500 && ++tries < 4) { pause(900L * tries); continue }
            val retryAfter = res.headers["retry-after"]
            if ((res.status == 403 || res.status == 429) && ++tries < 4 && (retryAfter != null || res.headers["x-ratelimit-remaining"] == "0")) {
                pause(minOf(20L, retryAfter?.toLongOrNull() ?: 5L) * 1000); continue
            }
            val json = try { JsonParser.parseString(res.body) } catch (e: Exception) { JsonNull.INSTANCE }
            return Response(res.status, json, res.headers)
        }
    }

    /** A plain-text answer such as a job log. The redirect to the log host is followed without the token. */
    fun text(path: String): String {
        val res = transport.send(
            "GET", "https://api.github.com$path",
            mapOf("Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28", "User-Agent" to "GitGoUp"),
            null,
        )
        if (res.status !in 200..299) throw ApiException(res.status, "HTTP ${res.status}")
        return res.body
    }

    fun call(method: String, path: String, body: Any? = null): JsonElement {
        val r = raw(method, path, body)
        if (!r.ok) throw ApiException(r.status, r.message)
        return r.json
    }

    fun get(path: String): JsonObject = call("GET", path).asJsonObject
    fun post(path: String, body: Any): JsonObject = call("POST", path, body).asJsonObject
}
