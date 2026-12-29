package id.musemulti.app.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** L0 - pure updater helpers: VersionPolicy (T-UPD-MAN-08..11) and DownloadNaming (T-UPD-DL-01..03). */
class UpdateModelsTest {
    private fun manifest(
        versionCode: Int = 5,
        mandatory: Boolean = false,
        minSupported: Int = 1,
    ) = UpdateManifest(
        schema = 1,
        versionCode = versionCode,
        versionName = "1.$versionCode.0",
        apkUrl = "https://github.com/example/muse-multi/releases/download/v1/app.apk",
        sha256 = "a".repeat(64),
        sizeBytes = 2048L,
        mandatory = mandatory,
        minSupportedVersionCode = minSupported,
        publishedAt = "2026-12-29T10:00:00Z",
        changelog = listOf("Item"),
    )

    // ------------------------------------------------------------------ VersionPolicy
    @Test
    fun `T-UPD-MAN-08 versionCode equal or lower than current is up to date`() {
        assertThat(VersionPolicy.evaluate(manifest(versionCode = 5), currentVersionCode = 5))
            .isEqualTo(VersionDecision.UpToDate)
        assertThat(VersionPolicy.evaluate(manifest(versionCode = 4), currentVersionCode = 5))
            .isEqualTo(VersionDecision.UpToDate)
        assertThat(VersionPolicy.evaluate(manifest(versionCode = 1), currentVersionCode = 99))
            .isEqualTo(VersionDecision.UpToDate)
        // UpToDate even when mandatory flags are set: the device is already at that version.
        assertThat(VersionPolicy.evaluate(manifest(versionCode = 5, mandatory = true, minSupported = 5), currentVersionCode = 5))
            .isEqualTo(VersionDecision.UpToDate)
    }

    @Test
    fun `T-UPD-MAN-09 newer versionCode is available with effectiveMandatory from flags`() {
        val optional = VersionPolicy.evaluate(manifest(versionCode = 6, mandatory = false, minSupported = 1), currentVersionCode = 5)
        assertThat(optional).isInstanceOf(VersionDecision.Available::class.java)
        optional as VersionDecision.Available
        assertThat(optional.manifest.versionCode).isEqualTo(6)
        assertThat(optional.effectiveMandatory).isFalse()

        val mandatory = VersionPolicy.evaluate(manifest(versionCode = 6, mandatory = true, minSupported = 1), currentVersionCode = 5) as VersionDecision.Available
        assertThat(mandatory.effectiveMandatory).isTrue()
        assertThat(mandatory.manifest.mandatory).isTrue()
    }

    @Test
    fun `T-UPD-MAN-10 minSupportedVersionCode above current forces mandatory`() {
        // minSupported > current => forced, even when mandatory=false.
        val forced = VersionPolicy.evaluate(manifest(versionCode = 7, mandatory = false, minSupported = 6), currentVersionCode = 5) as VersionDecision.Available
        assertThat(forced.effectiveMandatory).isTrue()
        assertThat(forced.manifest.mandatory).isFalse()

        // minSupported == current is still supported => not forced by minSupported.
        val supported = VersionPolicy.evaluate(manifest(versionCode = 7, mandatory = false, minSupported = 5), currentVersionCode = 5) as VersionDecision.Available
        assertThat(supported.effectiveMandatory).isFalse()

        // minSupported == current + 1 == versionCode (T-UPD-MAN-11) => valid + mandatory.
        val boundary = VersionPolicy.evaluate(manifest(versionCode = 6, mandatory = false, minSupported = 6), currentVersionCode = 5) as VersionDecision.Available
        assertThat(boundary.effectiveMandatory).isTrue()
    }

    @Test
    fun `T-UPD-MAN-11 minSupported equals versionCode equal to current plus one is valid and mandatory`() {
        val m = manifest(versionCode = 6, mandatory = false, minSupported = 6)
        val decision = VersionPolicy.evaluate(m, currentVersionCode = 5) as VersionDecision.Available
        assertThat(decision.effectiveMandatory).isTrue()
        // Same manifest, current one step lower: forced.
        assertThat((VersionPolicy.evaluate(m, currentVersionCode = 4) as VersionDecision.Available).effectiveMandatory).isTrue()
        // current two steps lower: minSupported (6) > current (4) => forced.
        // Current version == minSupported: not forced by the minSupported rule.
        assertThat((VersionPolicy.evaluate(manifest(versionCode = 8, minSupported = 6), currentVersionCode = 6) as VersionDecision.Available).effectiveMandatory).isFalse()
    }

    // ------------------------------------------------------------------ DownloadNaming
    @Test
    fun `T-UPD-DL-01 fileName and partName follow the naming scheme`() {
        assertThat(DownloadNaming.fileName(3)).isEqualTo("muse-multi-3.apk")
        assertThat(DownloadNaming.partName(3)).isEqualTo("muse-multi-3.apk.part")
        assertThat(DownloadNaming.fileName(1)).isEqualTo("muse-multi-1.apk")
        assertThat(DownloadNaming.fileName(42)).isEqualTo("muse-multi-42.apk")
    }

    @Test
    fun `T-UPD-DL-02 fileName rejects zero negative and has no path separators`() {
        for (bad in listOf(0, -1, Int.MIN_VALUE)) {
            val failed = runCatching { DownloadNaming.fileName(bad) }.isFailure
            assertThat(failed).isTrue()
            assertThat(runCatching { DownloadNaming.partName(bad) }.isFailure).isTrue()
        }
        for (ok in listOf(1, 2, 1000, Int.MAX_VALUE)) {
            val name = DownloadNaming.fileName(ok)
            assertThat(name).doesNotContain("/")
            assertThat(name).doesNotContain("\\")
            assertThat(name).doesNotContain("..")
            assertThat(name).matches("^muse-multi-\\d+\\.apk$")
            assertThat(DownloadNaming.partName(ok)).isEqualTo("$name.part")
        }
    }

    @Test
    fun `T-UPD-DL-03 fileName supports the largest positive versionCode without overflow`() {
        assertThat(DownloadNaming.fileName(2_147_483_647)).isEqualTo("muse-multi-2147483647.apk")
        assertThat(DownloadNaming.partName(2_147_483_647)).isEqualTo("muse-multi-2147483647.apk.part")
    }

    @Test
    fun `parseVersion accepts only canonical apk names`() {
        assertThat(DownloadNaming.parseVersion("muse-multi-3.apk")).isEqualTo(3)
        assertThat(DownloadNaming.parseVersion("muse-multi-2147483647.apk")).isEqualTo(2_147_483_647)
        assertThat(DownloadNaming.parseVersion("muse-multi-3.apk.part")).isNull()
        assertThat(DownloadNaming.parseVersion("muse-multi-0.apk")).isEqualTo(0) // parsed; cleanup compares <= current
        assertThat(DownloadNaming.parseVersion("muse-multi--1.apk")).isNull()
        assertThat(DownloadNaming.parseVersion("muse-multi-99999999999.apk")).isNull() // Int overflow => null
        assertThat(DownloadNaming.parseVersion("muse-multi-3.APK")).isNull()
        assertThat(DownloadNaming.parseVersion("prefix-muse-multi-3.apk")).isNull()
        assertThat(DownloadNaming.parseVersion("muse-multi-3.apk.apk")).isNull()
        assertThat(DownloadNaming.parseVersion("../muse-multi-3.apk")).isNull()
    }
}
