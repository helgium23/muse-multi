package id.musemulti.app.core

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class Lang(val code: String) {
    ID("id"),
    EN("en");

    companion object {
        fun from(raw: String?): Lang = when (raw?.lowercase(Locale.ROOT)) {
            "en" -> EN
            else -> ID
        }
    }
}

/** Text sanitizing helpers shared by validators, parser and extractors. */
object Texts {
    private val BIDI = setOf(
        '\u200E', '\u200F', '\u061C',
        '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
        '\u2066', '\u2067', '\u2068', '\u2069',
    )

    fun isBidi(c: Char): Boolean = c in BIDI

    private fun isBidiCp(cp: Int): Boolean =
        cp == 0x200E || cp == 0x200F || cp == 0x061C ||
            cp in 0x202A..0x202E || cp in 0x2066..0x2069

    private fun cleanInternal(raw: String, max: Int?): String {
        val sb = StringBuilder(raw.length)
        var lastSpace = false
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            val len = Character.charCount(cp)
            i += len
            when {
                cp == 0x200D || cp == 0x200C -> {
                    sb.appendCodePoint(cp)
                    lastSpace = false
                }
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> {
                    if (!lastSpace && sb.isNotEmpty()) sb.append(' ')
                    lastSpace = true
                }
                isBidiCp(cp) || Character.getType(cp) == Character.CONTROL.toInt() -> Unit
                else -> {
                    sb.appendCodePoint(cp)
                    lastSpace = false
                }
            }
        }
        val out = sb.toString().trim()
        return if (max == null) out else truncateCodePoints(out, max)
    }

    /** Collapse all whitespace to single spaces, drop control+bidi, trim. */
    fun cleanSpaces(raw: String): String = cleanInternal(raw, null)

    fun cleanInline(raw: String): String = cleanSpaces(raw)

    fun codePointLength(s: String): Int = s.codePointCount(0, s.length)

    /** Truncate to at most [max] code points without splitting surrogate pairs. */
    fun truncateCodePoints(s: String, max: Int): String {
        if (max <= 0) return ""
        val count = s.codePointCount(0, s.length)
        if (count <= max) return s
        val end = s.offsetByCodePoints(0, max)
        return s.substring(0, end)
    }

    /** Clean arbitrary content text: control/bidi stripped, whitespace collapsed, truncated. */
    fun cleanText(raw: String, max: Int): String = cleanInternal(raw, max)
}

sealed interface NameValidation {
    data class Valid(val value: String) : NameValidation
    data class Invalid(val code: ValidationCode) : NameValidation
}

sealed interface LabelValidation {
    data class Valid(val value: String?) : LabelValidation
    data class Invalid(val code: ValidationCode) : LabelValidation
}

object AccountValidator {
    const val MAX_NAME = 32
    const val MAX_LABEL = 48

    /** Normalize a display name: NFC, whitespace collapsed, control & bidi removed. */
    fun normalizeName(raw: String): String {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        return Texts.cleanSpaces(nfc)
    }

    /** Case-insensitive key used for uniqueness across accounts and groups. */
    fun nameKey(raw: String): String = normalizeName(raw).lowercase(Locale.ROOT)

    fun validateName(raw: String, taken: Set<String>): NameValidation {
        val normalized = normalizeName(raw)
        val len = Texts.codePointLength(normalized)
        if (len == 0) return NameValidation.Invalid(ValidationCode.EMPTY)
        if (len > MAX_NAME) return NameValidation.Invalid(ValidationCode.TOO_LONG)
        if (nameKey(normalized) in taken) return NameValidation.Invalid(ValidationCode.TAKEN)
        return NameValidation.Valid(normalized)
    }

    fun validateLabel(raw: String?): LabelValidation {
        if (raw == null) return LabelValidation.Valid(null)
        val cleaned = Texts.cleanInline(raw)
        val len = Texts.codePointLength(cleaned)
        if (len > MAX_LABEL) return LabelValidation.Invalid(ValidationCode.TOO_LONG)
        return LabelValidation.Valid(cleaned.ifEmpty { null })
    }
}

object GroupNameValidator {
    fun validate(raw: String, taken: Set<String>): NameValidation = AccountValidator.validateName(raw, taken)
}

