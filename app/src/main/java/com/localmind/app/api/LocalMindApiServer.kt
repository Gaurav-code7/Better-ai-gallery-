package com.localmind.app.api

import android.util.Log
import com.localmind.app.engine.LlamaEngine
import com.localmind.app.engine.Turn
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.IOException

/**
 * Optional localhost-only HTTP API server exposing the loaded GGUF model.
 *
 * Security defaults:
 * - Off unless explicitly started by the user.
 * - Binds strictly to `127.0.0.1` so it is unreachable from the LAN.
 */
class LocalMindApiServer(
    private val engineProvider: () -> LlamaEngine?,
) {
    companion object {
        private const val TAG = "LocalMindAPI"
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8080
        private const val MAX_TOKENS_LIMIT = 4096
    }

    private var server: LocalMindHttpd? = null

    val isRunning: Boolean
        get() = server?.isAlive == true

    fun start(port: Int = DEFAULT_PORT): Boolean {
        if (isRunning) return true
        return try {
            val httpd = LocalMindHttpd(DEFAULT_HOST, port, engineProvider)
            httpd.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            server = httpd
            Log.i(TAG, "Local API started on http://$DEFAULT_HOST:$port")
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start API server: ${e.message}", e)
            server = null
            false
        }
    }

    fun stop() {
        server?.stop()
        server = null
    }

    private class LocalMindHttpd(
        host: String,
        port: Int,
        private val engineProvider: () -> LlamaEngine?,
    ) : NanoHTTPD(host, port) {

        override fun serve(session: IHTTPSession): Response {
            return try {
                when {
                    session.uri == "/api/v1/health" && session.method == Method.GET ->
                        jsonResponse(Response.Status.OK, JSONObject().put("status", "ok"))
                    session.uri == "/api/v1/chat" && session.method == Method.POST ->
                        handleChat(session)
                    else ->
                        jsonResponse(Response.Status.NOT_FOUND, JSONObject().put("error", "Not Found"))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Request error: ${e.message}", e)
                jsonResponse(
                    Response.Status.INTERNAL_ERROR,
                    JSONObject().put("error", e.message ?: "Internal server error"),
                )
            }
        }

        private fun handleChat(session: IHTTPSession): Response {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val rawBody = files["postData"].orEmpty()
            if (rawBody.isBlank()) {
                return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Empty body"))
            }

            val json = JSONObject(rawBody)
            val prompt = json.optString("prompt", "").trim()
            val maxTokens = json.optInt("max_tokens", 1024).coerceIn(1, MAX_TOKENS_LIMIT)
            if (prompt.isEmpty()) {
                return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Missing prompt"))
            }

            val engine = engineProvider()
            if (engine == null || !engine.isLoaded) {
                return jsonResponse(Response.Status.SERVICE_UNAVAILABLE, JSONObject().put("error", "Model not loaded"))
            }

            val formatted = engine.formatPrompt(listOf(Turn("user", prompt)))
            if (formatted.isBlank()) {
                return jsonResponse(Response.Status.BAD_REQUEST, JSONObject().put("error", "Failed to format prompt"))
            }

            val sb = StringBuilder()
            var tokenCount = 0
            runBlocking {
                engine.generate(formatted, maxTokens = maxTokens).collect { piece ->
                    sb.append(piece)
                    tokenCount++
                }
            }

            return jsonResponse(
                Response.Status.OK,
                JSONObject()
                    .put("response", sb.toString())
                    .put("tokens", tokenCount),
            )
        }

        private fun jsonResponse(status: Response.Status, payload: JSONObject): Response =
            newFixedLengthResponse(status, "application/json", payload.toString())
    }
}