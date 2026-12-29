package id.musemulti.app.notifications

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun parseObj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

/** Pure JVM tests for notification parsing and cursor planning. */
class ChatEventParserTest {

    // ------------------------------------------------------------------ parsing
    @Test
    fun `history parser reads nested message fields and commentary`() {
        val root = parseObj(
            """
            {"ok":true,"result":{"has_more":true,"chat_events":[
              {"event_name":"message.assistant","seq":5,"message_id":"a5","role":"assistant","occurred_at_ms":1000,
               "payload":{"status":"completed","is_commentary":false,"display_text_updated_at_ms":1200}},
              {"event_name":"message.assistant","seq":6,"role":"assistant","occurred_at_ms":2000,
               "payload":{"message":{"id":"a6","role":"assistant","status":"done"},"channel":"commentary"}},
              {"event_name":"message.assistant","seq":7,"occurred_at_ms":3000,
               "payload":{"transcript":{"message_id":"a7","status":"success"},"display_text_updated_at_ms":3100}},
              {"event_name":"message.user","seq":8,"role":"user","occurred_at_ms":4000,"payload":{}}
            ]}}
            """.trimIndent(),
        )
        val page = MuseChatParser.parseHistory(root)
        assertNotNull(page)
        page!!
        assertTrue(page.hasMore)
        assertEquals(4, page.events.size)

        val a5 = page.events[0]
        assertEquals(5L, a5.seq)
        assertEquals("a5", a5.messageId)
        assertEquals("completed", a5.status)
        assertEquals(1200L, a5.timestampMs)
        assertTrue(a5.isNotifiableAssistant())
        assertFalse(a5.isDraft())

        val a6 = page.events[1]
        assertEquals("a6", a6.messageId)
        assertTrue(a6.commentary)
        assertFalse(a6.isNotifiableAssistant())

        val a7 = page.events[2]
        assertEquals("a7", a7.messageId)
        assertEquals("success", a7.status)
        assertEquals(3100L, a7.timestampMs)
        assertTrue(a7.isNotifiableAssistant())

        val user = page.events[3]
        assertFalse(user.isAssistantMessage())
        assertFalse(user.isNotifiableAssistant())
    }

    @Test
    fun `failed result envelope is rejected`() {
        assertNull(MuseChatParser.parseHistory(parseObj("""{"ok":false,"error":"x"}""")))
        assertNull(MuseChatParser.parseHistory(parseObj("""{}""")))
    }

    @Test
    fun `subscribe record reads outer seq and timestamp with payload fields`() {
        val row = MuseChatParser.parseSubscribeRecord(
            parseObj(
                """{"type":"event","event":"message.assistant","seq":12,"ts_ms":5000,
                   "payload":{"message_id":"m12","status":"completed","display_text_updated_at_ms":5200}}""",
            ),
        )
        assertNotNull(row)
        row!!
        assertEquals(12L, row.seq)
        assertEquals("m12", row.messageId)
        assertEquals(5200L, row.timestampMs)
        assertTrue(row.isNotifiableAssistant())

        val nonEvent = MuseChatParser.parseSubscribeRecord(parseObj("""{"ok":true}"""))
        assertNull(nonEvent)
    }

    @Test
    fun `subscribe draft and commentary are not notifiable`() {
        val draft = MuseChatParser.parseSubscribeRecord(
            parseObj("""{"type":"event","event":"message.assistant","seq":3,"ts_ms":10,"payload":{"message_id":"m3"}}"""),
        )!!
        assertTrue(draft.isDraft())
        assertFalse(draft.isNotifiableAssistant())

        val commentary = MuseChatParser.parseSubscribeRecord(
            parseObj(
                """{"type":"event","event":"message.assistant","seq":4,"ts_ms":10,
                   "payload":{"message_id":"m4","status":"completed","is_commentary":true}}""",
            ),
        )!!
        assertFalse(commentary.isNotifiableAssistant())

        val failed = MuseChatParser.parseSubscribeRecord(
            parseObj(
                """{"type":"event","event":"message.assistant","seq":5,"ts_ms":10,
                   "payload":{"message_id":"m5","status":"failed"}}""",
            ),
        )!!
        assertFalse(failed.isNotifiableAssistant())
        assertTrue(ChatEventRow.isFailedStatus("error"))
        assertTrue(ChatEventRow.isFailedStatus("cancelled"))
        assertFalse(failed.isDraft())
    }