enum class AvatarKey(val id: String, val colors: List<Long>) {
    INDIGO("indigo", listOf(0xFF6264F6, 0xFF3D8BFF)),
    CORAL("coral", listOf(0xFFFF9D7A, 0xFFF45D8C)),
    TEAL("teal", listOf(0xFF22B58E, 0xFF2CB7DB)),
    VIOLET("violet", listOf(0xFFA56BFF, 0xFFEE5FA7)),
    GOLD("gold", listOf(0xFFF8B84E, 0xFFF27A4B)),
    SLATE("slate", listOf(0xFF8794AE, 0xFF4E5F82));

    companion object {
        val ALL: List<AvatarKey> = entries.toList()

        data class Parsed(val key: AvatarKey, val valid: Boolean)

        fun parse(raw: String?): Parsed {
            val found = entries.firstOrNull { it.id == raw }
            return if (found != null) Parsed(found, true) else Parsed(INDIGO, false)
        }
    }
}

object Monogram {
    /** First grapheme-ish code point uppercased; empty → "?". */
    fun from(name: String): String {
        val cleaned = Texts.cleanSpaces(name)
        if (cleaned.isEmpty()) return "?"
        var end = Character.charCount(cleaned.codePointAt(0))
        while (end < cleaned.length) {
            val cp = cleaned.codePointAt(end)
            val type = Character.getType(cp)
            val extend = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt() || cp == 0xFE0F || cp == 0x200D
            if (!extend) break
            end += Character.charCount(cp)
            if (cp == 0x200D && end < cleaned.length) {
                end += Character.charCount(cleaned.codePointAt(end))
            }
        }
        return cleaned.substring(0, end).uppercase(Locale.ROOT)
    }
}

object NameSuggester {
    private const val MAX = AccountValidator.MAX_NAME

    /** "Muse", "Muse 2", "Muse 3"... skipping names already taken (case-insensitive). */
    fun placeholder(taken: Set<String>): String {
        val base = "Muse"
        if (AccountValidator.nameKey(base) !in taken) return base
        var n = 2
        while (n < 100_000) {
            val candidate = "$base $n"
            if (AccountValidator.nameKey(candidate) !in taken) return candidate
            n++
        }
        return "$base 99999"
    }

    /** Unique version of [base] with numeric suffix; suffix always fits within 32 code points. */
    fun unique(base: String, taken: Set<String>): String {
        val clean = AccountValidator.normalizeName(base)
        if (clean.isEmpty()) return placeholder(taken)
        if (AccountValidator.nameKey(clean) !in taken) return clean
        var n = 2
        while (n < 100_000) {
            val suffix = " $n"
            val room = MAX - Texts.codePointLength(suffix)
            val head = Texts.truncateCodePoints(clean, room).trimEnd()
            val candidate = head + suffix
            if (AccountValidator.nameKey(candidate) !in taken) return candidate
            n++
        }
        return Texts.truncateCodePoints(clean, MAX - 6) + " 99999"
    }
}

/** Text formatting (tokens, relative time, file size). */
object TokenFormatter {
    fun format(n: Long?, lang: Lang): String? {
        if (n == null) return null
        val grouped = groupThousands(n, if (lang == Lang.EN) ',' else '.')
        return if (lang == Lang.EN) {
            "$grouped ${if (n == 1L) "token" else "tokens"}"
        } else {
            "$grouped token"
        }
    }

    /**
     * Compact token number for pills: billions -> "3,99B"/"3.99B",
     * millions -> "482,43M"/"482.43M", below one million -> grouped integer ("1.275"/"1,275").
     * Rounded half-up to two decimals; trailing zeros are dropped.
     */
    fun formatCompact(n: Long?, lang: Lang): String? {
        if (n == null) return null
        val abs = kotlin.math.abs(n)
        val groupSep = if (lang == Lang.EN) ',' else '.'
        val decSep = if (lang == Lang.EN) '.' else ','
        val sign = if (n < 0L) "-" else ""
        if (abs < 1_000_000L) return sign + groupThousands(abs, groupSep)
        if (abs >= 1_000_000_000L) {
            val (whole, frac) = scaled(abs, 1_000_000_000L)
            return sign + scaledLabel(whole, frac, "B", groupSep, decSep)
        }
        val (mWhole, mFrac) = scaled(abs, 1_000_000L)
        return if (mWhole >= 1_000L) {
            val (whole, frac) = scaled(abs, 1_000_000_000L)
            sign + scaledLabel(whole, frac, "B", groupSep, decSep)
        } else {
            sign + scaledLabel(mWhole, mFrac, "M", groupSep, decSep)
        }
    }

