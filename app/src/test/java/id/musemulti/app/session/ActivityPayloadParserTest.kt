package id.musemulti.app.session

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Texts
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.testutil.TestCrypto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

/** L0 — activity payload parser contracts (T-EXT-01..12). */
class ActivityPayloadParserTest {
    private val now = 1_700_000_000_000L

    private fun success(raw: String, accountId: String = "acc-1"): ActivitySnapshot {
        val r = ActivityPayloadParser.parse(raw, now, accountId)
        assertThat(r).isInstanceOf(AppResult.Success::class.java)
        return (r as AppResult.Success).value
    }

    private fun errorCode(raw: String?): UpdateErrorCode? {
        val r = ActivityPayloadParser.parse(raw, now, "acc-1")
        assertThat(r).isInstanceOf(AppResult.Failure::class.java)
        val err = (r as AppResult.Failure).error
        return (err as? AppError.UpdateRejected)?.code
    }

    @Test
    fun `T-EXT-01 full valid payload with summary`() {
        val raw = buildJsonObject {
            put("schema", 1)
            put("loggedIn", true)
            put("tokens", 480)
            put("unread", 3)
            put("permission", buildJsonObject {
                put("id", "perm-1")
                put("action", "Kirim email")
                put("summary", "Kirim laporan ke Bos")
                put("recipient", "bos@contoh.com")
                put("subject", "Laporan mingguan")
                put("bodyPreview", "Halo Bos, berikut laporannya")
                put("requestedAt", now - 60_000)
            })
            put("preview", buildJsonObject {
                put("text", "Rapat besok jam 9")
                put("at", now - 120_000)
            })
        }.toString()
        val s = success(raw)
        assertThat(s.schema).isEqualTo(1)
        assertThat(s.loggedIn).isTrue()
        assertThat(s.tokens).isEqualTo(480)
        assertThat(s.unread).isEqualTo(3)
        val p = s.permission!!
        assertThat(p.id).isEqualTo("perm-1")
        assertThat(p.action).isEqualTo("Kirim email")
        assertThat(p.summary).isEqualTo("Kirim laporan ke Bos")
        assertThat(p.recipient).isEqualTo("bos@contoh.com")
        assertThat(p.subject).isEqualTo("Laporan mingguan")
        assertThat(p.bodyPreview).isEqualTo("Halo Bos, berikut laporannya")
        assertThat(p.requestedAt).isEqualTo(now - 60_000)
        assertThat(s.preview).isEqualTo(PreviewPayload("Rapat besok jam 9", now - 120_000))
    }

    @Test
    fun `T-EXT-02 minimal payload fills defaults`() {
        val s = success("""{"schema":1,"loggedIn":true}""")
        assertThat(s.loggedIn).isTrue()
        assertThat(s.tokens).isNull()
        assertThat(s.unread).isEqualTo(0)
        assertThat(s.permission).isNull()
        assertThat(s.preview).isNull()
    }

    @Test
    fun `T-EXT-03 schema must be integer 1`() {
        assertThat(errorCode("""{"schema":2,"loggedIn":true}""")).isEqualTo(UpdateErrorCode.VALIDATION)
        assertThat(errorCode("""{"schema":"1","loggedIn":true}""")).isEqualTo(UpdateErrorCode.VALIDATION)
        assertThat(errorCode("""{"loggedIn":true}""")).isEqualTo(UpdateErrorCode.VALIDATION)
        assertThat(errorCode("""{"schema":1.0,"loggedIn":true}""")).isEqualTo(UpdateErrorCode.VALIDATION)
    }

    @Test
    fun `T-EXT-04 malformed json empty array and null are rejected`() {
        listOf(null, "", "   ", "{broken", "[1,2,3]", "null", "\"text\"", "42").forEach { raw ->
            assertThat(errorCode(raw)).isEqualTo(UpdateErrorCode.VALIDATION)
        }
    }

