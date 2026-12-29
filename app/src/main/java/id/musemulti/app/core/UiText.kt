package id.musemulti.app.core

/** Localizable UI text: either a fixed bilingual pair or a plural-aware template. */
sealed interface UiText {
    data class Plain(val id: String, val en: String) : UiText

    data class Template(val key: ToastKey, val args: List<String> = emptyList()) : UiText

    fun resolve(lang: Lang): String = when (this) {
        is Plain -> if (lang == Lang.EN) en else id
        is Template -> ToastTemplates.render(key, args, lang)
    }
}

enum class ToastKey {
    ACCOUNT_DELETED,
    ACCOUNTS_DELETED,
    ACCOUNT_PINNED,
    ACCOUNTS_PINNED,
    ACCOUNT_UNPINNED,
    ACCOUNTS_UNPINNED,
    ACCOUNT_MOVED,
    ACCOUNTS_MOVED,
    MEMBER_ADDED,
    MEMBERS_ADDED,
    GROUP_CREATED,
    GROUP_DELETED,
    ACCOUNT_ADDED,
    ACCOUNT_ADDED_TO_GROUP,
}

object ToastTemplates {
    fun render(key: ToastKey, args: List<String>, lang: Lang): String {
        val en = lang == Lang.EN
        fun a(i: Int): String = args.getOrElse(i) { "" }
        return when (key) {
            ToastKey.ACCOUNT_DELETED -> if (en) "${a(0)} deleted" else "${a(0)} dihapus"
            ToastKey.ACCOUNTS_DELETED -> if (en) "${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} deleted" else "${a(0)} akun dihapus"
            ToastKey.ACCOUNT_PINNED -> if (en) "${a(0)} pinned to top" else "${a(0)} disematkan ke atas"
            ToastKey.ACCOUNTS_PINNED -> if (en) "${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} pinned to top" else "${a(0)} akun disematkan ke atas"
            ToastKey.ACCOUNT_UNPINNED -> if (en) "${a(0)} unpinned" else "${a(0)} dilepas dari pin"
            ToastKey.ACCOUNTS_UNPINNED -> if (en) "${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} unpinned" else "${a(0)} akun dilepas dari pin"
            ToastKey.ACCOUNT_MOVED -> if (en) "${a(0)} moved to ${a(1)}" else "${a(0)} dipindahkan ke ${a(1)}"
            ToastKey.ACCOUNTS_MOVED -> if (en) "${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} moved to ${a(1)}" else "${a(0)} akun dipindahkan ke ${a(1)}"
            ToastKey.MEMBER_ADDED -> if (en) "${a(0)} added to ${a(1)}" else "${a(0)} ditambahkan ke ${a(1)}"
            ToastKey.MEMBERS_ADDED -> if (en) "${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} added to ${a(1)}" else "${a(0)} akun ditambahkan ke ${a(1)}"
            ToastKey.GROUP_CREATED -> if (en) "Group ${a(0)} created" else "Grup ${a(0)} dibuat"
            ToastKey.GROUP_DELETED -> if (en) {
                "Group deleted · ${a(0)} ${pluralAccount(a(0).toIntOrNull() ?: 0, en)} back"
            } else {
                "Grup dihapus · ${a(0)} akun kembali"
            }
            ToastKey.ACCOUNT_ADDED -> if (en) "${a(0)} added to Home" else "${a(0)} ditambahkan ke Beranda"
            ToastKey.ACCOUNT_ADDED_TO_GROUP -> if (en) "${a(0)} added to ${a(1)}" else "${a(0)} ditambahkan ke ${a(1)}"
        }
    }

    private fun pluralAccount(n: Int, en: Boolean): String = if (en) (if (n == 1) "account" else "accounts") else "akun"

    /** "N selected" / "N dipilih" etc. used by toasts and labels. */
    fun selected(n: Int, lang: Lang): String =
        if (lang == Lang.EN) "$n selected" else "$n dipilih"

    fun ofAccounts(n: Int, lang: Lang): String =
        if (lang == Lang.EN) "$n ${if (n == 1) "account" else "accounts"}" else "$n akun"

    fun ofAccountsFrom(n: Int, lang: Lang): String =
        if (lang == Lang.EN) "of $n ${if (n == 1) "account" else "accounts"}" else "dari $n akun"

    fun newCount(n: Int, lang: Lang): String = if (lang == Lang.EN) "$n new" else "$n baru"

    fun groupInfoLine(memberCount: Int, tokens: Long?, lang: Lang): String {
        val base = if (lang == Lang.EN) {
            "Group · $memberCount ${if (memberCount == 1) "account" else "accounts"}"
        } else {
            "Grup · $memberCount akun"
        }
        if (tokens == null) return base
        return "$base · ${TokenFormatter.format(tokens, lang)}"
    }
}
