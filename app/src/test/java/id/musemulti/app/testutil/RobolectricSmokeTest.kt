package id.musemulti.app.testutil

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** L1 feasibility probe: Robolectric + in-memory Room. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RobolectricSmokeTest {
    @Test
    fun roomWorksUnderRobolectric(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            db.accountDao().insert(
                AccountEntity(id = "a1", name = "Studio", profileName = "muse_a1", createdAt = 1, updatedAt = 1, orderIndex = 0),
            )
            assertThat(db.accountDao().getById("a1")!!.name).isEqualTo("Studio")
        } finally {
            db.close()
        }
    }
}