    @Test
    fun `session list parser classifies primary and thread sessions`() {
        val rows = MuseChatParser.parseSessions(
            parseObj(
                """{"ok":true,"result":{"sessions":[
                  {"session_id":"p","is_primary":true,"archived":false,"snippet":"Snippet terbaru","updated_at_ms":123456},
                  {"session_id":"side","is_primary":false,"is_thread":true,"archived":false,"snippet":"Thread"},
                  {"session_id":"arch","is_primary":false,"archived":true},
                  {"session_id":"threadflag","is_thread":true}
                ]}}""",
            ),
        )!!
        assertEquals(4, rows.size)
        assertTrue(rows[0].isPrimary)
        assertEquals("Snippet terbaru", rows[0].snippet)
        assertEquals(123456L, rows[0].updatedAtMs)
        assertFalse(rows[1].isPrimary)
        assertEquals("Thread", rows[1].snippet)
        assertTrue(rows[2].archived)
        assertNull(rows[2].snippet)
        assertEquals(0L, rows[2].updatedAtMs)
        assertFalse(rows[3].isPrimary)
    }

    @Test
    fun `history parser extracts display text variants and subscribe rows carry text`() {
        val page = MuseChatParser.parseHistory(
            parseObj(
                """{"ok":true,"result":{"chat_events":[
                  {"event_name":"message.assistant","seq":1,"message_id":"a1","occurred_at_ms":100,
                   "payload":{"status":"completed","display_text":"Halo dari asisten","display_text_updated_at_ms":110}},
                  {"event_name":"message.user","seq":2,"role":"user","occurred_at_ms":200,
                   "payload":{"text":"Pertanyaan pengguna"}},
                  {"event_name":"message.assistant","seq":3,"message_id":"a3","occurred_at_ms":300,
                   "payload":{"status":"completed","message":{"display_text":"Lewat pesan"}}},
                  {"event_name":"message.assistant","seq":4,"message_id":"a4","occurred_at_ms":400,
                   "payload":{"status":"completed"},"display_text":"Teks level atas"}
                ]}}""",
            ),
        )!!
        assertEquals("Halo dari asisten", page.events[0].text)
        assertEquals("Pertanyaan pengguna", page.events[1].text)
        assertEquals("Lewat pesan", page.events[2].text)
        assertEquals("Teks level atas", page.events[3].text)

        val liveAssistant = MuseChatParser.parseSubscribeRecord(
            parseObj(
                """{"type":"event","event":"message.assistant","seq":12,"ts_ms":5000,
                   "payload":{"message_id":"m12","status":"completed","display_text":"Balasan live",
                              "display_text_updated_at_ms":5200}}""",
            ),
        )!!
        assertEquals("Balasan live", liveAssistant.text)
        assertEquals(5200L, liveAssistant.timestampMs)

        val liveUser = MuseChatParser.parseSubscribeRecord(
            parseObj(
                """{"type":"event","event":"message.user","seq":13,"ts_ms":6000,
                   "payload":{"message_id":"u13","display_text":"Pesan pengguna live"}}""",
            ),
        )!!
        assertEquals("Pesan pengguna live", liveUser.text)
        assertEquals(6000L, liveUser.timestampMs)
    }