    @Test
    fun `T-EXT-05 numeric ranges fall back safely`() {
        val s = success("""{"schema":1,"loggedIn":true,"tokens":-1,"unread":-5}""")
        assertThat(s.tokens).isNull()
        assertThat(s.unread).isEqualTo(0)

        assertThat(success("""{"schema":1,"loggedIn":true,"tokens":1000000001}""").tokens).isNull()
        assertThat(success("""{"schema":1,"loggedIn":true,"tokens":1000000000}""").tokens).isEqualTo(1_000_000_000)
        assertThat(success("""{"schema":1,"loggedIn":true,"tokens":12.5}""").tokens).isNull()
        assertThat(success("""{"schema":1,"loggedIn":true,"tokens":"480"}""").tokens).isNull()
        assertThat(success("""{"schema":1,"loggedIn":true,"unread":10000}""").unread).isEqualTo(9999)
        assertThat(success("""{"schema":1,"loggedIn":true,"unread":1.5}""").unread).isEqualTo(0)
        assertThat(success("""{"schema":1,"loggedIn":true,"tokens":99999999999999999999}""").tokens).isNull()
    }

    @Test
    fun `T-EXT-06 oversized strings are truncated to field limits and cleaned`() {
        val raw = buildJsonObject {
            put("schema", 1)
            put("loggedIn", true)
            put("permission", buildJsonObject {
                put("id", "p1")
                put("action", "a".repeat(90))
                put("summary", "\u202E" + "s".repeat(90) + "  ")
                put("recipient", "r".repeat(130))
                put("subject", "j".repeat(170))
                put("bodyPreview", "b".repeat(210))
            })
            put("preview", buildJsonObject {
                put("text", "  " + "t".repeat(170))
            })
        }.toString()
        val p = success(raw).permission!!
        assertThat(Texts.codePointLength(p.action)).isEqualTo(80)
        assertThat(Texts.codePointLength(p.summary!!)).isEqualTo(80)
        assertThat(p.summary!!).doesNotContain("\u202E")
        assertThat(p.summary!!).isEqualTo("s".repeat(80))
        assertThat(Texts.codePointLength(p.recipient!!)).isEqualTo(120)
        assertThat(Texts.codePointLength(p.subject!!)).isEqualTo(160)
        assertThat(Texts.codePointLength(p.bodyPreview!!)).isEqualTo(200)
        assertThat(Texts.codePointLength(success(raw).preview!!.text)).isEqualTo(160)
        assertThat(success(raw).preview!!.text).startsWith("t")
    }

    @Test
    fun `T-EXT-07 html looking preview text stays literal`() {
        val raw = buildJsonObject {
            put("schema", 1)
            put("loggedIn", true)
            put("preview", buildJsonObject {
                put("text", "<script>alert(1)</script>")
            })
        }.toString()
        assertThat(success(raw).preview!!.text).isEqualTo("<script>alert(1)</script>")

        val raw2 = buildJsonObject {
            put("schema", 1)
            put("loggedIn", true)
            put("preview", buildJsonObject {
                put("text", "\"><img onerror=x>")
            })
        }.toString()
        assertThat(success(raw2).preview!!.text).isEqualTo("\"><img onerror=x>")
    }

    @Test
    fun `T-EXT-08 permission id hash fallback and summary fallback`() {
        // No action → permission null.
        val noAction = success("""{"schema":1,"loggedIn":true,"permission":{"id":"x","summary":"only summary"}}""")
        assertThat(noAction.permission).isNull()

        // Empty summary → action used.
        val s = success("""{"schema":1,"loggedIn":true,"permission":{"id":"p1","action":"Kirim email","summary":"   "}}""")
        assertThat(s.permission!!.summary).isEqualTo("Kirim email")

        // Empty id → stable hash.
        val raw = """{"schema":1,"loggedIn":true,"permission":{"action":"Kirim email","recipient":"bos@contoh.com","subject":"Laporan"}}"""
        val id1 = success(raw, "acc-1").permission!!.id
        val id2 = success(raw, "acc-1").permission!!.id
        val idOtherAccount = success(raw, "acc-2").permission!!.id
        assertThat(id1).isEqualTo(id2)
        assertThat(id1).startsWith("perm-")
        assertThat(id1).isNotEqualTo(idOtherAccount)
        assertThat(id1).isEqualTo(ActivityPayloadParser.hashId("acc-1", "Kirim email", "bos@contoh.com", "Laporan"))

        // Id with unsafe charset is replaced by the hash.
        val unsafe = success("""{"schema":1,"loggedIn":true,"permission":{"id":"a\";alert(1)//","action":"Kirim email"}}""")
        assertThat(unsafe.permission!!.id).isEqualTo(ActivityPayloadParser.hashId("acc-1", "Kirim email", null, null))
    }

