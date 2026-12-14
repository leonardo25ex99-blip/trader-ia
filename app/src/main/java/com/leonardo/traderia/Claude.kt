package com.leonardo.traderia

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Llamadas a la API de Claude (Anthropic). */
object Claude {
    const val DEFAULT_MODEL = "claude-sonnet-5-5"

    private val http = OkHttpClient.Builder().callTimeout(120, TimeUnit.SECONDS).build()

    fun call(prefs: Prefs, system: String, messages: JSONArray, tools: JSONArray? = null, maxTokens: Int = 1500): JSONObject {
        if (prefs.aiKey.isBlank()) throw Exception("Configura tu API key de Claude (Anthropic) en Ajustes")
        val body = JSONObject()
            .put("model", prefs.aiModel.ifBlank { DEFAULT_MODEL })
            .put("max_tokens", maxTokens)
            .put("system", system)
            .put("messages", messages)
        if (tools != null) body.put("tools", tools)
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", prefs.aiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val m = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrDefault(txt)
                throw Exception("IA (${r.code}): $m")
            }
            return JSONObject(txt)
        }
    }

    fun text(resp: JSONObject): String {
        val c = resp.optJSONArray("content") ?: return ""
        return (0 until c.length()).map { c.getJSONObject(it) }
            .filter { it.optString("type") == "text" }
            .joinToString("\n") { it.optString("text") }
    }
}
