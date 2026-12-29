package id.musemulti.app.notifications

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** One chat history row or subscribe event, reduced to the fields notification logic needs. */
data class ChatEventRow(
    val seq: Long,
    val eventName: String,
    val messageId: String?,
    val role: String?,
    val status: String?,
    val commentary: Boolean,
    val timestampMs: Long,
    val text: String? = null,
) {
    /** Stable dedupe key: message id when present, otherwise the event position. */
    fun eventKey(): String = messageId?.takeIf { it.isNotBlank() } ?: "seq:$seq:$eventName"

    fun isAssistantMessage(): Boolean = eventName == EVENT_ASSISTANT && role != "user"

    /** Streaming assistant draft: assistant event without a terminal-ish status. */
    fun isDraft(): Boolean = isAssistantMessage() && !commentary && status.isNullOrBlank()

    /** Completed, user-visible assistant message that warrants a device notification. */
    fun isNotifiableAssistant(): Boolean = isAssistantMessage() && !commentary && isCompletedStatus(status)

    companion object {
        const val EVENT_ASSISTANT = "message.assistant"
        const val EVENT_USER = "message.user"

        private val COMPLETED = setOf("completed", "complete", "done", "finished", "succeeded", "success")
        private val FAILED = setOf("failed", "error", "errored", "cancelled", "canceled", "interrupted", "aborted")

        fun isCompletedStatus(status: String?): Boolean =
            status?.trim()?.lowercase() in COMPLETED

        fun isFailedStatus(status: String?): Boolean =
            status?.trim()?.lowercase() in FAILED

        fun isTerminalStatus(status: String?): Boolean = isCompletedStatus(status) || isFailedStatus(status)
    }
}

data class HistoryPage(
    val events: List<ChatEventRow>,
    val hasMore: Boolean,
)

data class MuseSessionRow(
    val sessionId: String,
    val isPrimary: Boolean,
    val archived: Boolean,
    val snippet: String? = null,
    val updatedAtMs: Long = 0L,
)

/** Latest visible message snippet for the Home row preview. */
data class PreviewCandidate(
    val text: String,
    val timestampMs: Long,
)

object PreviewPicker {
    /**
     * Picks the newest completed non-commentary assistant message or visible user message with text.
     * Drafts, commentary and failed/cancelled messages are ignored.
     */
    fun latest(events: List<ChatEventRow>): PreviewCandidate? {
        val best = events
            .filter { row ->
                !row.text.isNullOrBlank() && !row.commentary && (
                    row.isNotifiableAssistant() ||
                        (row.eventName == ChatEventRow.EVENT_USER && !ChatEventRow.isFailedStatus(row.status))
                    )
            }
            .maxWithOrNull(compareBy<ChatEventRow>({ it.timestampMs }, { it.seq }))
            ?: return null
        return PreviewCandidate(best.text!!, best.timestampMs)
    }
}

/** Test matrix row for the notification pipeline. */
data class DetectedMessage(
    val key: String,
    val seq: Long,
    val messageId: String?,
)

data class PollPlan(
    val newCursor: Long,
    val notify: List<DetectedMessage>,
    val markSeen: List<String>,
)

/**
 * Pure planning of one history poll for a single chat session:
 * - baseline (first ever sync): advance cursor to the newest seq silently;
 * - normal poll: notify for completed non-commentary assistant messages past the cursor,
 *   hold the cursor before an in-flight streaming draft until it finishes, and skip drafts
 *   superseded by a later completed row for the same message id.
 */
object PollPlanner {
    const val DRAFT_STALE_MS = 180_000L
    const val DRAFT_GAP_MS = 300_000L
    /** A freshly discovered side session only notifies messages at/after this floor. */
    const val DISCOVERY_SKEW_MS = 15_000L

    fun plan(
        cursor: Long,
        events: List<ChatEventRow>,
        baseline: Boolean = false,
        discoveryMinTimestampMs: Long? = null,
        nowMs: Long,
        isSeen: (String) -> Boolean,
    ): PollPlan {
        val newer = events.filter { it.seq > cursor }.sortedBy { it.seq }
        if (baseline) {
            val maxSeq = maxOf(cursor, events.maxOfOrNull { it.seq } ?: 0L)
            val completedIds = events.filter { it.isNotifiableAssistant() }.map { it.eventKey() }
            return PollPlan(newCursor = maxSeq, notify = emptyList(), markSeen = completedIds)
        }
        if (newer.isEmpty()) return PollPlan(cursor, emptyList(), emptyList())

        val discovery = discoveryMinTimestampMs != null
        val latestTs = events.maxOfOrNull { it.timestampMs } ?: 0L
        // Latest completed non-commentary seq per message id (used to recognise superseded drafts).
        val completedSeqById = HashMap<String, Long>()
        for (row in newer) {
            if (row.isNotifiableAssistant()) {
                val id = row.messageId ?: continue
                completedSeqById[id] = maxOf(completedSeqById[id] ?: 0L, row.seq)
            }
        }

        val notify = ArrayList<DetectedMessage>()
        val markSeen = ArrayList<String>()
        var newCursor = cursor

        for (row in newer) {
            if (row.isDraft() && !discovery) {
                val id = row.messageId
                val superseded = id != null && (completedSeqById[id] ?: 0L) > row.seq
                val staleByAge = row.timestampMs > 0 && nowMs - row.timestampMs >= DRAFT_STALE_MS
                val staleByGap = row.timestampMs > 0 && latestTs - row.timestampMs >= DRAFT_GAP_MS
                if (!superseded && !staleByAge && !staleByGap) {
                    // Hold the cursor before an in-flight reply: later rows wait for the next poll so
                    // a process restart can never replay events that were already notified.
                    newCursor = maxOf(newCursor, row.seq - 1)
                    return PollPlan(newCursor = newCursor, notify = notify, markSeen = markSeen)
                }
            }
            newCursor = maxOf(newCursor, row.seq)
            if (row.isNotifiableAssistant()) {
                val key = row.eventKey()
                markSeen += key
                if (isSeen(key)) continue
                if (discovery && row.timestampMs > 0 && row.timestampMs < discoveryMinTimestampMs!!) continue
                notify += DetectedMessage(key = key, seq = row.seq, messageId = row.messageId)
            }
        }
        return PollPlan(newCursor = newCursor, notify = notify, markSeen = markSeen)
    }
}

