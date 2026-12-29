package id.musemulti.app.session

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Token balance read from Muse's own subscription server action (`fetchSubscriptionAction`).
 *
 * Live payload (verified 2026-12-29, account `hatch_free`):
 * ```
 * {"success":true,"subscription":{
 *   "tier":{"tierId":"hatch_free","name":"Muse Free","isPaid":false,...},
 *   "usage":{"state":"METERED","percentUsed":29,"resetsAt":1798707038,"quotaStatus":"SUFFICIENT"},
 *   "topupBalance":159718222,"topupTotal":160000000,
 *   "topupRowLabel":"Additional tokens","topupRowValueLabel":"0% used (3.9B tokens left)", ...}}
 * ```
 * Muse's own bundle converts the top-up meter with `tokens = 25 * units` (module 967094:
 * `b(a){return 25*a}`), so `160000000 units` = `4,000,000,000` tokens and the label
 * "3.9B tokens left" is the compact rendering of `25 * 159718222 = 3,992,955,550`.
 *
 * The weekly plan meter only exposes `percentUsed` (no token amount), so the chip shows the
 * top-up pool in tokens. When the account has no top-up pool (`topupTotal == 0`) the token count
 * is unknown (`null`) and the chip stays hidden.
 */
data class UsageSnapshot(
    val tokensLeft: Long?,
    val tokensTotal: Long?,
) {
    companion object {
        const val SCHEMA = 1
        const val UNITS_TO_TOKENS = 25L
    }
}

/** State returned by one poll of the in-page usage slot (`window.__museMultiUsage`). */
sealed interface UsageRead {
    data object Pending : UsageRead
    data class Success(val snapshot: UsageSnapshot) : UsageRead
    data class Failure(val code: String, val actionRejected: Boolean = false) : UsageRead
}

/** State returned by one poll of the action-id discovery slot. */
sealed interface DiscoveryRead {
    data object Pending : DiscoveryRead
    data class Found(val actionId: String) : DiscoveryRead
    data class NotFound(val code: String) : DiscoveryRead
}

object UsagePayloadParser {
    private val UNSIGNED_RE = Regex("^\\d+$")
    private val CODE_RE = Regex("^[a-z0-9_]{1,40}$")
    private const val MAX_UNITS = 1_000_000_000_000L
    private const val MAX_TEXT = 200

    private fun rejected(detail: String): AppResult<UsageSnapshot> =
        fail(AppError.UpdateRejected(UpdateErrorCode.VALIDATION, false, detail))

    /**
     * Parses the JSON string produced by `UsageScripts.readScript` (the unwrapped result of
     * `evaluateJavascript`). Never throws.
     */
    fun parseState(raw: String?, now: Long): UsageRead {
        val root = parseObject(raw) ?: return UsageRead.Failure("bad_payload")
        val schema = longStrict(root["schema"])
        if (schema != UsageSnapshot.SCHEMA.toLong()) return UsageRead.Failure("bad_schema")
        if (boolStrict(root["pending"]) == true) return UsageRead.Pending
        val ok = boolStrict(root["ok"]) ?: return UsageRead.Failure("bad_payload")
        if (!ok) {
            val code = codeOf(root["error"])
            return UsageRead.Failure(
                code = code,
                actionRejected = code == "action_not_found" || code == "http_404",
            )
        }
        val sub = root["subscription"] as? JsonObject ?: return UsageRead.Failure("bad_subscription")
        return when (val parsed = parseSubscription(sub)) {
            is AppResult.Success -> UsageRead.Success(parsed.value)
            is AppResult.Failure -> UsageRead.Failure("bad_subscription")
        }
    }

    /** Parses the subscription object itself (exposed for unit tests with captured payloads). */
    fun parseSubscription(sub: JsonObject): AppResult<UsageSnapshot> {
        val totalUnits = longStrict(sub["topupTotal"]) ?: return rejected("topup_total")
        val balanceUnits = longStrict(sub["topupBalance"]) ?: return rejected("topup_balance")
        if (totalUnits !in 0L..MAX_UNITS || balanceUnits !in 0L..MAX_UNITS) return rejected("topup_range")
        if (totalUnits == 0L) {
            return AppResult.Success(UsageSnapshot(tokensLeft = null, tokensTotal = null))
        }
        val balance = balanceUnits.coerceAtMost(totalUnits)
        return AppResult.Success(
            UsageSnapshot(
                tokensLeft = balance * UsageSnapshot.UNITS_TO_TOKENS,
                tokensTotal = totalUnits * UsageSnapshot.UNITS_TO_TOKENS,
            ),
        )
    }

    fun parseDiscovery(raw: String?): DiscoveryRead {
        val root = parseObject(raw) ?: return DiscoveryRead.NotFound("bad_payload")
        val schema = longStrict(root["schema"])
        if (schema != UsageSnapshot.SCHEMA.toLong()) return DiscoveryRead.NotFound("bad_schema")
        if (boolStrict(root["pending"]) == true) return DiscoveryRead.Pending
        val ok = boolStrict(root["ok"]) ?: return DiscoveryRead.NotFound("bad_payload")
        if (!ok) return DiscoveryRead.NotFound(codeOf(root["error"]))
        val id = (root["actionId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (id == null || !UsageScripts.isValidActionId(id)) return DiscoveryRead.NotFound("bad_action_id")
        return DiscoveryRead.Found(id)
    }

    private fun parseObject(raw: String?): JsonObject? {
        if (raw.isNullOrBlank() || raw.length > 64 * 1024) return null
        return try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (e: Exception) {
            null
        }
    }

    private fun codeOf(el: JsonElement?): String {
        val prim = el as? JsonPrimitive ?: return "unknown"
        if (prim is JsonNull || !prim.isString) return "unknown"
        val cleaned = prim.content.trim().lowercase()
        return if (CODE_RE.matches(cleaned)) cleaned else "unknown"
    }

    private fun boolStrict(el: JsonElement?): Boolean? {
        val prim = el as? JsonPrimitive ?: return null
        if (prim is JsonNull || prim.isString) return null
        return prim.booleanOrNull
    }

    private fun longStrict(el: JsonElement?): Long? {
        val prim = el as? JsonPrimitive ?: return null
        if (prim is JsonNull || prim.isString) return null
        val content = prim.content
        if (!UNSIGNED_RE.matches(content)) return null
        return content.toLongOrNull()
    }
}