    private fun scaled(value: Long, scale: Long): Pair<Long, Long> {
        var whole = value / scale
        var frac = ((value % scale) * 100 + scale / 2) / scale
        if (frac >= 100L) {
            whole += 1
            frac = 0
        }
        return whole to frac
    }

    private fun scaledLabel(whole: Long, frac: Long, unit: String, groupSep: Char, decSep: Char): String = buildString {
        append(groupThousands(whole, groupSep))
        if (frac != 0L) {
            append(decSep)
            append((frac / 10).toInt())
            val last = (frac % 10).toInt()
            if (last != 0) append(last)
        }
        append(unit)
    }

    fun groupThousands(value: Long, sep: Char): String {
        val neg = value < 0
        val digits = kotlin.math.abs(value).toString()
        val sb = StringBuilder()
        val first = digits.length % 3
        if (first > 0) sb.append(digits, 0, first)
        var i = first
        while (i < digits.length) {
            if (sb.isNotEmpty()) sb.append(sep)
            sb.append(digits, i, i + 3)
            i += 3
        }
        return if (neg) "-$sb" else sb.toString()
    }
}

object RelativeTimeFormatter {
    private val MONTHS_ID = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
    private val MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun format(
        instant: Long?,
        now: Long,
        lang: Lang,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (instant == null) return ""
        if (instant >= now) return if (lang == Lang.EN) "Just now" else "Baru saja"
        val diff = now - instant
        if (diff < 60_000L) return if (lang == Lang.EN) "Just now" else "Baru saja"
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = Instant.ofEpochMilli(instant).atZone(zone).toLocalDate()
        val dayDiff = today.toEpochDay() - day.toEpochDay()
        if (dayDiff == 0L) {
            val t = Instant.ofEpochMilli(instant).atZone(zone)
            return String.format(Locale.ROOT, "%02d.%02d", t.hour, t.minute)
        }
        if (dayDiff == 1L) return if (lang == Lang.EN) "Yesterday" else "Kemarin"
        if (dayDiff in 2L..7L) {
            return if (lang == Lang.EN) "$dayDiff days ago" else "$dayDiff hari lalu"
        }
        return shortDate(day, today, lang)
    }

    fun shortDate(day: LocalDate, today: LocalDate, lang: Lang): String {
        val months = if (lang == Lang.EN) MONTHS_EN else MONTHS_ID
        val month = months[day.monthValue - 1]
        return if (day.year != today.year) {
            if (lang == Lang.EN) "$month ${day.dayOfMonth}, ${day.year}" else "${day.dayOfMonth} $month ${day.year}"
        } else {
            if (lang == Lang.EN) "$month ${day.dayOfMonth}" else "${day.dayOfMonth} $month"
        }
    }
}

object FileSizeFormatter {
    fun format(bytes: Long, lang: Lang): String {
        val b = if (bytes < 0L) 0L else bytes
        val decSep = if (lang == Lang.EN) '.' else ','
        return when {
            b < 1024L -> "$b B"
            b < 1024L * 1024L -> "${Math.round(b / 1024.0)} KB"
            b < 1024L * 1024L * 1024L -> formatScaled(b / (1024.0 * 1024.0), "MB", decSep)
            else -> formatScaled(b / (1024.0 * 1024.0 * 1024.0), "GB", decSep)
        }
    }

    private fun formatScaled(value: Double, unit: String, decSep: Char): String {
        return if (value < 10.0) {
            val rounded = Math.round(value * 10.0) / 10.0
            if (rounded == Math.floor(rounded)) "${rounded.toLong()} $unit"
            else String.format(Locale.ROOT, "%.1f", rounded).replace('.', decSep) + " $unit"
        } else {
            "${Math.round(value)} $unit"
        }
    }
}
