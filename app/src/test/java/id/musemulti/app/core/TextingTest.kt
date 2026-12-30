package id.musemulti.app.core

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** L0 — validators, name suggestion, avatars, monogram, formatters, toast templates (T-VAL / T-I18N). */
class TextingTest {

    // ------------------------------------------------------------------ T-VAL
    @Test
    fun `T-VAL-01 validateName valid plain name`() {
        assertThat(AccountValidator.validateName("Studio", emptySet())).isEqualTo(NameValidation.Valid("Studio"))
    }

    @Test
    fun `T-VAL-02 whitespace collapses and trims`() {
        val raw = "  Tim \t Studio \u00A0\n "
        assertThat(AccountValidator.validateName(raw, emptySet())).isEqualTo(NameValidation.Valid("Tim Studio"))
    }

    @Test
    fun `T-VAL-03 empty and control-only names are EMPTY`() {
        assertThat(AccountValidator.validateName("", emptySet())).isEqualTo(NameValidation.Invalid(ValidationCode.EMPTY))
        assertThat(AccountValidator.validateName("   ", emptySet())).isEqualTo(NameValidation.Invalid(ValidationCode.EMPTY))
        assertThat(AccountValidator.validateName("\u0000\u0007\u202E", emptySet()))
            .isEqualTo(NameValidation.Invalid(ValidationCode.EMPTY))
    }

    @Test
    fun `T-VAL-04 length limits count code points and keep ZWJ emoji`() {
        val one = "A"
        val thirtyTwo = "A".repeat(32)
        val thirtyThree = "A".repeat(33)
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66" // 👨‍👩‍👧‍👦
        assertThat(AccountValidator.validateName(one, emptySet())).isEqualTo(NameValidation.Valid(one))
        assertThat(AccountValidator.validateName(thirtyTwo, emptySet())).isEqualTo(NameValidation.Valid(thirtyTwo))
        assertThat(AccountValidator.validateName(thirtyThree, emptySet()))
            .isEqualTo(NameValidation.Invalid(ValidationCode.TOO_LONG))
        assertThat(Texts.codePointLength(family)).isEqualTo(7)
        assertThat(AccountValidator.validateName(family, emptySet())).isEqualTo(NameValidation.Valid(family))
    }

    @Test
    fun `T-VAL-05 controls and bidi are stripped newlines become spaces`() {
        assertThat(AccountValidator.validateName("Tim Studio\u202E", emptySet()))
            .isEqualTo(NameValidation.Valid("Tim Studio"))
        assertThat(AccountValidator.validateName("Tim\u0007 Studio\u2066", emptySet()))
            .isEqualTo(NameValidation.Valid("Tim Studio"))
        assertThat(AccountValidator.validateName("Stu\ndio", emptySet()))
            .isEqualTo(NameValidation.Valid("Stu dio"))
        assertThat(AccountValidator.validateName("\u200E\u202C\u2069", emptySet()))
            .isEqualTo(NameValidation.Invalid(ValidationCode.EMPTY))
    }