/** Defensive parsers for the read-only Muse gateway JSON envelopes. */
object MuseChatParser {
    fun unwrap(element: JsonElement?): JsonElement? {
        val obj = element as? JsonObject ?: return element
        val ok = obj.bool("ok")
        if (ok == false) return null
        val result = obj["result"]
        return if (result != null && result !is JsonNull) result else obj
    }

    fun parseHistory(root: JsonObject?): HistoryPage? {
        val body = unwrap(root) as? JsonObject ?: return null
        val array = (body["chat_events"] ?: body["events"] ?: body["items"]) as? JsonArray ?: return null
        val rows = array.mapNotNull { element -> (element as? JsonObject)?.let { parseRow(it, null) } }
        return HistoryPage(events = rows, hasMore = body.bool("has_more") == true)
    }

    fun parseSessions(root: JsonObject?): List<MuseSessionRow>? {
        val body = unwrap(root) as? JsonObject ?: return null
        val array = (body["sessions"] ?: body["items"] ?: body["results"]) as? JsonArray ?: return null
        return array.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val sid = row.str("session_id") ?: row.str("id") ?: return@mapNotNull null
            val isPrimaryFlag = row.bool("is_primary")
            val isThread = row.bool("is_thread")
            val isPrimary = isPrimaryFlag ?: !(isThread ?: false)
            MuseSessionRow(
                sessionId = sid,
                isPrimary = isPrimary && isThread != true,
                archived = row.bool("archived") == true,
                snippet = row.str("snippet"),
                updatedAtMs = row.long("updated_at_ms") ?: 0L,
            )
        }
    }

    /** Parses one NDJSON subscription record; returns null for non-event records. */
    fun parseSubscribeRecord(record: JsonObject): ChatEventRow? {
        val name = record.str("event") ?: record.str("name") ?: return null
        val payload = record.obj("payload")
        return parseRow(payload ?: JsonObject(emptyMap()), record, eventNameOverride = name)
    }

    /** Parses a history row or a subscribe event (with optional outer record for seq/ts). */
    fun parseRow(row: JsonObject, outer: JsonObject?, eventNameOverride: String? = null): ChatEventRow {
        // For history rows the fields live under payload; for subscribe events row already is the payload.
        val payload = row.obj("payload") ?: JsonObject(emptyMap())
        val message = payload.obj("message") ?: row.obj("message")
        val transcript = payload.obj("transcript") ?: row.obj("transcript")
        val transcriptMessage = transcript?.obj("message")
        val eventName = eventNameOverride
            ?: row.str("event_name")
            ?: row.str("eventName")
            ?: row.str("event")
            ?: ""
        val seq = row.long("seq") ?: outer?.long("seq") ?: 0L
        val messageId = firstNonBlank(
            row.str("message_id"),
            payload.str("message_id"),
            payload.str("assistant_message_id"),
            message?.str("message_id"),
            message?.str("id"),
            transcript?.str("message_id"),
            transcript?.str("id"),
            transcriptMessage?.str("message_id"),
            transcriptMessage?.str("id"),
        )
        val role = firstNonBlank(
            row.str("role"),
            payload.str("role"),
            message?.str("role"),
            transcript?.str("role"),
            transcriptMessage?.str("role"),
        )
        val status = firstNonBlank(
            payload.str("status"),
            message?.str("status"),
            transcript?.str("status"),
            transcriptMessage?.str("status"),
            row.str("status"),
        )
        val commentary = listOf(row, payload, message, transcript, transcriptMessage).any { obj ->
            obj != null && (obj.bool("is_commentary") == true || obj.str("channel") == "commentary")
        }
        val timestamp = payload.long("display_text_updated_at_ms")
            ?: row.long("occurred_at_ms")
            ?: row.long("display_text_updated_at_ms")
            ?: outer?.long("ts_ms")
            ?: payload.long("occurred_at_ms")
            ?: transcript?.long("display_text_updated_at_ms")
            ?: transcriptMessage?.long("display_text_updated_at_ms")
            ?: 0L
        val text = firstNonBlank(
            row.str("display_text"),
            payload.str("display_text"),
            message?.str("display_text"),
            transcript?.str("display_text"),
            transcriptMessage?.str("display_text"),
            row.str("text"),
            payload.str("text"),
            message?.str("text"),
            transcriptMessage?.str("text"),
            row.str("content"),
            payload.str("content"),
        )
        return ChatEventRow(
            seq = seq,
            eventName = eventName,
            messageId = messageId,
            role = role,
            status = status,
            commentary = commentary,
            timestampMs = timestamp,
            text = text,
        )
    }
}

private fun firstNonBlank(vararg values: String?): String? = values.firstOrNull { !it.isNullOrBlank() }

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

internal fun JsonObject.long(key: String): Long? {
    val p = this[key] as? JsonPrimitive ?: return null
    p.longOrNull?.let { return it }
    return p.contentOrNull?.toLongOrNull()
}

internal fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
