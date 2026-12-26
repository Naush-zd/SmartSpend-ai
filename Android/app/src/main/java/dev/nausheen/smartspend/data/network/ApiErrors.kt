package dev.nausheen.smartspend.data.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException

/** The backend's FastAPI `detail` message if there is one ("Amounts add up to
 *  ₹90.00, not ₹100.00"), instead of Retrofit's bare "HTTP 400". */
fun Throwable.userMessage(fallback: String = "Something went wrong"): String {
    if (this is HttpException) {
        val body = runCatching { response()?.errorBody()?.string() }.getOrNull()
        val detail = body?.let {
            runCatching {
                when (val d = (Json.parseToJsonElement(it) as? JsonObject)?.get("detail")) {
                    is JsonPrimitive -> d.contentOrNull
                    // FastAPI validation errors: [{"msg": "Value error, ..."}]
                    is JsonArray -> (d.firstOrNull() as? JsonObject)?.get("msg")?.jsonPrimitive?.contentOrNull
                        ?.removePrefix("Value error, ")
                    else -> null
                }
            }.getOrNull()
        }
        return detail ?: when (code()) {
            401, 403 -> "Your session has expired. Please sign out and log in again."
            404 -> "We couldn't find that. It may have been removed."
            in 500..599 -> "The server ran into a problem. Please try again in a moment."
            else -> "Request failed (HTTP ${code()})"
        }
    }
    if (this is java.io.IOException) return "Can't reach the server. Check your connection and try again."
    return message ?: fallback
}
