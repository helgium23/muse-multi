package id.musemulti.app.domain.usecase

import id.musemulti.app.core.Lang
import id.musemulti.app.domain.HomeItem
import java.text.Normalizer
import java.util.Locale

/**
 * Pure home search (§3 contract): case- and diacritic-insensitive match on account name/label,
 * group name and group member names. A member match surfaces its group item. Empty query = all.
 */
object SearchAccountsUseCase {
    private val COMBINING = Regex("\\p{M}+")

    fun fold(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return COMBINING.replace(nfd, "").lowercase(Locale.ROOT).trim()
    }

    fun filter(items: List<HomeItem>, query: String, lang: Lang = Lang.ID): List<HomeItem> {
        val q = fold(query)
        if (q.isEmpty()) return items
        return items.filter { item ->
            when (item) {
                is HomeItem.Account -> matchesAccount(q, item.account.name, item.account.label)
                is HomeItem.Group -> {
                    val s = item.summary
                    fold(s.name).contains(q) ||
                        s.members.any { fold(it.name).contains(q) || fold(if (lang == Lang.ID) it.label else it.label).contains(q) }
                }
            }
        }
    }

    private fun matchesAccount(q: String, name: String, label: String?): Boolean =
        fold(name).contains(q) || fold(label).contains(q)
}