    @Test
    fun `T-EXT-09 timestamps negative zero or future fall back to now`() {
        fun permAt(v: Long) = success("""{"schema":1,"loggedIn":true,"permission":{"id":"p","action":"A","requestedAt":$v},"preview":{"text":"hi","at":$v}}""")
        assertThat(permAt(-5).permission!!.requestedAt).isEqualTo(now)
        assertThat(permAt(0).permission!!.requestedAt).isEqualTo(now)
        assertThat(permAt(now + 6 * 60_000).permission!!.requestedAt).isEqualTo(now)
        assertThat(permAt(now + 6 * 60_000).preview!!.at).isEqualTo(now)
        assertThat(permAt(now - 1000).permission!!.requestedAt).isEqualTo(now - 1000)
        assertThat(permAt(now + 4 * 60_000).permission!!.requestedAt).isEqualTo(now + 4 * 60_000)
        assertThat(permAt(now - 1000).preview!!.at).isEqualTo(now - 1000)
        // String timestamps are not accepted.
        val strTs = success("""{"schema":1,"loggedIn":true,"permission":{"id":"p","action":"A","requestedAt":"$now"}}""")
        assertThat(strTs.permission!!.requestedAt).isEqualTo(now)
    }

    @Test
    fun `T-EXT-10 logged out payload ignores permission`() {
        val s = success("""{"schema":1,"loggedIn":false,"permission":{"id":"p","action":"A"},"preview":{"text":"old","at":${now - 1000}},"tokens":12}""")
        assertThat(s.loggedIn).isFalse()
        assertThat(s.permission).isNull()
        assertThat(s.preview!!.text).isEqualTo("old")
        assertThat(s.tokens).isEqualTo(12)
    }

    @Test
    fun `T-EXT-11 oversized payload and deep nesting are rejected fast`() {
        val big = """{"schema":1,"loggedIn":true,"preview":{"text":"${"x".repeat(33 * 1024)}"}}"""
        assertThat(errorCode(big)).isEqualTo(UpdateErrorCode.VALIDATION)

        val deep = "[".repeat(9) + "]".repeat(9)
        assertThat(errorCode(deep)).isEqualTo(UpdateErrorCode.VALIDATION)
        val deepObj = """{"schema":1,"loggedIn":true,"extra":${"[".repeat(9)}${"]".repeat(9)}}"""
        assertThat(errorCode(deepObj)).isEqualTo(UpdateErrorCode.VALIDATION)
        // Brackets inside strings do not count toward depth.
        val bracketsInString = """{"schema":1,"loggedIn":true,"preview":{"text":"[[[[[[[[[[[[[[[["}}"""
        assertThat(success(bracketsInString).preview!!.text).isEqualTo("[[[[[[[[[[[[[[[[")
    }

    @Test
    fun `T-EXT-12 unknown fields ignored and wrong types fall back`() {
        val raw = """{"schema":1,"loggedIn":true,"tokens":42,"future":"field","extra":{"nested":[1,2,3]},"preview":{"text":"ok","at":${now - 5},"more":true},"permission":null}"""
        val s = success(raw)
        assertThat(s.tokens).isEqualTo(42)
        assertThat(s.preview!!.text).isEqualTo("ok")
        // Wrong types.
        val wrong = success("""{"schema":1,"loggedIn":"yes","tokens":[1],"unread":{"a":1},"preview":{"text":123},"permission":"nope"}""")
        assertThat(wrong.loggedIn).isFalse()
        assertThat(wrong.tokens).isNull()
        assertThat(wrong.unread).isEqualTo(0)
        assertThat(wrong.preview).isNull()
        assertThat(wrong.permission).isNull()
    }
}