    @Test
    fun `T-VAL-06 taken comparison is case-insensitive after NFC`() {
        val taken = setOf(AccountValidator.nameKey("Studio"), AccountValidator.nameKey("É"))
        assertThat(AccountValidator.validateName("studio", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
        assertThat(AccountValidator.validateName("STUDIO", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
        assertThat(AccountValidator.validateName("é", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
        assertThat(AccountValidator.validateName("e\u0301", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
    }

    @Test
    fun `T-VAL-07 group and account names share one namespace`() {
        // GroupNameValidator is the same rule set; the taken set is built from both tables in tests of use cases.
        val taken = setOf(AccountValidator.nameKey("Tim Riset"), AccountValidator.nameKey("Grup A"))
        assertThat(GroupNameValidator.validate("grup a", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
        assertThat(AccountValidator.validateName("tim riset", taken)).isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
    }

    @Test
    fun `T-VAL-08 own name is excluded from taken for rename`() {
        val taken = setOf(AccountValidator.nameKey("Studio")).toMutableSet()
        taken.remove(AccountValidator.nameKey("Studio"))
        assertThat(AccountValidator.validateName("studio", taken)).isEqualTo(NameValidation.Valid("studio"))
    }

    @Test
    fun `T-VAL-09 blank labels are null`() {
        assertThat(AccountValidator.validateLabel(null)).isEqualTo(LabelValidation.Valid(null))
        assertThat(AccountValidator.validateLabel("")).isEqualTo(LabelValidation.Valid(null))
        assertThat(AccountValidator.validateLabel("   ")).isEqualTo(LabelValidation.Valid(null))
    }

    @Test
    fun `T-VAL-10 label trims enforces 48 code points and turns newline into space`() {
        assertThat(AccountValidator.validateLabel(" kerja@email.com ")).isEqualTo(LabelValidation.Valid("kerja@email.com"))
        val label48 = "x".repeat(48)
        assertThat(AccountValidator.validateLabel(label48)).isEqualTo(LabelValidation.Valid(label48))
        assertThat(AccountValidator.validateLabel("x".repeat(49))).isEqualTo(LabelValidation.Invalid(ValidationCode.TOO_LONG))
        assertThat(AccountValidator.validateLabel("baris\nsatu")).isEqualTo(LabelValidation.Valid("baris satu"))
    }

    @Test
    fun `T-VAL-11 script tags are stored literally with controls removed`() {
        val raw = "<script>alert(1)</script>\u0001"
        assertThat(AccountValidator.validateLabel(raw))
            .isEqualTo(LabelValidation.Valid("<script>alert(1)</script>"))
    }

    @Test
    fun `T-VAL-12 unicode names and combining marks are NFC normalized`() {
        assertThat(AccountValidator.validateName("中文", emptySet())).isEqualTo(NameValidation.Valid("中文"))
        assertThat(AccountValidator.validateName("العربية", emptySet())).isEqualTo(NameValidation.Valid("العربية"))
        assertThat(AccountValidator.validateName("हिन्दी", emptySet())).isEqualTo(NameValidation.Valid("हिन्दी"))
        assertThat(AccountValidator.validateName("e\u0301", emptySet())).isEqualTo(NameValidation.Valid("é"))
        // Truncation never splits a surrogate pair.
        val emoji = "\uD83D\uDE00".repeat(40)
        val cut = Texts.truncateCodePoints(emoji, 5)
        assertThat(Texts.codePointLength(cut)).isEqualTo(5)
        assertThat(cut).isEqualTo("\uD83D\uDE00".repeat(5))
    }

    @Test
    fun `T-VAL-13 group name validator shares rules and cross-namespace taken set`() {
        val taken = setOf(AccountValidator.nameKey("Tim Riset"))
        assertThat(GroupNameValidator.validate("  Tim   Riset ", taken))
            .isEqualTo(NameValidation.Invalid(ValidationCode.TAKEN))
        assertThat(GroupNameValidator.validate("Tim Riset", emptySet())).isEqualTo(NameValidation.Valid("Tim Riset"))
        assertThat(GroupNameValidator.validate("x".repeat(33), emptySet()))
            .isEqualTo(NameValidation.Invalid(ValidationCode.TOO_LONG))
    }

    @Test
    fun `T-VAL-14 placeholder skips taken Muse variants`() {
        val taken = setOf("Muse", "Muse 2", "muse 3").map { AccountValidator.nameKey(it) }.toSet()
        assertThat(NameSuggester.placeholder(taken)).isEqualTo("Muse 4")
        assertThat(NameSuggester.placeholder(emptySet())).isEqualTo("Muse")
        assertThat(NameSuggester.placeholder(setOf("muse"))).isEqualTo("Muse 2")
    }

    @Test
    fun `T-VAL-15 avatar keys parse with fallback`() {
        AvatarKey.ALL.forEach { key ->
            val parsed = AvatarKey.parse(key.id)
            assertThat(parsed.key).isEqualTo(key)
            assertThat(parsed.valid).isTrue()
        }
        assertThat(AvatarKey.ALL).hasSize(6)
        listOf(null, "", "Indigo", "rainbow", "indigo ").forEach { raw ->
            val parsed = AvatarKey.parse(raw)
            assertThat(parsed.key).isEqualTo(AvatarKey.INDIGO)
            assertThat(parsed.valid).isFalse()
        }
    }

    @Test
    fun `T-VAL-16 unique name appends suffix and keeps 32 code point limit`() {
        assertThat(NameSuggester.unique("Kerja", emptySet())).isEqualTo("Kerja")
        assertThat(NameSuggester.unique("Kerja", setOf("kerja"))).isEqualTo("Kerja 2")
        assertThat(NameSuggester.unique("Kerja", setOf("kerja", "kerja 2"))).isEqualTo("Kerja 3")
        val base32 = "K".repeat(32)
        val taken = setOf(AccountValidator.nameKey(base32))
        val result = NameSuggester.unique(base32, taken)
        assertThat(Texts.codePointLength(result)).isAtMost(32)
        assertThat(result).endsWith(" 2")
        assertThat(result).isEqualTo("K".repeat(30) + " 2")
        assertThat(NameSuggester.unique("   ", emptySet())).isEqualTo("Muse")
    }

    @Test
    fun `monogram picks first grapheme and handles emoji and empty`() {
        assertThat(Monogram.from("studio")).isEqualTo("S")
        assertThat(Monogram.from("  ")).isEqualTo("?")
        assertThat(Monogram.from("éclair")).isEqualTo("É")
        assertThat(Monogram.from("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66 Keluarga"))
            .isEqualTo("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66")
    }

    @Test
    fun `texts cleanText truncates without splitting surrogate pairs and strips bidi`() {
        val raw = "  halo\u202E  dunia \u0007 " + "x".repeat(50)
        val out = Texts.cleanText(raw, 12)
        assertThat(Texts.codePointLength(out)).isEqualTo(12)
        assertThat(out).startsWith("halo dunia ")
        assertThat(out).doesNotContain("\u202E")
        assertThat(Texts.truncateCodePoints("abc", 0)).isEmpty()
        assertThat(Texts.truncateCodePoints("\uD83D\uDE00\uD83D\uDE00", 1)).isEqualTo("\uD83D\uDE00")
    }

    @Test
    fun `lang from handles unknown and null`() {
        assertThat(Lang.from("en")).isEqualTo(Lang.EN)
        assertThat(Lang.from("EN")).isEqualTo(Lang.EN)
        assertThat(Lang.from("id")).isEqualTo(Lang.ID)
        assertThat(Lang.from("fr")).isEqualTo(Lang.ID)
        assertThat(Lang.from(null)).isEqualTo(Lang.ID)
    }

    // ------------------------------------------------------------------ T-I18N
    @Test
    fun `T-I18N-01 tokens null hides chip and zero is plural in English`() {
        assertThat(TokenFormatter.format(null, Lang.ID)).isNull()
        assertThat(TokenFormatter.format(null, Lang.EN)).isNull()
        assertThat(TokenFormatter.format(0, Lang.ID)).isEqualTo("0 token")
        assertThat(TokenFormatter.format(0, Lang.EN)).isEqualTo("0 tokens")
    }

    @Test
    fun `T-I18N-02 singular and plural tokens`() {
        assertThat(TokenFormatter.format(1, Lang.ID)).isEqualTo("1 token")
        assertThat(TokenFormatter.format(1, Lang.EN)).isEqualTo("1 token")
        assertThat(TokenFormatter.format(480, Lang.ID)).isEqualTo("480 token")
        assertThat(TokenFormatter.format(480, Lang.EN)).isEqualTo("480 tokens")
        assertThat(TokenFormatter.format(715, Lang.ID)).isEqualTo("715 token")
        assertThat(TokenFormatter.format(715, Lang.EN)).isEqualTo("715 tokens")
    }

    @Test
    fun `T-I18N-03 thousands separators follow language`() {
        assertThat(TokenFormatter.format(1275, Lang.ID)).isEqualTo("1.275 token")
        assertThat(TokenFormatter.format(1275, Lang.EN)).isEqualTo("1,275 tokens")
        assertThat(TokenFormatter.format(1_000_000, Lang.ID)).isEqualTo("1.000.000 token")
        assertThat(TokenFormatter.format(1_000_000, Lang.EN)).isEqualTo("1,000,000 tokens")
        assertThat(TokenFormatter.format(999, Lang.ID)).isEqualTo("999 token")
        assertThat(TokenFormatter.groupThousands(-1234567, '.')).isEqualTo("-1.234.567")
    }

    @Test
    fun `T-I18N-03b token formatter handles Long balances above Int range`() {
        // Muse top-up balances are 25 * units: 159,718,222 units = 29% used of 4B → 3.99B left.
        assertThat(TokenFormatter.format(3_992_955_550L, Lang.ID)).isEqualTo("3.992.955.550 token")
        assertThat(TokenFormatter.format(3_992_955_550L, Lang.EN)).isEqualTo("3,992,955,550 tokens")
        assertThat(TokenFormatter.format(Int.MAX_VALUE.toLong() + 1L, Lang.ID)).isEqualTo("2.147.483.648 token")
        assertThat(TokenFormatter.format(4_000_000_000L, Lang.EN)).isEqualTo("4,000,000,000 tokens")
        assertThat(TokenFormatter.format(1_000_000_000_000L, Lang.ID)).isEqualTo("1.000.000.000.000 token")
        assertThat(ToastTemplates.groupInfoLine(2, 3_992_955_550L, Lang.ID))
            .isEqualTo("Grup · 2 akun · 3.992.955.550 token")
        assertThat(ToastTemplates.groupInfoLine(1, 4_000_000_000L, Lang.EN))
            .isEqualTo("Group · 1 account · 4,000,000,000 tokens")
    }

    @Test
    fun `T-I18N-03c compact token formatter uses million and billion units`() {
        assertThat(TokenFormatter.formatCompact(null, Lang.ID)).isNull()
        assertThat(TokenFormatter.formatCompact(0, Lang.ID)).isEqualTo("0")
        assertThat(TokenFormatter.formatCompact(480, Lang.ID)).isEqualTo("480")
        assertThat(TokenFormatter.formatCompact(1_275, Lang.ID)).isEqualTo("1.275")
        assertThat(TokenFormatter.formatCompact(1_275, Lang.EN)).isEqualTo("1,275")
        assertThat(TokenFormatter.formatCompact(1_000_000, Lang.ID)).isEqualTo("1M")
        assertThat(TokenFormatter.formatCompact(1_000_000, Lang.EN)).isEqualTo("1M")
        assertThat(TokenFormatter.formatCompact(1_500_000, Lang.ID)).isEqualTo("1,5M")
        assertThat(TokenFormatter.formatCompact(1_500_000, Lang.EN)).isEqualTo("1.5M")
        assertThat(TokenFormatter.formatCompact(482_428_325, Lang.ID)).isEqualTo("482,43M")
        assertThat(TokenFormatter.formatCompact(482_428_325, Lang.EN)).isEqualTo("482.43M")
        assertThat(TokenFormatter.formatCompact(964_040_975, Lang.ID)).isEqualTo("964,04M")
        assertThat(TokenFormatter.formatCompact(1_000_000_000, Lang.ID)).isEqualTo("1B")
        assertThat(TokenFormatter.formatCompact(3_992_955_550L, Lang.ID)).isEqualTo("3,99B")
        assertThat(TokenFormatter.formatCompact(3_992_955_550L, Lang.EN)).isEqualTo("3.99B")
        assertThat(TokenFormatter.formatCompact(4_000_000_000L, Lang.EN)).isEqualTo("4B")
        assertThat(TokenFormatter.formatCompact(999_999_999L, Lang.ID)).isEqualTo("1B")
        assertThat(TokenFormatter.formatCompact(-1_250_000, Lang.EN)).isEqualTo("-1.25M")
    }

    @Test
    fun `T-I18N-05 plural labels and group summary`() {
        assertThat(ToastTemplates.ofAccounts(0, Lang.ID)).isEqualTo("0 akun")
        assertThat(ToastTemplates.ofAccounts(1, Lang.ID)).isEqualTo("1 akun")
        assertThat(ToastTemplates.ofAccounts(2, Lang.ID)).isEqualTo("2 akun")
        assertThat(ToastTemplates.ofAccounts(0, Lang.EN)).isEqualTo("0 accounts")
        assertThat(ToastTemplates.ofAccounts(1, Lang.EN)).isEqualTo("1 account")
        assertThat(ToastTemplates.ofAccounts(2, Lang.EN)).isEqualTo("2 accounts")
        assertThat(ToastTemplates.selected(1, Lang.ID)).isEqualTo("1 dipilih")
        assertThat(ToastTemplates.selected(1, Lang.EN)).isEqualTo("1 selected")
        assertThat(ToastTemplates.selected(12, Lang.EN)).isEqualTo("12 selected")
        assertThat(ToastTemplates.ofAccountsFrom(1, Lang.ID)).isEqualTo("dari 1 akun")
        assertThat(ToastTemplates.ofAccountsFrom(1, Lang.EN)).isEqualTo("of 1 account")
        assertThat(ToastTemplates.ofAccountsFrom(3, Lang.EN)).isEqualTo("of 3 accounts")
        assertThat(ToastTemplates.groupInfoLine(3, 480, Lang.ID)).isEqualTo("Grup · 3 akun · 480 token")
        assertThat(ToastTemplates.groupInfoLine(3, 480, Lang.EN)).isEqualTo("Group · 3 accounts · 480 tokens")
        assertThat(ToastTemplates.groupInfoLine(1, null, Lang.EN)).isEqualTo("Group · 1 account")
        assertThat(ToastTemplates.groupInfoLine(2, null, Lang.ID)).isEqualTo("Grup · 2 akun")
        assertThat(ToastTemplates.newCount(2, Lang.ID)).isEqualTo("2 baru")
        assertThat(ToastTemplates.newCount(2, Lang.EN)).isEqualTo("2 new")
    }

    private val zone: ZoneId = ZoneId.of("Asia/Jakarta")

    private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `T-I18N-06 recent same day and yesterday`() {
        val now = millis(2026, 12, 29, 10, 0)
        assertThat(RelativeTimeFormatter.format(now - 30_000, now, Lang.ID, zone)).isEqualTo("Baru saja")
        assertThat(RelativeTimeFormatter.format(now - 30_000, now, Lang.EN, zone)).isEqualTo("Just now")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 29, 9, 41), now, Lang.ID, zone)).isEqualTo("09.41")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 28, 22, 15), now, Lang.ID, zone)).isEqualTo("Kemarin")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 28, 22, 15), now, Lang.EN, zone)).isEqualTo("Yesterday")
    }

    @Test
    fun `T-I18N-07 days ago short date and other year`() {
        val now = millis(2026, 12, 29, 10, 0)
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 27, 10, 0), now, Lang.ID, zone)).isEqualTo("2 hari lalu")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 27, 10, 0), now, Lang.EN, zone)).isEqualTo("2 days ago")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 22, 10, 0), now, Lang.ID, zone)).isEqualTo("7 hari lalu")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 21, 10, 0), now, Lang.ID, zone)).isEqualTo("21 Des")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 21, 10, 0), now, Lang.EN, zone)).isEqualTo("Dec 21")
        assertThat(RelativeTimeFormatter.format(millis(2025, 12, 21, 10, 0), now, Lang.ID, zone)).isEqualTo("21 Des 2025")
        assertThat(RelativeTimeFormatter.format(millis(2025, 12, 21, 10, 0), now, Lang.EN, zone)).isEqualTo("Dec 21, 2025")
        assertThat(RelativeTimeFormatter.format(millis(2026, 9, 3, 10, 0), now, Lang.ID, zone)).isEqualTo("3 Sep")
    }

    @Test
    fun `T-I18N-08 midnight boundary uses local calendar`() {
        val now = millis(2026, 12, 29, 0, 1) // 00:01 local
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 28, 23, 59), now, Lang.ID, zone)).isEqualTo("Kemarin")
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 29, 0, 0, 30), now, Lang.ID, zone)).isEqualTo("Baru saja")
        val sameDay = millis(2026, 12, 29, 0, 1) + 5 * 60_000L
        assertThat(RelativeTimeFormatter.format(millis(2026, 12, 29, 0, 0, 10), sameDay, Lang.ID, zone)).isEqualTo("00.00")
    }

    @Test
    fun `T-I18N-09 future and null instants`() {
        val now = millis(2026, 12, 29, 10, 0)
        assertThat(RelativeTimeFormatter.format(now + 60_000, now, Lang.ID, zone)).isEqualTo("Baru saja")
        assertThat(RelativeTimeFormatter.format(now + 60_000, now, Lang.EN, zone)).isEqualTo("Just now")
        assertThat(RelativeTimeFormatter.format(null, now, Lang.ID, zone)).isEmpty()
        assertThat(RelativeTimeFormatter.format(null, now, Lang.EN, zone)).isEmpty()
    }

    @Test
    fun `T-I18N-10 yesterday is calendar based not 24 hours`() {
        val now = millis(2026, 12, 29, 23, 30)
        // 25 hours ago = 22:30 two calendar days ago? No: 29th 23:30 minus 25h = 28th 22:30 → yesterday.
        assertThat(RelativeTimeFormatter.format(now - 25 * 3_600_000L, now, Lang.ID, zone)).isEqualTo("Kemarin")
        // 47 hours ago = 28th 00:30 → still yesterday.
        assertThat(RelativeTimeFormatter.format(now - 47 * 3_600_000L, now, Lang.ID, zone)).isEqualTo("Kemarin")
        // 48 hours ago = 27th 23:30 → two days ago.
        assertThat(RelativeTimeFormatter.format(now - 48 * 3_600_000L, now, Lang.ID, zone)).isEqualTo("2 hari lalu")
    }

    @Test
    fun `T-I18N-11 file size formatter`() {
        assertThat(FileSizeFormatter.format(512, Lang.ID)).isEqualTo("512 B")
        assertThat(FileSizeFormatter.format(0, Lang.ID)).isEqualTo("0 B")
        assertThat(FileSizeFormatter.format(18432, Lang.ID)).isEqualTo("18 KB")
        assertThat(FileSizeFormatter.format(1_572_864, Lang.ID)).isEqualTo("1,5 MB")
        assertThat(FileSizeFormatter.format(1_572_864, Lang.EN)).isEqualTo("1.5 MB")
        assertThat(FileSizeFormatter.format(18L * 1024 * 1024, Lang.ID)).isEqualTo("18 MB")
        assertThat(FileSizeFormatter.format(1024L * 1024 * 1024, Lang.ID)).isEqualTo("1 GB")
        assertThat(FileSizeFormatter.format(10L * 1024 * 1024, Lang.EN)).isEqualTo("10 MB")
        assertThat(FileSizeFormatter.format(-5, Lang.ID)).isEqualTo("0 B")
    }

    @Test
    fun `T-I18N-12 toast templates singular and plural in both languages`() {
        assertThat(ToastTemplates.render(ToastKey.GROUP_DELETED, listOf("1"), Lang.ID)).isEqualTo("Grup dihapus · 1 akun kembali")
        assertThat(ToastTemplates.render(ToastKey.GROUP_DELETED, listOf("2"), Lang.EN)).isEqualTo("Group deleted · 2 accounts back")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNT_DELETED, listOf("Studio"), Lang.ID)).isEqualTo("Studio dihapus")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNTS_DELETED, listOf("2"), Lang.ID)).isEqualTo("2 akun dihapus")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNT_DELETED, listOf("Studio"), Lang.EN)).isEqualTo("Studio deleted")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNTS_DELETED, listOf("2"), Lang.EN)).isEqualTo("2 accounts deleted")
        assertThat(ToastTemplates.render(ToastKey.MEMBER_ADDED, listOf("Bisnis", "Tim Studio"), Lang.ID))
            .isEqualTo("Bisnis ditambahkan ke Tim Studio")
        assertThat(ToastTemplates.render(ToastKey.MEMBERS_ADDED, listOf("2", "Tim Studio"), Lang.ID))
            .isEqualTo("2 akun ditambahkan ke Tim Studio")
        assertThat(ToastTemplates.render(ToastKey.MEMBER_ADDED, listOf("Bisnis", "Tim Studio"), Lang.EN))
            .isEqualTo("Bisnis added to Tim Studio")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNT_PINNED, listOf("Muse"), Lang.ID)).isEqualTo("Muse disematkan ke atas")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNT_PINNED, listOf("Muse"), Lang.EN)).isEqualTo("Muse pinned to top")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNTS_PINNED, listOf("2"), Lang.EN)).isEqualTo("2 accounts pinned to top")
        assertThat(ToastTemplates.render(ToastKey.ACCOUNTS_UNPINNED, listOf("2"), Lang.EN)).isEqualTo("2 accounts unpinned")
        assertThat(ToastTemplates.render(ToastKey.GROUP_CREATED, listOf("Tim"), Lang.ID)).isEqualTo("Grup Tim dibuat")
        assertThat(ToastTemplates.render(ToastKey.GROUP_CREATED, listOf("Tim"), Lang.EN)).isEqualTo("Group Tim created")
        assertThat(UiText.Plain("Halo", "Hello").resolve(Lang.EN)).isEqualTo("Hello")
        assertThat(UiText.Template(ToastKey.ACCOUNT_ADDED, listOf("Muse")).resolve(Lang.ID)).isEqualTo("Muse ditambahkan ke Beranda")
    }
}
