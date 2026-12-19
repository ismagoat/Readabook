package app.readabook.online

import app.readabook.data.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ChatMessage(val role: String, val content: String)

class AiLimitException(val seconds: Int) : Exception()
class AiKeyException : Exception()

object AiClient {
    private data class Endpoint(val url: String, val model: String)

    private fun endpoint(provider: AiProvider) = when (provider) {
        AiProvider.FREE -> Endpoint("https://text.pollinations.ai/openai", "openai-fast")
        AiProvider.OPENROUTER -> Endpoint("https://openrouter.ai/api/v1/chat/completions", "openrouter/free")
        AiProvider.DEEPSEEK -> Endpoint("https://api.deepseek.com/chat/completions", "deepseek-v4-flash")
    }

    val providerNames = mapOf(
        AiProvider.FREE to "Gratuit, sans compte (Pollinations)",
        AiProvider.OPENROUTER to "OpenRouter (ta clé)",
        AiProvider.DEEPSEEK to "DeepSeek (ta clé)",
    )

    /**
     * Le service sans compte limite le nombre de réponses : plutôt que d'afficher une erreur,
     * on attend le délai qu'il indique et on réessaie tout seul.
     */
    suspend fun ask(
        messages: List<ChatMessage>,
        provider: AiProvider,
        key: String,
        onWaiting: (seconds: Int) -> Unit,
    ): String {
        repeat(3) {
            try {
                return askOnce(messages, provider, key)
            } catch (limit: AiLimitException) {
                for (left in limit.seconds downTo 1) {
                    onWaiting(left)
                    delay(1000)
                }
                onWaiting(0)
            }
        }
        return askOnce(messages, provider, key)
    }

    private suspend fun askOnce(messages: List<ChatMessage>, provider: AiProvider, key: String): String = withContext(Dispatchers.IO) {
        val endpoint = endpoint(provider)
        val payload = JSONObject().put("model", endpoint.model).put("messages", JSONArray().apply {
            messages.forEach { put(JSONObject().put("role", it.role).put("content", it.content)) }
        })
        val response = request(endpoint.url, payload.toString(), "application/json", key.ifBlank { null })
        when {
            response.code == 401 || response.code == 403 -> throw AiKeyException()
            response.code == 402 || response.code == 429 -> {
                val wait = Regex("""[Rr]etry after (\d+)""").find(response.body)?.groupValues?.get(1)?.toIntOrNull()
                throw AiLimitException((wait ?: 45) + 1)
            }
            response.code !in 200..299 -> throw IllegalStateException("HTTP ${response.code}")
        }
        JSONObject(response.body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
    }
}

private data class HttpResponse(val code: Int, val body: String)

private fun request(url: String, body: String, type: String, bearer: String?): HttpResponse {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 90_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "$type; charset=utf-8")
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        return HttpResponse(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
    } finally {
        c.disconnect()
    }
}
