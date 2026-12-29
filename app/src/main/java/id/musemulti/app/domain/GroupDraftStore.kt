package id.musemulti.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory draft of a group being created (members collected from Pick Accounts and Login).
 * Scoped to the app process; cleared when the group is created or the Create Group screen leaves.
 */
class GroupDraftStore {
    private val _members = MutableStateFlow<List<String>>(emptyList())
    val members: StateFlow<List<String>> = _members.asStateFlow()

    fun add(accountId: String) {
        if (accountId !in _members.value) _members.value = _members.value + accountId
    }

    fun remove(accountId: String) {
        _members.value = _members.value.filterNot { it == accountId }
    }

    fun clear() {
        _members.value = emptyList()
    }
}
