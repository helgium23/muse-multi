package id.musemulti.app.session

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Texts
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.security.MessageDigest

data class PermissionPayload(
    val id: String,
    val action: String,
    val summary: String?,
    val recipient: String?,
    val subject: String?,
    val bodyPreview: String?,
    val requestedAt: Long,
)

data class PreviewPayload(
    val text: String,
    val at: Long,
)

data class ActivitySnapshot(
    val schema: Int = SCHEMA,
    val loggedIn: Boolean,
    val tokens: Int?,
    val unread: Int,
    val permission: PermissionPayload?,
    val preview: PreviewPayload?,
) {
    companion object {
        const val SCHEMA = 1
    }
}

/**
 * Parses the JSON payload returned by the versioned extraction script ([MuseScripts]).
 * Strict on schema, tolerant on missing/unknown fields; never throws.
 */
object ActivityPayloadParser {
    const val MAX_BYTES = 32 * 1024
    private const val MAX_DEPTH = 8
    private const val FUTURE_SKEW_MS = 5 * 60 * 1000L
    private val SAFE_ID = Regex("^[A-Za-z0-9._:-]{1,64}$")
    private val INT_RE = Regex("^-?\\d+$")

    private fun rejected(detail: String): AppResult<ActivitySnapshot> =
        fail(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, false, detail))

    fun parse(jsonRaw: String?, now: Long, accountId: String = ""): AppResult<ActivitySnapshot> {
        if (jsonRaw.isNullOrBlank()) return rejected("empty")
        val bytes = jsonRaw.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BYTES) return rejected("too_large")
        if (exceedsDepth(jsonRaw, MAX_DEPTH)) return rejected("too_deep")
        val root: JsonElement = try {
            Json.parseToJsonElement(jsonRaw)
        } catch (e: Exception) {
            return rejected("json")
        }
        if (root !is JsonObject) return rejected("not_object")
        val schema = intStrict(root["schema"])
        if (schema != ActivitySnapshot.SCHEMA) return rejected("schema")

        val loggedIn = (root["loggedIn"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false

        val tokensRaw = intStrict(root["tokens"])
        val tokens = tokensRaw?.takeIf { it in 0..1_000_000_000 }
        val unread = (intStrict(root["unread"]) ?: 0).coerceIn(0, 9999)

        var permission: PermissionPayload? = null
        if (loggedIn) {
            val pObj = root["permission"] as? JsonObject
            if (pObj != null) {
                val action = cleanString(pObj["action"], 80)
                if (!action.isNullOrEmpty()) {
                    val summary = cleanString(pObj["summary"], 80)?.ifEmpty { null } ?: action
                    val recipient = cleanString(pObj["recipient"], 120)?.ifEmpty { null }
                    val subject = cleanString(pObj["subject"], 160)?.ifEmpty { null }
                    val bodyPreview = cleanString(pObj["bodyPreview"], 200)?.ifEmpty { null }
                    val rawId = cleanString(pObj["id"], 64)
                    val id = if (rawId != null && SAFE_ID.matches(rawId)) rawId else hashId(accountId, action, recipient, subject)
                    val requestedAt = epochOrNow(pObj["requestedAt"], now)
                    permission = PermissionPayload(id, action, summary, recipient, subject, bodyPreview, requestedAt)
                }
            }
        }

        var preview: PreviewPayload? = null
        val previewObj = root["preview"] as? JsonObject
        if (previewObj != null) {
            val text = cleanString(previewObj["text"], 160)
            if (!text.isNullOrEmpty()) {
                preview = PreviewPayload(text, epochOrNow(previewObj["at"], now))
            }
        }

        return AppResult.Success(
            ActivitySnapshot(
                schema = ActivitySnapshot.SCHEMA,
                loggedIn = loggedIn,
                tokens = tokens,
                unread = unread,
                permission = permission,
                preview = preview,
            ),
        )
    }

    private fun cleanString(el: JsonElement?, max: Int): String? {
        val prim = el as? JsonPrimitive ?: return null
        if (prim is JsonNull || !prim.isString) return null
        return Texts.cleanText(prim.content, max)
    }

    private fun intStrict(el: JsonElement?): Int? {
        val prim = el as? JsonPrimitive ?: return null
        if (prim is JsonNull || prim.isString) return null
        val content = prim.content
        if (!INT_RE.matches(content)) return null
        return content.toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
    }

    private fun epochOrNow(el: JsonElement?, now: Long): Long {
        val prim = el as? JsonPrimitive ?: return now
        if (prim is JsonNull || prim.isString) return now
        val content = prim.content
        if (!INT_RE.matches(content)) return now
        val v = content.toLongOrNull() ?: return now
        if (v <= 0L) return now
        if (v > now + FUTURE_SKEW_MS) return now
        return v
    }

    fun hashId(accountId: String, action: String, recipient: String?, subject: String?): String {
        val material = "$accountId|$action|${recipient.orEmpty()}|${subject.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return "perm-" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun exceedsDepth(s: String, maxDepth: Int): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (c in s) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{', '[' -> {
                    depth++
                    if (depth > maxDepth) return true
                }
                '}', ']' -> depth--
            }
        }
        return false
    }
}