    @Test
    fun `preview picker chooses newest visible text and ignores drafts commentary and failures`() {
        fun withText(
            seq: Long,
            event: String,
            status: String?,
            ts: Long,
            text: String?,
            commentary: Boolean = false,
            role: String? = "assistant",
        ) = ChatEventRow(
            seq = seq,
            eventName = event,
            messageId = "m$seq",
            role = role,
            status = status,
            commentary = commentary,
            timestampMs = ts,
            text = text,
        )

        val events = listOf(
            withText(1, ChatEventRow.EVENT_USER, null, 100, "Pertanyaan", role = "user"),
            withText(2, ChatEventRow.EVENT_ASSISTANT, "completed", 200, "Jawaban satu"),
            withText(3, ChatEventRow.EVENT_ASSISTANT, null, 300, "Draft belum selesai"),
            withText(4, ChatEventRow.EVENT_ASSISTANT, "completed", 400, "Komentar", commentary = true),
            withText(5, ChatEventRow.EVENT_ASSISTANT, "failed", 500, "Gagal"),
            withText(6, ChatEventRow.EVENT_ASSISTANT, "cancelled", 600, "Batal", role = "user"),
            withText(7, ChatEventRow.EVENT_ASSISTANT, "completed", 250, "   "),
        )
        val picked = PreviewPicker.latest(events)!!
        assertEquals("Jawaban satu", picked.text)
        assertEquals(200L, picked.timestampMs)

        // Newer visible user message becomes the latest preview; ties break by seq.
        val withUser = events + withText(8, ChatEventRow.EVENT_USER, null, 700, "Pertanyaan baru", role = "user")
        assertEquals("Pertanyaan baru", PreviewPicker.latest(withUser)!!.text)
        assertEquals(700L, PreviewPicker.latest(withUser)!!.timestampMs)

        val tie = listOf(
            withText(2, ChatEventRow.EVENT_ASSISTANT, "completed", 200, "Lama"),
            withText(3, ChatEventRow.EVENT_ASSISTANT, "done", 200, "Baru"),
        )
        assertEquals("Baru", PreviewPicker.latest(tie)!!.text)

        assertNull(PreviewPicker.latest(emptyList()))
        assertNull(PreviewPicker.latest(events.filter { it.seq in 3L..7L }))
    }

    // ------------------------------------------------------------------ planning
    private fun row(
        seq: Long,
        id: String?,
        status: String?,
        ts: Long,
        event: String = ChatEventRow.EVENT_ASSISTANT,
        role: String? = "assistant",
        commentary: Boolean = false,
        text: String? = null,
    ) = ChatEventRow(
        seq = seq,
        eventName = event,
        messageId = id,
        role = role,
        status = status,
        commentary = commentary,
        timestampMs = ts,
        text = text,
    )

    @Test
    fun `baseline advances cursor silently and marks existing messages seen`() {
        val events = listOf(row(10, "m10", "completed", 100), row(11, "m11", "done", 200))
        val plan = PollPlanner.plan(cursor = 0, events = events, baseline = true, nowMs = 1_000, isSeen = { false })
        assertEquals(11L, plan.newCursor)
        assertTrue(plan.notify.isEmpty())
        assertEquals(listOf("m10", "m11"), plan.markSeen)
    }

    @Test
    fun `normal poll notifies unseen completed messages past cursor`() {
        val events = listOf(
            row(10, "m10", "completed", 100),
            row(11, "m11", "completed", 200),
            row(12, "m12", "success", 300),
        )
        val plan = PollPlanner.plan(cursor = 10, events = events, nowMs = 1_000, isSeen = { it == "m11" })
        assertEquals(12L, plan.newCursor)
        assertEquals(listOf("m12"), plan.notify.map { it.key })
    }

    @Test
    fun `fresh draft holds cursor before it and delays later replies`() {
        val now = 1_000_000L
        val events = listOf(
            row(11, "m11", null, now),
            row(12, "m12", "completed", now + 10),
        )
        val blocked = PollPlanner.plan(cursor = 10, events = events, nowMs = now, isSeen = { false })
        assertEquals(10L, blocked.newCursor)
        assertTrue(blocked.notify.isEmpty())

        // Once the draft completes, both replies become visible in sequence order.
        val completed = listOf(row(11, "m11", "completed", now + 50), row(12, "m12", "completed", now + 10))
        val plan = PollPlanner.plan(cursor = 10, events = completed, nowMs = now + 60, isSeen = { false })
        assertEquals(12L, plan.newCursor)
        assertEquals(listOf("m11", "m12"), plan.notify.map { it.key })
    }

