package id.musemulti.app.domain

import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.Lang
import id.musemulti.app.core.ToastTemplates
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.GroupEntity
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.domain.usecase.SearchAccountsUseCase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** L0 — pure domain projections, selection policy, search, draft store, login registry (T-SEL/T-ACC/T-GRP). */
class DomainPureTest {
    private val now = ZonedDateTime.of(2026, 12, 29, 10, 0, 0, 0, ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli()

    private fun acc(
        id: String,
        name: String = id,
        order: Int = 0,
        pin: Int? = null,
        state: String = SessionStates.ACTIVE,
        tokens: Long? = null,
        unread: Int = 0,
        label: String? = null,
        preview: String? = null,
        previewAt: Long? = null,
        isNew: Boolean = false,
    ) = AccountEntity(
        id = id,
        name = name,
        label = label,
        profileName = "muse_$id",
        sessionState = state,
        tokens = tokens,
        unreadCount = unread,
        isNew = isNew,
        previewText = preview,
        previewAt = previewAt,
        createdAt = 0,
        updatedAt = 0,
        orderIndex = order,
        pinIndex = pin,
    )

    private fun group(id: String, name: String, order: Int = 0) =
        GroupEntity(id = id, name = name, nameKey = name.lowercase(), createdAt = 0, updatedAt = 0, orderIndex = order)

    private fun member(accountId: String, groupId: String, position: Int) =
        GroupMemberEntity(accountId = accountId, groupId = groupId, position = position, joinedAt = 0)

    private fun perm(
        id: String,
        accountId: String,
        action: String = "Kirim email",
        summary: String? = "Kirim laporan ke Bos",
        requestedAt: Long = now - 60_000,
    ) = PendingPermissionEntity(
        id = id,
        accountId = accountId,
        action = action,
        summary = summary,
        recipient = "bos@contoh.com",
        subject = "Laporan",
        bodyPreview = "Halo",
        requestedAt = requestedAt,
    )

    // ------------------------------------------------------------------ T-SEL
    @Test
    fun `T-SEL-01 empty selection has no actions`() {
        val s = SelectionPolicy.compute(emptyList(), listOf(acc("a")))
        assertThat(s).isEqualTo(SelectionState())
        assertThat(s.canDelete).isFalse()
        assertThat(s.canMove).isFalse()
        assertThat(s.pinAction).isEqualTo(PinAction.NONE)
    }

    @Test
    fun `T-SEL-02 one unpinned account can delete move and pin`() {
        val s = SelectionPolicy.compute(listOf("a"), listOf(acc("a")))
        assertThat(s.count).isEqualTo(1)
        assertThat(s.canDelete).isTrue()
        assertThat(s.canMove).isTrue()
        assertThat(s.pinAction).isEqualTo(PinAction.PIN)
        assertThat(s.allPinned).isFalse()
    }

    @Test
    fun `T-SEL-03 one pinned account offers unpin`() {
        val s = SelectionPolicy.compute(listOf("a"), listOf(acc("a", pin = 0)))
        assertThat(s.pinAction).isEqualTo(PinAction.UNPIN)
        assertThat(s.allPinned).isTrue()
    }

    @Test
    fun `T-SEL-04 mixed pinned and unpinned offers pin`() {
        val accounts = listOf(acc("a", pin = 0), acc("b"), acc("c", pin = 1))
        assertThat(SelectionPolicy.compute(listOf("a", "b"), accounts).pinAction).isEqualTo(PinAction.PIN)
        assertThat(SelectionPolicy.compute(listOf("a", "b", "c"), accounts).pinAction).isEqualTo(PinAction.PIN)
    }

    @Test
    fun `T-SEL-05 all selected pinned offers unpin`() {
        val accounts = listOf(acc("a", pin = 0), acc("b", pin = 1), acc("c"))
        val s = SelectionPolicy.compute(listOf("a", "b"), accounts)
        assertThat(s.pinAction).isEqualTo(PinAction.UNPIN)
        assertThat(s.allPinned).isTrue()
        assertThat(s.count).isEqualTo(2)
    }

    @Test
    fun `T-SEL-06 foreign and group ids are ignored`() {
        val home = listOf(acc("a"), acc("b"))
        val s = SelectionPolicy.compute(listOf("group:g1", "ghost", "a"), home)
        assertThat(s.count).isEqualTo(1)
        assertThat(s.pinAction).isEqualTo(PinAction.PIN)
        val onlyForeign = SelectionPolicy.compute(listOf("g1", "ghost"), home)
        assertThat(onlyForeign).isEqualTo(SelectionState())
    }

    @Test
    fun `T-SEL-07 grouped account ids are ignored because they are not home items`() {
        // Home list excludes group members; selecting a member id alone yields the empty state.
        val home = listOf(acc("a"), acc("b"))
        val s = SelectionPolicy.compute(listOf("member-in-group"), home)
        assertThat(s.count).isEqualTo(0)
        assertThat(s.canDelete).isFalse()
        assertThat(s.pinAction).isEqualTo(PinAction.NONE)
    }

    @Test
    fun `T-SEL-08 selection order and duplicates do not change state`() {
        val accounts = listOf(acc("a", pin = 0), acc("b"), acc("c", pin = 2))
        val s1 = SelectionPolicy.compute(listOf("b", "a", "c"), accounts)
        val s2 = SelectionPolicy.compute(listOf("c", "a", "b", "a", "c"), accounts)
        assertThat(s1).isEqualTo(s2)
        assertThat(s1.count).isEqualTo(3)
        assertThat(s1.pinAction).isEqualTo(PinAction.PIN)
    }

    @Test
    fun `T-SEL-10 selected label in both languages`() {
        assertThat(ToastTemplates.selected(12, Lang.ID)).isEqualTo("12 dipilih")
        assertThat(ToastTemplates.selected(12, Lang.EN)).isEqualTo("12 selected")
    }

    // ------------------------------------------------------------------ Search (T-ACC-22..24)
    private fun homeItems(lang: Lang = Lang.ID): List<HomeItem> {
        val accounts = listOf(
            acc("a1", name = "Kerja", label = "kerja@email.com", order = 2, unread = 2, preview = "Halo", previewAt = now - 60_000),
            acc("a2", name = "Café", order = 3),
            acc("a3", name = "Studio", order = 4),
            acc("m1", name = "Riset A", order = 0, unread = 1, preview = "Rapat", previewAt = now - 120_000),
            acc("m2", name = "Riset B", order = 1),
        )
        val groups = listOf(group("g1", "Tim Riset", 0))
        val members = listOf(member("m1", "g1", 0), member("m2", "g1", 1))
        return Projections.buildHomeItems(accounts, groups, members, emptyList(), lang, now).first
    }

    @Test
    fun `T-ACC-22 search empty query returns all and matches account name and label`() {
        val items = homeItems()
        assertThat(SearchAccountsUseCase.filter(items, "", Lang.ID)).isEqualTo(items)
        assertThat(SearchAccountsUseCase.filter(items, "   ", Lang.ID)).isEqualTo(items)
        val found = SearchAccountsUseCase.filter(items, "kerj", Lang.ID)
        assertThat(found).hasSize(1)
        assertThat((found[0] as HomeItem.Account).account.id).isEqualTo("a1")
        // Label match: "kerja@email.com".
        val byLabel = SearchAccountsUseCase.filter(items, "@email", Lang.ID)
        assertThat(byLabel.map { (it as HomeItem.Account).account.id }).containsExactly("a1")
        // Account name match "Kerja".
        assertThat(SearchAccountsUseCase.filter(items, "KERJA", Lang.ID)).hasSize(1)
    }

    @Test
    fun `T-ACC-23 search matches group name and member names without listing members separately`() {
        val items = homeItems()
        val byGroup = SearchAccountsUseCase.filter(items, "tim riset", Lang.ID)
        assertThat(byGroup).hasSize(1)
        assertThat(byGroup[0]).isInstanceOf(HomeItem.Group::class.java)
        // Member name match surfaces its group item, not a standalone account item.
        val byMember = SearchAccountsUseCase.filter(items, "riset a", Lang.ID)
        assertThat(byMember).hasSize(1)
        assertThat((byMember[0] as HomeItem.Group).summary.id).isEqualTo("g1")
        val bySecondMember = SearchAccountsUseCase.filter(items, "riset b", Lang.ID)
        assertThat(bySecondMember).hasSize(1)
        assertThat((bySecondMember[0] as HomeItem.Group).summary.id).isEqualTo("g1")
    }

    @Test
    fun `T-ACC-24 search ignores diacritics and returns empty when nothing matches`() {
        val items = homeItems()
        val found = SearchAccountsUseCase.filter(items, "cafe", Lang.ID)
        assertThat(found).hasSize(1)
        assertThat((found[0] as HomeItem.Account).account.id).isEqualTo("a2")
        // Reverse direction: accented query finds unaccented name.
        val accounts = listOf(HomeItem.Account(acc("x", name = "Cafe"), pinned = false))
        assertThat(SearchAccountsUseCase.filter(accounts, "café", Lang.ID)).hasSize(1)
        assertThat(SearchAccountsUseCase.filter(items, "tidak-ada-xyz", Lang.ID)).isEmpty()
        assertThat(SearchAccountsUseCase.fold("  Café  ")).isEqualTo("cafe")
        assertThat(SearchAccountsUseCase.fold(null)).isEmpty()
        // Home order is preserved after filtering.
        val ordered = SearchAccountsUseCase.filter(items, "riset", Lang.ID)
        assertThat(ordered.map { (it as HomeItem.Group).summary.id }).containsExactly("g1")
        val all = SearchAccountsUseCase.filter(items, "", Lang.ID)
        val kinds = all.map { if (it is HomeItem.Group) "group" else "account:${(it as HomeItem.Account).account.id}" }
        assertThat(kinds).containsExactly("group", "account:a1", "account:a2", "account:a3").inOrder()
    }

    @Test
    fun `search folds labels inside groups for the active language`() {
        val accounts = listOf(
            acc("m1", name = "Satu", label = "satu@email.com"),
            acc("m2", name = "Dua", label = "dua@email.com"),
        )
        val groups = listOf(group("g", "Tim"))
        val members = listOf(member("m1", "g", 0), member("m2", "g", 1))
        val items = Projections.buildHomeItems(accounts, groups, members, emptyList(), Lang.EN, now).first
        assertThat(SearchAccountsUseCase.filter(items, "dua@", Lang.EN)).hasSize(1)
    }

    // ------------------------------------------------------------------ T-ACC-25/27, T-GRP-21..24
    @Test
    fun `T-ACC-25 home order pinned then groups then other accounts excluding group members`() {
        val accounts = listOf(
            acc("other1", order = 5, unread = 1),
            acc("pinB", order = 1, pin = 3),
            acc("groupMember1", order = -5, unread = 4),
            acc("other2", order = 10),
            acc("pinA", order = 9, pin = 1),
            acc("groupMember2", order = 2),
        )
        val groups = listOf(group("gB", "Grup B", order = 2), group("gA", "Grup A", order = 1))
        val members = listOf(member("groupMember1", "gA", 0), member("groupMember2", "gA", 1))
        val (items, summaries) = Projections.buildHomeItems(accounts, groups, members, emptyList(), Lang.ID, now)
        val ids = items.map {
            when (it) {
                is HomeItem.Account -> "acc:${it.account.id}:${if (it.pinned) "pinned" else "plain"}"
                is HomeItem.Group -> "grp:${it.summary.id}"
            }
        }
        assertThat(ids).containsExactly(
            "acc:pinA:pinned",
            "acc:pinB:pinned",
            "grp:gA",
            "grp:gB",
            "acc:other1:plain",
            "acc:other2:plain",
        ).inOrder()
        // Group members never appear as standalone home items and pinned accounts are not duplicated.
        assertThat(items.filterIsInstance<HomeItem.Account>().map { it.account.id })
            .containsExactly("pinA", "pinB", "other1", "other2")
        assertThat(summaries.map { it.id }).containsExactly("gA", "gB").inOrder()
        // Tie-break by id when orderIndex matches.
        val tie = listOf(acc("b", order = 1), acc("a", order = 1))
        val tieItems = Projections.buildHomeItems(tie, emptyList(), emptyList(), emptyList(), Lang.ID, now).first
        assertThat(tieItems.map { (it as HomeItem.Account).account.id }).containsExactly("a", "b").inOrder()
        // Pinned tie-break falls back to orderIndex.
        val pinTie = listOf(acc("late", order = 5, pin = 0), acc("early", order = 1, pin = 0))
        val pinItems = Projections.buildHomeItems(pinTie, emptyList(), emptyList(), emptyList(), Lang.ID, now).first
        assertThat(pinItems.map { (it as HomeItem.Account).account.id }).containsExactly("early", "late").inOrder()
    }

    @Test
    fun `T-ACC-27 unread total counts active accounts only including group members`() {
        val accounts = listOf(
            acc("a", order = 0, unread = 3, tokens = 100),
            acc("expired", order = 1, state = SessionStates.NEEDS_LOGIN, unread = 9),
            acc("pending", order = 2, state = SessionStates.PENDING_LOGIN, unread = 5),
            acc("m1", order = -1, unread = 4, tokens = 50),
        )
        val groups = listOf(group("g", "Tim", 0))
        val members = listOf(member("m1", "g", 0))
        val (items, summaries) = Projections.buildHomeItems(accounts, groups, members, emptyList(), Lang.ID, now)
        assertThat(Projections.unreadTotal(items)).isEqualTo(7)
        assertThat(summaries[0].unreadTotal).isEqualTo(4)
        assertThat(summaries[0].totalTokens).isEqualTo(50)
        assertThat(summaries[0].tokenAccountCount).isEqualTo(1)
        // Account preview fallbacks.
        val expiredRow = Projections.accountRow(accounts[1], null, Lang.ID, now)
        assertThat(expiredRow.expired).isTrue()
        assertThat(expiredRow.text).isEqualTo("Sesi berakhir — masuk lagi untuk lanjut.")
        assertThat(expiredRow.unread).isEqualTo(0)
        assertThat(Projections.accountRow(accounts[1], null, Lang.EN, now).text).isEqualTo("Session expired — sign in again.")
        // Active account without preview text falls back to "session active".
        val activeRow = Projections.accountRow(acc("x", preview = "   "), null, Lang.EN, now)
        assertThat(activeRow.expired).isFalse()
        assertThat(activeRow.text).isEqualTo("Session active · ready for messages.")
        assertThat(activeRow.unread).isEqualTo(0)
        // Unread is clamped to 0..9999 in rows.
        assertThat(Projections.accountRow(acc("big", unread = 50000), null, Lang.ID, now).unread).isEqualTo(9999)
        assertThat(Projections.accountRow(acc("neg", unread = -4), null, Lang.ID, now).unread).isEqualTo(0)
    }

    @Test
    fun `T-GRP-22 group summary tokens only non-null and member count`() {
        val members = listOf(
            acc("m1", name = "A", tokens = 100, unread = 0),
            acc("m2", name = "B", tokens = null, unread = 0),
            acc("m3", name = "C", tokens = 250, unread = 0),
        )
        val s = Projections.groupSummary(group("g", "Tim"), members, emptyMap(), Lang.ID, now)
        assertThat(s.memberCount).isEqualTo(3)
        assertThat(s.totalTokens).isEqualTo(350)
        assertThat(s.tokenAccountCount).isEqualTo(2)
        assertThat(s.hasPendingPermission).isFalse()
        assertThat(s.previewKind).isEqualTo(PreviewKind.READ)
        assertThat(s.previewMemberId).isEqualTo("m1")
        // No member has tokens → null total, zero count.
        val none = Projections.groupSummary(group("g", "Tim"), listOf(acc("m1", tokens = null)), emptyMap(), Lang.ID, now)
        assertThat(none.totalTokens).isNull()
        assertThat(none.tokenAccountCount).isEqualTo(0)
        // Empty group.
        val empty = Projections.groupSummary(group("g", "Tim"), emptyList(), emptyMap(), Lang.ID, now)
        assertThat(empty.memberCount).isEqualTo(0)
        assertThat(empty.previewKind).isEqualTo(PreviewKind.READ)
        assertThat(empty.previewText).isEqualTo("Belum ada anggota.")
        assertThat(Projections.groupSummary(group("g", "Tim"), emptyList(), emptyMap(), Lang.EN, now).previewText)
            .isEqualTo("No members yet.")
        assertThat(empty.totalTokens).isNull()
        assertThat(empty.unreadTotal).isEqualTo(0)
        assertThat(empty.previewMemberId).isNull()
        assertThat(empty.timeText).isEmpty()
        // Token plural formatting in the row helper (ID vs EN).
        assertThat(ToastTemplates.groupInfoLine(3, 480, Lang.ID)).isEqualTo("Grup · 3 akun · 480 token")
        assertThat(ToastTemplates.groupInfoLine(3, 480, Lang.EN)).isEqualTo("Group · 3 accounts · 480 tokens")
    }

    @Test
    fun `T-GRP-22b group summary sums Long balances beyond Int range`() {
        val members = listOf(
            acc("m1", name = "A", tokens = 3_992_955_550L, unread = 0),
            acc("m2", name = "B", tokens = 4_000_000_000L, unread = 0),
            acc("m3", name = "C", tokens = null, unread = 0),
        )
        val s = Projections.groupSummary(group("g", "Tim"), members, emptyMap(), Lang.ID, now)
        assertThat(s.totalTokens).isEqualTo(7_992_955_550L)
        assertThat(s.tokenAccountCount).isEqualTo(2)
        assertThat(s.memberCount).isEqualTo(3)
    }

    @Test
    fun `T-GRP-23 group preview rule permission then unread then first member`() {
        val g = group("g", "Tim")
        // 1) Member 1 has pending permission; member 2 has unread → permission preview wins.
        val members = listOf(
            acc("m1", name = "Satu", order = 0, unread = 0, preview = "tenang", previewAt = now - 300_000),
            acc("m2", name = "Dua", order = 1, unread = 5, preview = "halo", previewAt = now - 60_000),
            acc("m3", name = "Tiga", order = 2, unread = 0, preview = "akhir", previewAt = now - 10_000),
        )
        val perms = mapOf("m2" to listOf(perm("p1", "m2", summary = "Kirim laporan ke Bos", requestedAt = now - 30_000)))
        val s1 = Projections.groupSummary(g, members, perms, Lang.ID, now)
        assertThat(s1.hasPendingPermission).isTrue()
        assertThat(s1.previewKind).isEqualTo(PreviewKind.PERMISSION)
        assertThat(s1.previewMemberId).isEqualTo("m2")
        assertThat(s1.previewMemberName).isEqualTo("Dua")
        assertThat(s1.previewPermissionSummary).isEqualTo("Kirim laporan ke Bos")
        assertThat(s1.previewText).isEqualTo("Dua minta izin · Kirim laporan ke Bos")
        assertThat(s1.previewAt).isEqualTo(now - 60_000) // previewAt belongs to the preview member (m2.previewAt)
        // 2) Two members with permissions → first by position wins.
        val permsTwo = mapOf(
            "m3" to listOf(perm("p3", "m3", summary = "Izin tiga")),
            "m1" to listOf(perm("p1", "m1", summary = "Izin satu")),
        )
        val s2 = Projections.groupSummary(g, members, permsTwo, Lang.EN, now)
        assertThat(s2.previewMemberId).isEqualTo("m1")
        assertThat(s2.previewText).isEqualTo("Satu needs OK · Izin satu")
        // 3) No permission: member 1 has no unread, member 2 has unread → member 2 preview.
        val s3 = Projections.groupSummary(g, members, emptyMap(), Lang.ID, now)
        assertThat(s3.previewKind).isEqualTo(PreviewKind.UNREAD)
        assertThat(s3.previewMemberId).isEqualTo("m2")
        assertThat(s3.previewText).isEqualTo("Dua: halo")
        assertThat(s3.previewAt).isEqualTo(now - 60_000)
        assertThat(s3.timeText).isEqualTo("09.59") // exactly 60 s ago → local HH.mm, not "just now"
        // 4) No permission, no unread → first member by position, its preview text.
        val quiet = listOf(
            acc("q1", name = "Sepi", preview = "tidak ada kabar", previewAt = now - 3 * 60_000),
            acc("q2", name = "Dua", preview = "punya", previewAt = now - 60_000),
        )
        val s4 = Projections.groupSummary(g, quiet, emptyMap(), Lang.ID, now)
        assertThat(s4.previewKind).isEqualTo(PreviewKind.READ)
        assertThat(s4.previewMemberId).isEqualTo("q1")
        assertThat(s4.previewText).isEqualTo("tidak ada kabar")
        assertThat(s4.timeText).isEqualTo("09.57")
        assertThat(s4.previewPermissionSummary).isNull()

        // 5) hasPendingPermission is true if any member has a permission, even if the preview is from someone else.
        val groupPreview = Projections.buildHomeItems(
            accounts = members,
            groups = listOf(g),
            members = listOf(member("m1", "g", 0), member("m2", "g", 1), member("m3", "g", 2)),
            permissions = listOf(perm("p1", "m2")),
            lang = Lang.ID,
            now = now,
        ).second[0]
        assertThat(groupPreview.hasPendingPermission).isTrue()
    }

    @Test
    fun `T-GRP-24 logged out member contributes no unread and preview falls to next member`() {
        val g = group("g", "Tim")
        val members = listOf(
            acc("m1", name = "Satu", state = SessionStates.NEEDS_LOGIN, unread = 9, preview = "lama", previewAt = now - 100_000),
            acc("m2", name = "Dua", unread = 3, preview = "baru", previewAt = now - 50_000),
        )
        val perms = mapOf("m1" to listOf(perm("p1", "m1")))
        // After logout the member's pending permissions are gone (caller deletes them): preview moves to m2.
        val s = Projections.groupSummary(g, members, emptyMap(), Lang.ID, now)
        assertThat(s.unreadTotal).isEqualTo(3)
        assertThat(s.previewKind).isEqualTo(PreviewKind.UNREAD)
        assertThat(s.previewMemberId).isEqualTo("m2")
        assertThat(s.previewText).isEqualTo("Dua: baru")
        // If the only member is expired, preview shows the expired message and unread is zero.
        val onlyExpired = listOf(acc("m1", state = SessionStates.NEEDS_LOGIN, unread = 9, preview = "lama"))
        val s2 = Projections.groupSummary(g, onlyExpired, emptyMap(), Lang.ID, now)
        assertThat(s2.unreadTotal).isEqualTo(0)
        assertThat(s2.previewKind).isEqualTo(PreviewKind.READ)
        assertThat(s2.previewText).isEqualTo("Sesi berakhir — masuk lagi untuk lanjut.")
        assertThat(Projections.groupSummary(g, onlyExpired, emptyMap(), Lang.EN, now).previewText)
            .isEqualTo("Session expired — sign in again.")
        // Permission still shown for an expired member if the row is present (caller should have deleted it).
        val s3 = Projections.groupSummary(g, onlyExpired, perms, Lang.ID, now)
        assertThat(s3.hasPendingPermission).isTrue()
        assertThat(s3.previewKind).isEqualTo(PreviewKind.PERMISSION)
    }

    @Test
    fun `groupSummary orders members as given and permission helper cleans summary`() {
        val p = perm("p", "a", action = "Kirim email", summary = "  ")
        assertThat(Projections.permissionSummary(p)).isEqualTo("Kirim email")
        val long = perm("p", "a", action = "A", summary = "x".repeat(120))
        assertThat(Projections.permissionSummary(long)).hasLength(80)
        val row = Projections.accountRow(acc("a", unread = 4), perm("p", "a", summary = "Kirim laporan"), Lang.EN, now)
        assertThat(row.kind).isEqualTo(PreviewKind.PERMISSION)
        assertThat(row.text).isEqualTo("Permission · Kirim laporan")
        assertThat(row.unread).isEqualTo(4)
        val rowId = Projections.accountRow(acc("a"), perm("p", "a", summary = "Kirim laporan"), Lang.ID, now)
        assertThat(rowId.text).isEqualTo("Minta izin · Kirim laporan")
    }

    // ------------------------------------------------------------------ misc pure classes
    @Test
    fun `group draft store dedupes removes and clears`() {
        val store = GroupDraftStore()
        assertThat(store.members.value).isEmpty()
        store.add("a")
        store.add("b")
        store.add("a")
        assertThat(store.members.value).containsExactly("a", "b").inOrder()
        store.remove("a")
        assertThat(store.members.value).containsExactly("b")
        store.remove("missing")
        assertThat(store.members.value).containsExactly("b")
        store.clear()
        assertThat(store.members.value).isEmpty()
    }

    @Test
    fun `login session registry stores replaces removes and snapshots tickets`(): Unit = runBlocking {
        val registry = LoginSessionRegistry()
        val t1 = LoginTicket("a", "muse_a", LoginMode.NEW_PROFILE, LoginTarget.Home, null, 1L)
        val t2 = LoginTicket("b", "muse_b", LoginMode.QUICK_LOGIN, LoginTarget.Home, "Muse", 2L)
        val t1b = t1.copy(mode = LoginMode.RELOGIN)
        registry.put(t1)
        registry.put(t2)
        assertThat(registry.get("a")).isEqualTo(t1)
        registry.put(t1b)
        assertThat(registry.get("a")).isEqualTo(t1b)
        assertThat(registry.snapshot()).containsExactly("a", t1b, "b", t2)
        assertThat(registry.remove("a")).isEqualTo(t1b)
        assertThat(registry.remove("a")).isNull()
        assertThat(registry.get("a")).isNull()
        assertThat(registry.snapshot()).containsExactly("b", t2)
    }

    @Test
    fun `session state parsing maps unknown values to pending login`() {
        assertThat(SessionState.from(SessionStates.ACTIVE)).isEqualTo(SessionState.ACTIVE)
        assertThat(SessionState.from(SessionStates.NEEDS_LOGIN)).isEqualTo(SessionState.NEEDS_LOGIN)
        assertThat(SessionState.from(SessionStates.PENDING_LOGIN)).isEqualTo(SessionState.PENDING_LOGIN)
        assertThat(SessionState.from("garbage")).isEqualTo(SessionState.PENDING_LOGIN)
        assertThat(SessionState.from("")).isEqualTo(SessionState.PENDING_LOGIN)
        assertThat(acc("x", state = SessionStates.NEEDS_LOGIN).session()).isEqualTo(SessionState.NEEDS_LOGIN)
    }

    @Test
    fun `home item permission uses earliest requested permission`() {
        val accounts = listOf(acc("a", order = 0))
        val perms = listOf(
            perm("p-late", "a", requestedAt = now - 10_000),
            perm("p-early", "a", requestedAt = now - 90_000),
        )
        val items = Projections.buildHomeItems(accounts, emptyList(), emptyList(), perms, Lang.ID, now).first
        val item = items[0] as HomeItem.Account
        assertThat(item.permission!!.id).isEqualTo("p-early")
        assertThat(Projections.unreadTotal(items)).isEqualTo(0)
    }
}
