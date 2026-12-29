package id.musemulti.app.domain.undo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.ToastKey
import id.musemulti.app.core.UiText
import id.musemulti.app.data.ActionGate
import id.musemulti.app.domain.HomeItem
import id.musemulti.app.domain.HomeModel
import id.musemulti.app.testutil.L1Env
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * L1 - remaining UndoManager / undo flows (T-UND-11..18): fresh manager, undo of pin / move / create-group /
 * add-members / delete-group, timer-vs-undo race, finalize exceptions and concurrent offer/undo serialization.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UndoManagerAndFlowsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun newEnv(undoScope: TestScope? = null, undoWindowMs: Long = 60_000L): L1Env =
        L1Env(context, File(tmp.newFolder(), "muse_prefs.preferences_pb"), undoScope = undoScope, undoWindowMs = undoWindowMs)

    private fun <T> AppResult<T>.ok(): T {
        assertThat(this).isInstanceOf(AppResult.Success::class.java)
        return (this as AppResult.Success).value
    }

    private fun AppResult<*>.err(): AppError {
        assertThat(this).isInstanceOf(AppResult.Failure::class.java)
        return (this as AppResult.Failure).error
    }

    private fun homeIds(model: HomeModel): List<String> = model.items.map {
        when (it) {
            is HomeItem.Account -> it.account.id
            is HomeItem.Group -> "group:" + it.summary.id
        }
    }

    private val msg = UiText.Template(ToastKey.ACCOUNT_PINNED, listOf("X"))

    // =================================================================== T-UND-11
    @Test
    fun `T-UND-11 new UndoManager without an offer has an empty slot and ignores undo and dismiss`() = runTest {
        val gate = ActionGate()
        val logs = mutableListOf<String>()
        // Simulates a process restart: the slot is in-memory only, so no offer survives.
        val manager = UndoManager(gate, backgroundScope, ttlMs = 5_000L, log = SafeLog { tag, text -> logs += "$tag:$text" })

        assertThat(manager.current.value).isNull()
        assertThat(manager.undo(1L).err()).isEqualTo(AppError.NotFound)
        assertThat(manager.undo(42L).err()).isEqualTo(AppError.NotFound)
        manager.dismiss() // no offer: no-op, no exception
        manager.dismiss()
        assertThat(manager.current.value).isNull()
        assertThat(logs).isEmpty()

        // The slot is usable again and the TTL applies to the new offer only.
        val offer = manager.offer(UndoCommand("Noop", undoAction = { AppResult.Success(Unit) }), msg)
        assertThat(manager.current.value).isEqualTo(offer)
        assertThat(manager.undo(offer.id)).isEqualTo(AppResult.Success(Unit))
        assertThat(manager.current.value).isNull()
    }

    // =================================================================== T-UND-12
    @Test
    fun `T-UND-12 undo toggle pin restores every pin index including null and skips missing accounts`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 5, pin = null)
            env.seedAccount("b", name = "B", order = 9, pin = 3)
            env.seedAccount("c", name = "C", order = 1, pin = 0)
            env.seedAccount("d", name = "D", order = 2, pin = null)

            // PIN on a mixed selection: only unpinned accounts get a new pin, pinned ones keep theirs.
            val pinOffer = env.togglePin.invoke(listOf("a", "b")).ok()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isEqualTo(0)
            env.undoManager.undo(pinOffer.id).ok()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull() // NULL restored exactly
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isEqualTo(0)
            assertThat(env.db.accountDao().getById("d")!!.pinIndex).isNull()

            // UNPIN on an all-pinned selection, then undo restores the old pin indexes.
            val unpinOffer = env.togglePin.invoke(listOf("c", "b")).ok()
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
            env.undoManager.undo(unpinOffer.id).ok()
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isEqualTo(0)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(3)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()

            // An account deleted before undo is skipped; the others are still restored.
            val offer2 = env.togglePin.invoke(listOf("a", "d")).ok()
            // Both are unpinned, so they are pinned in home order: d (order 2) before a (order 5).
            assertThat(env.db.accountDao().getById("d")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(5)
            env.db.accountDao().deleteById("a")
            env.undoManager.undo(offer2.id).ok() // no crash
            assertThat(env.db.accountDao().getById("a")).isNull()
            assertThat(env.db.accountDao().getById("d")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("c")!!.pinIndex).isEqualTo(0)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isEqualTo(3)
        } finally {
            env.close()
        }
    }

    // =================================================================== T-UND-13
    @Test
    fun `T-UND-13 undo move removes memberships restores pins and order and returns accounts home`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g", name = "Tim", order = 0)
            env.seedAccount("a", name = "A", order = 5, pin = 2)
            env.seedAccount("b", name = "B", order = 3, pin = null, isNew = true)
            env.seedAccount("c", name = "C", order = 7, pin = 0)

            val offer = env.moveAccounts.invoke(listOf("a", "b"), "g").ok()
            // Pinned a is placed first, then b by orderIndex.
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.position).isEqualTo(0)
            assertThat(env.db.groupMemberDao().getByAccount("b")!!.position).isEqualTo(1)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
            assertThat(homeIds(env.observeHome.invoke(Lang.ID, "").first())).containsExactly("c", "group:g").inOrder()

            env.undoManager.undo(offer.id).ok()

            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.groupMemberDao().getByAccount("b")).isNull()
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            val a = env.db.accountDao().getById("a")!!
            val b = env.db.accountDao().getById("b")!!
            assertThat(a.pinIndex).isEqualTo(2)
            assertThat(a.orderIndex).isEqualTo(5)
            assertThat(b.pinIndex).isNull()
            assertThat(b.orderIndex).isEqualTo(3)
            assertThat(b.isNew).isTrue()
            // Back on Home in the original order: pinned c (0), pinned a (2), the (now empty) group, then unpinned b (3).
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(homeIds(home)).containsExactly("c", "a", "group:g", "b").inOrder()
            assertThat((home.items[1] as HomeItem.Account).pinned).isTrue()
            assertThat((home.items[3] as HomeItem.Account).pinned).isFalse()
            assertThat(home.allGroups.single().memberCount).isEqualTo(0)
            assertThat(env.observeGroupDetail.invoke("g", Lang.ID).first()!!.summary.members).isEmpty()
        } finally {
            env.close()
        }
    }

    // =================================================================== T-UND-14
    @Test
    fun `T-UND-14 undo create group removes group and memberships restores member positions and returns them home`() = runTest {
        val env = newEnv()
        try {
            env.seedAccount("a", name = "A", order = 1, pin = 0)
            env.seedAccount("b", name = "B", order = 2, pin = null)
            env.seedAccount("c", name = "C", order = 3, pin = null)

            val offer = env.createGroup.invoke("Tim Studio", listOf("a", "b")).ok()
            val group = env.db.groupDao().getAll().single()
            assertThat(group.name).isEqualTo("Tim Studio")
            assertThat(env.db.groupMemberDao().getByGroup(group.id).map { it.accountId }).containsExactly("a", "b").inOrder()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()
            assertThat(homeIds(env.observeHome.invoke(Lang.ID, "").first())).containsExactly("group:${group.id}", "c").inOrder()

            env.undoManager.undo(offer.id).ok()

            assertThat(env.db.groupDao().getAll()).isEmpty()
            assertThat(env.db.groupMemberDao().getAll()).isEmpty()
            val a = env.db.accountDao().getById("a")!!
            val b = env.db.accountDao().getById("b")!!
            val c = env.db.accountDao().getById("c")!!
            assertThat(a.pinIndex).isEqualTo(0)
            assertThat(a.orderIndex).isEqualTo(1)
            assertThat(b.pinIndex).isNull()
            assertThat(b.orderIndex).isEqualTo(2)
            assertThat(c.pinIndex).isNull()
            assertThat(c.orderIndex).isEqualTo(3)
            // Members are back on Home in their original order.
            val home = env.observeHome.invoke(Lang.ID, "").first()
            assertThat(homeIds(home)).containsExactly("a", "b", "c").inOrder()
            assertThat((home.items[0] as HomeItem.Account).pinned).isTrue()
        } finally {
            env.close()
        }
    }

    // =================================================================== T-UND-15
    @Test
    fun `T-UND-15 undo add members releases only the added ids and leaves other groups untouched`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Tim", order = 0)
            env.seedGroup("g2", name = "Bisnis", order = 1)
            env.seedAccount("m", name = "M", order = 0, pin = 4)
            env.seedMember("m", "g2", 0) // already grouped elsewhere
            env.seedAccount("a", name = "A", order = 4, pin = 1)
            env.seedAccount("b", name = "B", order = 2, pin = null, isNew = true)
            env.seedAccount("loose", name = "Loose", order = 9, pin = 0)

            val offer = env.addMembers.invoke("g1", listOf("a", "b")).ok()
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.groupId).isEqualTo("g1")
            assertThat(env.db.groupMemberDao().getByAccount("a")!!.position).isEqualTo(0) // pinned first
            assertThat(env.db.groupMemberDao().getByAccount("b")!!.position).isEqualTo(1)
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isNull()

            env.undoManager.undo(offer.id).ok()

            assertThat(env.db.groupMemberDao().getByAccount("a")).isNull()
            assertThat(env.db.groupMemberDao().getByAccount("b")).isNull()
            assertThat(env.db.groupMemberDao().getByGroup("g1")).isEmpty()
            assertThat(env.db.accountDao().getById("a")!!.pinIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("a")!!.orderIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("b")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("b")!!.orderIndex).isEqualTo(2)
            assertThat(env.db.accountDao().getById("b")!!.isNew).isTrue()
            // The member of the other group is untouched (membership, position, pin).
            val other = env.db.groupMemberDao().getByAccount("m")!!
            assertThat(other.groupId).isEqualTo("g2")
            assertThat(other.position).isEqualTo(0)
            assertThat(env.db.groupMemberDao().getByGroup("g2")).hasSize(1)
            assertThat(env.db.accountDao().getById("m")!!.pinIndex).isEqualTo(4)
            assertThat(env.db.accountDao().getById("loose")!!.pinIndex).isEqualTo(0)
        } finally {
            env.close()
        }
    }

    // =================================================================== T-UND-16
    @Test
    fun `T-UND-16 undo delete group restores group order memberships positions and member pins and orders`() = runTest {
        val env = newEnv()
        try {
            env.seedGroup("g1", name = "Tim", order = 5)
            env.seedGroup("g2", name = "Lain", order = 2)
            env.seedAccount("m1", name = "M1", order = -3, pin = 2)
            env.seedAccount("m2", name = "M2", order = -4, pin = null)
            env.seedAccount("x", name = "X", order = 1, pin = 0)
            env.seedMember("m1", "g1", 0)
            env.seedMember("m2", "g1", 1)

            val offer = env.deleteGroup.invoke("g1").ok()
            assertThat(env.db.groupDao().getById("g1")).isNull()
            assertThat(env.db.groupMemberDao().getByGroup("g1")).isEmpty()
            // After delete: released members sit before the minimum order of all other accounts (x = 1).
            assertThat(env.db.accountDao().getById("m1")!!.orderIndex).isEqualTo(-1)
            assertThat(env.db.accountDao().getById("m2")!!.orderIndex).isEqualTo(0)
            assertThat(env.db.accountDao().getById("m1")!!.pinIndex).isNull()
            assertThat(env.db.accountDao().getById("m2")!!.pinIndex).isNull()

            env.undoManager.undo(offer.id).ok()

            val g1 = env.db.groupDao().getById("g1")!!
            assertThat(g1.name).isEqualTo("Tim")
            assertThat(g1.nameKey).isEqualTo("tim")
            assertThat(g1.orderIndex).isEqualTo(5)
            val memberships = env.db.groupMemberDao().getByGroup("g1")
            assertThat(memberships.map { it.accountId to it.position }).containsExactly("m1" to 0, "m2" to 1).inOrder()
            val m1 = env.db.accountDao().getById("m1")!!
            val m2 = env.db.accountDao().getById("m2")!!
            assertThat(m1.orderIndex).isEqualTo(-3)
            assertThat(m1.pinIndex).isEqualTo(2)
            assertThat(m2.orderIndex).isEqualTo(-4)
            assertThat(m2.pinIndex).isNull()
            // Other group and account were never touched.
            assertThat(env.db.groupDao().getById("g2")!!.orderIndex).isEqualTo(2)
            assertThat(env.db.accountDao().getById("x")!!.orderIndex).isEqualTo(1)
            assertThat(env.db.accountDao().getById("x")!!.pinIndex).isEqualTo(0)
            assertThat(homeIds(env.observeHome.invoke(Lang.ID, "").first())).containsExactly("x", "group:g2", "group:g1").inOrder()
        } finally {
            env.close()
        }
    }

    // =================================================================== T-UND-17
    @Test
    fun `T-UND-17 finalize exception is caught and logged once leaving the slot clean`() = runTest {
        val logs = mutableListOf<String>()
        val gate = ActionGate()
        val manager = UndoManager(gate, backgroundScope, ttlMs = 5_000L, log = SafeLog { tag, text -> logs += "$tag:$text" })
        var finishes = 0
        val offer = manager.offer(
            UndoCommand(
                label = "Boom",
                undoAction = { AppResult.Failure(AppError.Unexpected("nope")) },
                finish = {
                    finishes++
                    throw IllegalStateException("finish failed with SECRET detail")
                },
            ),
            msg,
        )
        assertThat(manager.current.value).isEqualTo(offer)

        // Let the TTL elapse: the timer finalizes and the exception from finish() is swallowed + logged safely.
        advanceTimeBy(5_000L)
        runCurrent()

        assertThat(manager.current.value).isNull()
        assertThat(finishes).isEqualTo(1)
        assertThat(logs).hasSize(1)
        assertThat(logs.single()).contains("Finalize failed: IllegalStateException")
        assertThat(logs.single()).doesNotContain("SECRET")
        // Slot is clean: undo/dismiss do not re-finalize, and a new offer can be made.
        assertThat(manager.undo(offer.id).err()).isEqualTo(AppError.NotFound)
        manager.dismiss()
        assertThat(finishes).isEqualTo(1)

        // Undo failure path also finalizes once even if finish() throws.
        val failingOffer = manager.offer(
            UndoCommand(
                label = "UndoFails",
                undoAction = { throw IllegalStateException("undo crashed") },
                finish = { finishes++; throw RuntimeException("finish crashed too") },
            ),
            msg,
        )
        val res = manager.undo(failingOffer.id)
        assertThat(res).isEqualTo(AppResult.Failure(AppError.Unexpected("IllegalStateException")))
        assertThat(finishes).isEqualTo(2)
        assertThat(manager.current.value).isNull()
        manager.dismiss()
        assertThat(finishes).isEqualTo(2)
        // Both failures were logged (undo crash + finalize crash), without exception messages.
        assertThat(logs.any { it.contains("Undo failed: IllegalStateException") }).isTrue()
        assertThat(logs.count { it.contains("Finalize failed: RuntimeException") }).isEqualTo(1)
        assertThat(logs.joinToString()).doesNotContain("crashed")

        // New offer works after the failed undo.
        val next = manager.offer(UndoCommand("Next", undoAction = { AppResult.Success(Unit) }), msg)
        assertThat(manager.current.value).isEqualTo(next)
        assertThat(manager.undo(next.id)).isEqualTo(AppResult.Success(Unit))
    }

    @Test
    fun `T-UND-17 timer and undo racing at the ttl boundary take effect exactly once`() = runTest {
        val gate = ActionGate()
        val manager = UndoManager(gate, backgroundScope, ttlMs = 5_000L)
        var undos = 0
        var finishes = 0
        val offer = manager.offer(
            UndoCommand("Race", undoAction = { undos++; AppResult.Success(Unit) }, finish = { finishes++ }),
            msg,
        )

        // Move the virtual clock to the exact TTL without running the timer task yet, so the timer and the
        // undo call are both runnable at the same time and must be serialized by ActionGate.
        advanceTimeBy(5_000L)
        val undoJob = async { manager.undo(offer.id) }
        runCurrent()
        val res = undoJob.await()

        if (undos == 1) {
            assertThat(finishes).isEqualTo(0)
            assertThat(res).isEqualTo(AppResult.Success(Unit))
        } else {
            assertThat(undos).isEqualTo(0)
            assertThat(finishes).isEqualTo(1)
            assertThat(res.err()).isEqualTo(AppError.NotFound)
        }
        assertThat(undos + finishes).isEqualTo(1) // exactly one side took effect
        assertThat(manager.current.value).isNull()
        // Late calls never double-finalize or re-run the undo.
        assertThat(manager.undo(offer.id).err()).isEqualTo(AppError.NotFound)
        manager.dismiss()
        assertThat(undos + finishes).isEqualTo(1)
    }

    // =================================================================== T-UND-18
    @Test
    fun `T-UND-18 concurrent offer and undo are serialized by ActionGate with a consistent result`() = runTest {
        val gate = ActionGate()
        val manager = UndoManager(gate, backgroundScope, ttlMs = 60_000L)
        val undone = mutableListOf<String>()
        val finished = mutableListOf<String>()
        fun cmd(label: String) = UndoCommand(
            label = label,
            undoAction = { undone += label; AppResult.Success(Unit) },
            finish = { finished += label },
        )

        val offerA = manager.offer(cmd("A"), msg)

        // Offer B and undo A race. In both possible orders B ends up active and A is either undone or finalized once.
        val round1 = withTimeout(5_000) {
            awaitAll(
                async { manager.offer(cmd("B"), msg) as UndoOffer },
                async { manager.undo(offerA.id) },
            )
        }
        val offerB = round1[0] as UndoOffer
        val undoA = round1[1] as AppResult<Unit>
        assertThat(manager.current.value).isEqualTo(offerB)
        assertThat((undone + finished).count { it == "A" }).isEqualTo(1)
        if ("A" in undone) {
            assertThat(finished).doesNotContain("A")
            assertThat(undoA).isEqualTo(AppResult.Success(Unit))
        } else {
            assertThat(undone).doesNotContain("A")
            assertThat(finished).containsExactly("A")
            assertThat(undoA.err()).isEqualTo(AppError.NotFound)
        }

        // Offer C and undo B race. C ends up active; B is undone or finalized exactly once; no deadlock.
        val round2 = withTimeout(5_000) {
            awaitAll(
                async { manager.offer(cmd("C"), msg) as UndoOffer },
                async { manager.undo(offerB.id) },
            )
        }
        val offerC = round2[0] as UndoOffer
        val undoB = round2[1] as AppResult<Unit>
        assertThat(manager.current.value).isEqualTo(offerC)
        assertThat((undone + finished).count { it == "B" }).isEqualTo(1)
        if ("B" in undone) {
            assertThat(finished).doesNotContain("B")
            assertThat(undoB).isEqualTo(AppResult.Success(Unit))
        } else {
            assertThat(finished).contains("B")
            assertThat(undoB.err()).isEqualTo(AppError.NotFound)
        }
        // A was never touched again and the final offer can still be undone cleanly.
        assertThat((undone + finished).count { it == "A" }).isEqualTo(1)
        assertThat(manager.undo(offerC.id)).isEqualTo(AppResult.Success(Unit))
        assertThat(undone).contains("C")
        assertThat(manager.current.value).isNull()
        assertThat(finished).doesNotContain("C")
    }
}