    @Test
    fun `draft with a later completed row for the same message id is superseded`() {
        val now = 1_000_000L
        val events = listOf(row(11, "m11", null, now), row(12, "m11", "completed", now + 10))
        val plan = PollPlanner.plan(cursor = 10, events = events, nowMs = now, isSeen = { false })
        assertEquals(12L, plan.newCursor)
        assertEquals(listOf("m11"), plan.notify.map { it.key })
    }

    @Test
    fun `stale draft by age or gap no longer blocks the cursor`() {
        val now = 1_000_000L
        val stale = PollPlanner.plan(
            cursor = 10,
            events = listOf(row(11, "m11", null, now - PollPlanner.DRAFT_STALE_MS), row(12, "m12", "completed", now)),
            nowMs = now,
            isSeen = { false },
        )
        assertEquals(12L, stale.newCursor)
        assertEquals(listOf("m12"), stale.notify.map { it.key })

        val gap = PollPlanner.plan(
            cursor = 10,
            events = listOf(row(11, "m11", null, 1_000), row(12, "m12", "completed", 1_000 + PollPlanner.DRAFT_GAP_MS)),
            nowMs = 1_000_000,
            isSeen = { false },
        )
        assertEquals(12L, gap.newCursor)
        assertEquals(listOf("m12"), gap.notify.map { it.key })
    }

    @Test
    fun `commentary and non-completed statuses never notify`() {
        val events = listOf(
            row(11, "c1", "completed", 100, commentary = true),
            row(12, "c2", "failed", 100),
            row(13, "c3", "cancelled", 100),
            row(14, "c4", "interrupted", 100),
            row(15, "u1", null, 100, event = ChatEventRow.EVENT_USER, role = "user"),
        )
        val plan = PollPlanner.plan(cursor = 10, events = events, nowMs = 1_000, isSeen = { false })
        assertEquals(15L, plan.newCursor)
        assertTrue(plan.notify.isEmpty())
    }

    @Test
    fun `discovery poll notifies only messages at or after the timestamp floor and never blocks on drafts`() {
        val floor = 985_000L
        val events = listOf(
            row(1, "old", "completed", 900_000),
            row(2, "fresh", "completed", 995_000),
            row(3, "nodate", "completed", 0),
            row(4, "draft", null, 996_000),
        )
        val plan = PollPlanner.plan(
            cursor = 0,
            events = events,
            discoveryMinTimestampMs = floor,
            nowMs = 1_000_000,
            isSeen = { false },
        )
        assertEquals(4L, plan.newCursor)
        assertEquals(listOf("fresh", "nodate"), plan.notify.map { it.key })
    }

    @Test
    fun `event key falls back to seq when message id is missing`() {
        assertEquals("seq:7:message.assistant", row(7, null, "completed", 1).eventKey())
        assertEquals("m7", row(7, "m7", "completed", 1).eventKey())
    }

    // ------------------------------------------------------------------ keys and cache
    @Test
    fun `session keys hide raw session id and are stable`() {
        assertEquals("m", SessionKeys.MAIN)
        val a = SessionKeys.side("side-alpha")
        val b = SessionKeys.side("side-alpha")
        val c = SessionKeys.side("side-beta")
        assertEquals(a, b)
        assertTrue(a.startsWith("s:"))
        assertEquals(2 + 16, a.length)
        assertFalse(a, a.contains("side-alpha"))
        assertTrue(a != c)
    }

    @Test
    fun `seen cache dedupes and evicts oldest entries beyond capacity`() {
        val cache = SeenIdCache(maxEntries = 3)
        assertTrue(cache.markIfNew("a"))
        assertFalse(cache.markIfNew("a"))
        assertTrue(cache.markIfNew("b"))
        assertTrue(cache.markIfNew("c"))
        assertTrue(cache.markIfNew("d"))
        assertEquals(3, cache.size())
        assertFalse(cache.contains("a"))
        assertTrue(cache.contains("b"))
        assertFalse(cache.markIfNew("d"))
    }
}
