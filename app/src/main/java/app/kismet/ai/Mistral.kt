package app.kismet.ai

import app.kismet.data.AppJson
import app.kismet.data.Prefs
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** [message] is always fit to show to the user. */
class AiException(override val message: String, val code: Int = 0) : IOException(message)

class Mistral(private val prefs: Prefs) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    suspend fun checkKey(key: String) {
        send(Request.Builder().url("$BASE/models").header("Authorization", "Bearer ${key.trim()}").build())
    }

    suspend fun transcribe(audio: File): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", prefs.settings.value.voiceModel)
            .addFormDataPart("file", "speech.wav", audio.asRequestBody("audio/wav".toMediaType()))
            .build()
        return send(request("audio/transcriptions").post(body).build()).jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
    }

    /** One JSON answer that follows [schema]. */
    suspend fun ask(model: String, system: String, user: String, name: String, schema: JsonObject): String {
        fun body(strict: Boolean) = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", if (strict) system else "$system\n\nReply with one JSON object that follows this JSON schema:\n$schema")
                }
                addJsonObject { put("role", "user"); put("content", user) }
            }
            putJsonObject("response_format") {
                if (strict) {
                    put("type", "json_schema")
                    putJsonObject("json_schema") { put("name", name); put("strict", true); put("schema", schema) }
                } else put("type", "json_object")
            }
        }
        val response = try {
            chat(body(strict = true))
        } catch (e: AiException) {
            // Not every model takes a schema, and people can type in any model they like.
            if (e.code == 400 || e.code == 422) chat(body(strict = false)) else throw e
        }
        val content = response.jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")
        val text = when (content) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            // Reasoning models answer in chunks; only the text ones are the answer.
            is JsonArray -> content.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }.joinToString("")
            else -> ""
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end < start) throw AiException("Mistral sent an empty answer. Try again.")
        return text.substring(start, end + 1)
    }

    private suspend fun chat(body: JsonObject): JsonElement =
        send(request("chat/completions").post(body.toString().toRequestBody("application/json".toMediaType())).build())

    private fun request(path: String): Request.Builder {
        val key = prefs.apiKey ?: throw AiException("Add your Mistral API key in Settings first.")
        return Request.Builder().url("$BASE/$path").header("Authorization", "Bearer $key")
    }

    private suspend fun send(request: Request): JsonElement = try {
        runInterruptible(Dispatchers.IO) {
            http.newCall(request).execute().use { r ->
                val text = r.body.string()
                if (!r.isSuccessful) throw AiException(explain(r.code, text), r.code)
                AppJson.parseToJsonElement(text)
            }
        }
    } catch (e: AiException) {
        throw e
    } catch (e: IOException) {
        throw AiException("Can't reach Mistral. Check your connection.")
    } catch (e: IllegalArgumentException) {
        throw AiException("Mistral sent an answer kismet couldn't read. Try again.")
    }

    private fun explain(code: Int, body: String): String = when (code) {
        401 -> "Mistral rejected the API key. Check it in Settings."
        402, 403 -> "Your Mistral account can't use this model. Check your plan or pick another model."
        404 -> "That Mistral model doesn't exist. Check the model names in Settings."
        429 -> "Mistral's rate limit is reached. Wait a moment and try again."
        in 500..599 -> "Mistral is having trouble right now. Try again shortly."
        else -> "Mistral returned error $code. " + runCatching {
            AppJson.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty().take(140)
    }

    private companion object { const val BASE = "https://api.mistral.ai/v1" }
}

internal fun schemaObject(vararg fields: Pair<String, JsonElement>): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") { fields.forEach { (k, v) -> put(k, v) } }
    putJsonArray("required") { fields.forEach { add(it.first) } }
    put("additionalProperties", false)
}

internal fun type(name: String, about: String? = null, nullable: Boolean = false) = buildJsonObject {
    if (nullable) putJsonArray("anyOf") {
        addJsonObject { put("type", name) }
        addJsonObject { put("type", "null") }
    } else put("type", name)
    about?.let { put("description", it) }
}

internal fun choice(vararg values: String) = buildJsonObject {
    put("type", "string")
    putJsonArray("enum") { values.forEach { add(it) } }
}

internal fun listOfSchema(items: JsonElement) = buildJsonObject { put("type", "array"); put("items", items) }
