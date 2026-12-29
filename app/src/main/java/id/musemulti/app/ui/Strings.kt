package id.musemulti.app.ui

import id.musemulti.app.core.Lang
import id.musemulti.app.core.ToastTemplates

/** All UI copy in Indonesian and English (design v1.2 wording where the design defines it). */
class MuseStrings(val lang: Lang) {
    val en: Boolean get() = lang == Lang.EN
    private fun t(id: String, en: String): String = if (this.en) en else id

    // ---------------------------------------------------------------- Global
    val back get() = t("Kembali", "Back")
    val cancel get() = t("Batal", "Cancel")
    val save get() = t("Simpan", "Save")
    val close get() = t("Tutup", "Close")
    val delete get() = t("Hapus", "Delete")
    val undo get() = t("Urungkan", "Undo")
    val retry get() = t("Coba Lagi", "Retry")
    val reload get() = t("Muat ulang", "Reload")
    val continueLabel get() = t("Lanjutkan", "Continue")
    val openSettings get() = t("Buka Pengaturan", "Open Settings")
    val clearSearch get() = t("Hapus pencarian", "Clear search")
    val backspace get() = t("Hapus angka", "Backspace")
    val moreOptions get() = t("Opsi lainnya", "More options")

    // ---------------------------------------------------------------- Home
    val homeTitle get() = t("Muse Saya", "My Muse")
    val add get() = t("Tambah", "Add")
    val section get() = t("Akun & Pesan", "Accounts & Chats")
    val addAccount get() = t("Tambah Akun", "Add Account")
    fun newCount(n: Int) = if (en) "$n new" else "$n baru"
    val permission get() = t("Minta izin", "Permission")
    val pinned get() = t("Disematkan", "Pinned")
    val isNew get() = t("Baru", "New")
    fun nAccounts(n: Int) = if (en) "$n ${if (n == 1) "account" else "accounts"}" else "$n akun"
    fun selected(n: Int) = ToastTemplates.selected(n, lang)
    fun permissionRow(summary: String) = if (en) "Permission · $summary" else "Minta izin · $summary"
    val homeEmptyTitle get() = t("Belum ada akun", "No accounts yet")
    val homeEmptyBody get() = t(
        "Tambahkan akun Muse pertamamu. Tiap akun punya profil terisolasi sendiri.",
        "Add your first Muse account. Each account gets its own isolated profile.",
    )
    val homeEmptyCta get() = t("Login Akun Muse", "Sign in to Muse")
    val sessionExpired get() = t("Sesi berakhir — masuk lagi untuk lanjut.", "Session expired — sign in again.")
    val sessionActive get() = t("Sesi aktif · siap menerima pesan.", "Session active · ready for messages.")
    val signInAgain get() = t("Masuk Lagi", "Sign In Again")

    // ---------------------------------------------------------------- Add sheet / menu sheet
    val loginTitle get() = t("Login Akun Muse", "Sign in to Muse")
    val loginSub get() = t("Masuk dengan akun Meta di situs resmi", "Use your Meta account on the official site")
    val profileTitle get() = t("Profil Kosong", "Empty Profile")
    val profileSub get() = t("Siapkan nama & warna dulu, login nanti", "Set a name & color first, sign in later")
    val groupTitle get() = t("Buat Grup", "Create Group")
    val groupSub get() = t("Kumpulkan beberapa akun dalam satu grup", "Combine several accounts into one group")
    val guideTitle get() = t("Panduan Login", "Sign-in Guide")
    val guideSub get() = t("Cara aman masuk ke akun Muse", "How to sign in to Muse safely")
    val markTitle get() = t("Tandai Akun", "Select Accounts")
    val markSub get() = t("Hapus, sematkan, atau pindah ke grup", "Delete, pin, or move to a group")

    // ---------------------------------------------------------------- Search
    val searchTitle get() = t("Cari", "Search")
    val searchPlaceholder get() = t("Cari akun atau grup", "Search accounts or groups")
    val searchHint get() = t("Cari berdasarkan nama akun, label, atau grup.", "Search by account name, label, or group.")
    fun noResults(q: String) = if (en) "No results for \"$q\"" else "Tidak ada hasil untuk \"$q\""

    // ---------------------------------------------------------------- Create profile
    val createProfileTitle get() = t("Buat Profil", "Create Profile")
    val nameLabel get() = t("Nama profil", "Profile name")
    val namePlaceholder get() = t("Studio", "Studio")
    val labelLabel get() = t("Label (opsional)", "Label (optional)")
    val labelPlaceholder get() = t("contoh: kerja@email.com", "e.g. work@email.com")
    val avatarColorLabel get() = t("Warna avatar", "Avatar color")
    val createProfileCta get() = t("Buat Profil & Lanjut Login", "Create Profile & Sign In")
    val trustNote get() = t(
        "Login aman di situs resmi muse.ai. Sandi tidak pernah disimpan di aplikasi.",
        "Sign in safely on the official muse.ai site. Passwords are never stored in the app.",
    )
    val errNameEmpty get() = t("Nama tidak boleh kosong.", "Name can't be empty.")
    val errNameTooLong get() = t("Nama maksimal 32 karakter.", "Name can be up to 32 characters.")
    val errNameTaken get() = t("Nama sudah dipakai akun atau grup lain.", "That name is already used by another account or group.")
    val errNameInvalid get() = t("Nama tidak valid.", "That name isn't valid.")
    val errLabelTooLong get() = t("Label maksimal 48 karakter.", "Label can be up to 48 characters.")
    val errNoMembers get() = t("Pilih minimal satu anggota.", "Pick at least one member.")
    val errCreateProfileFailed get() = t("Gagal membuat profil. Coba lagi.", "Couldn't create the profile. Try again.")
    val errGroupCreateFailed get() = t("Gagal membuat grup. Coba lagi.", "Couldn't create the group. Try again.")
    val errDeleteGroupFailed get() = t("Gagal menghapus grup. Coba lagi.", "Couldn't delete the group. Try again.")
    val errMoveFailed get() = t("Gagal memindahkan akun ke grup. Coba lagi.", "Couldn't move the accounts to the group. Try again.")
    val errPinFailed get() = t("Gagal memperbarui pin. Coba lagi.", "Couldn't update the pin. Try again.")
    val errDeleteFailed get() = t("Gagal menghapus akun. Coba lagi.", "Couldn't delete the accounts. Try again.")
    val errStartLoginFailed get() = t("Gagal memulai login. Coba lagi.", "Couldn't start sign-in. Try again.")
    val errAddMembersFailed get() = t("Gagal menambahkan anggota. Coba lagi.", "Couldn't add the members. Try again.")
    val errAlreadyInGroup get() = t("Salah satu akun sudah berada di grup lain.", "One of the accounts is already in another group.")
    val errMemberAlreadyGrouped get() = t("Salah satu anggota sudah berada di grup lain.", "One of the members is already in another group.")
    val createProfileHeading get() = t("Profil Muse Baru", "New Muse Profile")
    val createProfileSub get() = t(
        "Beri nama dan warna agar mudah dikenali. Login hanya sekali, di situs resmi Muse.",
        "Give it a name and color so it's easy to spot. Sign in once, on the official Muse site.",
    )
    val stepOfTwo get() = t("Langkah 1 dari 2", "Step 1 of 2")
    val nameHint get() = t("Nama ini hanya tersimpan di perangkatmu.", "This name is stored only on your device.")
    val labelHint get() = t("Sekadar pengingat untukmu, bukan untuk login.", "Just a reminder for you, not for signing in.")
    val trustTitle get() = t("Login aman di situs resmi", "Secure sign-in on the official site")
    val trustBody get() = t(
        "Kamu akan diarahkan ke muse.ai. Aplikasi tidak menyimpan email atau kata sandimu.",
        "You'll be taken to muse.ai. The app doesn't store your email or password.",
    )
    val canChangeLater get() = t("Kamu bisa mengubah nama & warna kapan saja.", "You can change the name & color anytime.")

    // ---------------------------------------------------------------- Login
    val loginScreenTitle get() = t("Login resmi Muse", "Official Muse sign-in")
    val loginHintNew get() = t(
        "Masuk dengan akun Meta di situs resmi muse.ai. Aplikasi tidak meminta atau menyimpan sandi.",
        "Sign in with your Meta account on the official muse.ai site. The app never asks for or stores your password.",
    )
    val loginHintRelogin get() = t(
        "Sesi berakhir. Masuk lagi di situs resmi muse.ai untuk melanjutkan.",
        "Session expired. Sign in again on the official muse.ai site to continue.",
    )
    val loginLoading get() = t("Memuat muse.ai…", "Loading muse.ai…")
    val loginError get() = t("Halaman gagal dimuat. Periksa koneksi lalu coba lagi.", "The page failed to load. Check your connection and try again.")
    val loginManualFallback get() = t("Saya sudah login", "I'm already signed in")
    val loginPopupBlocked get() = t("Popup login diblokir.", "The sign-in popup was blocked.")
    val loginDetecting get() = t("Mendeteksi login…", "Detecting sign-in…")
    val loginCompleteFailed get() = t(
        "Login belum bisa diselesaikan. Coba lagi atau pilih \"Saya sudah login\".",
        "Couldn't finish signing in. Try again or choose \"I'm already signed in\".",
    )
    val loginCancelTitle get() = t("Batalkan login?", "Cancel sign-in?")
    val loginCancelBody get() = t(
        "Akun yang belum selesai login akan dihapus.",
        "The account that hasn't finished signing in will be removed.",
    )
    val loginCancelConfirm get() = t("Batalkan", "Cancel sign-in")
    val loginContinue get() = t("Tetap di sini", "Stay here")

    // ---------------------------------------------------------------- Unsupported
    val unsupportedTitle get() = t("WebView tidak didukung", "WebView not supported")
    val unsupportedBody get() = t(
        "Perangkat ini belum mendukung profil WebView terisolasi (Multi-Profile). Perbarui Android System WebView atau Chrome dari Play Store, lalu coba lagi.",
        "This device doesn't support isolated WebView profiles (Multi-Profile) yet. Update Android System WebView or Chrome from the Play Store, then try again.",
    )
    val unsupportedDetail get() = t("Detail teknis", "Technical details")
    val openPlayStore get() = t("Buka Play Store", "Open Play Store")

    // ---------------------------------------------------------------- Session / chat
    val chatStatusActive get() = t("Sesi aktif · muse.ai", "Session active · muse.ai")
    val chatStatusNeedsLogin get() = t("Sesi berakhir — masuk lagi", "Session expired — sign in again")
    val chatStatusPending get() = t("Menunggu login", "Waiting for sign-in")
    val permissionTitle get() = t("Muse meminta izin", "Muse is asking for permission")
    val permissionSub get() = t("Butuh persetujuanmu sebelum lanjut", "Needs your approval to continue")
    val fieldAction get() = t("Tindakan", "Action")
    val fieldRecipient get() = t("Kepada", "To")
    val fieldSubject get() = t("Subjek", "Subject")
    val fieldBody get() = t("Isi", "Preview")
    val deny get() = t("Tolak", "Deny")
    val allow get() = t("Izinkan", "Allow")
    val responding get() = t("Memproses…", "Working…")
    val privacyNote get() = t("Muse hanya mengirim setelah kamu izinkan.", "Muse only sends after you allow it.")
    val grantedTitle get() = t("Izin diberikan", "Permission granted")
    val deniedTitle get() = t("Izin ditolak", "Permission denied")
    fun grantedSub(detail: String?) = detail?.takeIf { it.isNotBlank() } ?: t("Muse melanjutkan permintaanmu.", "Muse is continuing with your request.")
    fun deniedSub(detail: String?) = detail?.takeIf { it.isNotBlank() } ?: t("Muse tidak mengirim permintaan itu.", "Muse didn't send that request.")
    val composerPlaceholder get() = t("Tulis pesan ke Muse…", "Message Muse…")
    val send get() = t("Kirim", "Send")
    val openSession get() = t("Buka sesi Muse", "Open Muse session")
    val hideSession get() = t("Tutup sesi Muse", "Hide Muse session")
    val openChatInMuse get() = t("Buka percakapan di Muse", "Open chat in Muse")
    val sessionWebTitle get() = t("Sesi Muse", "Muse session")
    val activityStale get() = t("Data mungkin belum terbaru", "Data may be out of date")
    val permissionFailed get() = t(
        "Gagal mengirim jawaban ke Muse. Coba lagi atau buka sesi Muse.",
        "Couldn't send your answer to Muse. Try again or open the Muse session.",
    )
    val permissionAlreadyResolved get() = t("Permintaan ini sudah selesai.", "This request was already resolved.")
    val permissionPageChanged get() = t("Halaman Muse berubah saat memproses. Coba lagi.", "The Muse page changed while answering. Try again.")
    val permissionTimeout get() = t("Muse tidak merespons. Coba lagi.", "Muse didn't respond. Try again.")
    val permissionSessionUnavailable get() = t("Buka sesi Muse dulu untuk menjawab izin.", "Open the Muse session first to answer the permission.")
    val chatEmpty get() = t("Tidak ada permintaan izin atau pesan terbaru.", "No pending permission or recent message.")
    val chatSendFailed get() = t("Pesan belum terkirim. Coba lagi.", "Message wasn't sent. Try again.")
    val chatTooLong get() = t("Pesan maksimal 2000 karakter.", "Message can be up to 2000 characters.")
    val chatUnavailable get() = t("Pesan langsung butuh sesi Muse terbuka.", "Direct messages need the Muse session open.")
    val youLabel get() = t("Kamu", "You")
    val sessionReload get() = t("Muat ulang halaman", "Reload page")

    // ---------------------------------------------------------------- Group
    fun groupInfo(memberCount: Int, tokens: Long?, langCode: Lang = lang) = ToastTemplates.groupInfoLine(memberCount, tokens, langCode)
    val groupInfoNote get() = t("Anggota grup tidak muncul di Beranda.", "Group members don't appear on Home.")
    val addMember get() = t("Tambah Anggota", "Add Member")
    val totalTokensTitle get() = t("Total sisa token", "Total tokens left")
    fun totalTokensSub(tokensText: String, n: Int) = if (en) "$tokensText · from $n ${if (n == 1) "account" else "accounts"}" else "$tokensText · dari $n akun"
    fun tokensFrom(n: Int) = if (en) "from $n ${if (n == 1) "account" else "accounts"}" else "dari $n akun"
    val deleteGroup get() = t("Hapus Grup", "Delete Group")
    fun deleteGroupTitle(name: String) = if (en) "Delete group $name?" else "Hapus grup $name?"
    fun deleteGroupBody(n: Int) = if (en) {
        "$n ${if (n == 1) "account" else "accounts"} will return to Home. You can undo this for 5 seconds."
    } else {
        "$n akun akan kembali ke Beranda. Tindakan ini bisa diurungkan selama 5 detik."
    }
    val deleteGroupConfirm get() = t("Hapus Grup", "Delete Group")
    val groupOptions get() = t("Opsi Grup", "Group Options")
    val noGroupsYet get() = t("Belum ada grup.", "No groups yet.")
    val chooseExistingAccount get() = t("Pilih Akun yang Ada", "Choose Existing Accounts")
    val chooseExistingAccountSub get() = t("Pindahkan akun dari Beranda", "Move accounts from Home")
    val createNewAccountTitle get() = t("Buat Akun Baru (Login)", "Create New Account (Sign In)")
    val createNewAccountSub get() = t("Login ke akun Muse lain", "Sign in to another Muse account")
    val pickAccountsTitle get() = t("Pilih Akun", "Choose Accounts")
    val addSelected get() = t("Tambahkan", "Add")
    val pickEmpty get() = t("Semua akun sudah ada di grup.", "All accounts are already in a group.")
    val pickEmptyDraft get() = t("Tidak ada akun di Beranda yang bisa ditambahkan.", "No Home accounts left to add.")
    val pickHint get() = t("Akun yang dipilih akan dipindahkan ke grup ini.", "Selected accounts will be moved into this group.")

    // ---------------------------------------------------------------- Create group
    val createGroupTitle get() = t("Buat Grup", "Create Group")
    val groupNamePlaceholder get() = t("Nama grup (contoh: Tim Riset)", "Group name (e.g. Research Team)")
    val groupMembersLabel get() = t("Anggota", "Members")
    val groupMembersEmpty get() = t("Belum ada anggota. Tambahkan akun yang ada atau login akun baru.", "No members yet. Add existing accounts or sign in a new one.")
    fun removeMember(name: String) = if (en) "Remove $name" else "Hapus $name"
    fun createGroupCta(n: Int) = if (en) {
        if (n == 0) "Create Group" else "Create Group · $n ${if (n == 1) "Account" else "Accounts"}"
    } else {
        if (n == 0) "Buat Grup" else "Buat Grup · $n Akun"
    }
    val groupCreatedToastReady get() = t("Grup siap dibuat", "Group ready to create")

    // ---------------------------------------------------------------- Mark / move / delete
    val markHeader get() = t("Pilih Akun", "Select Accounts")
    val pin get() = t("Sematkan", "Pin")
    val unpin get() = t("Lepas Pin", "Unpin")
    val moveToGroup get() = t("Masukkan ke Grup", "Move to Group")
    val moveTitle get() = t("Pindahkan ke Grup", "Move to Group")
    val moveHint get() = t("Pilih satu grup. Satu akun hanya boleh berada di satu grup.", "Pick one group. An account can only be in one group.")
    val moveNoGroups get() = t("Belum ada grup. Buat grup dulu lewat Tambah Akun → Buat Grup.", "No groups yet. Create one via Add Account → Create Group.")
    val moveCreateGroup get() = t("Buat Grup Baru", "Create New Group")
    fun deleteAccountsTitle(n: Int, name: String? = null): String = when {
        n == 1 && name != null -> if (en) "Delete $name?" else "Hapus $name?"
        en -> "Delete $n accounts?"
        else -> "Hapus $n akun?"
    }
    val deleteAccountsBody get() = t(
        "Sesi & pesan di akun ini ikut terhapus. Tindakan ini bisa diurungkan selama 5 detik.",
        "Sessions & messages on these accounts will be deleted. You can undo this for 5 seconds.",
    )
    fun deleteAccountsConfirm(n: Int) = if (en) "Delete $n ${if (n == 1) "Account" else "Accounts"}" else "Hapus $n Akun"

    // ---------------------------------------------------------------- Settings
    val settingsTitle get() = t("Pengaturan", "Settings")
    val updateEyebrow get() = t("PEMBARUAN ONLINE", "ONLINE UPDATE")
    fun updateAvailableTitle(versionName: String) = if (en) "Version $versionName available" else "Versi $versionName tersedia"
    val updateMandatoryTag get() = t("Wajib", "Required")
    val download get() = t("Unduh", "Download")
    val later get() = t("Nanti", "Later")
    val updateChecking get() = t("Memeriksa pembaruan…", "Checking for updates…")
    fun updateDownloading(percent: Int) = if (en) "Downloading… $percent%" else "Mengunduh… $percent%"
    val updateVerifying get() = t("Memverifikasi unduhan…", "Verifying download…")
    fun updateReady(size: String) = if (en) "Ready to install · $size" else "Siap dipasang · $size"
    val updateAwaitingPermission get() = t("Izinkan pemasangan aplikasi", "Allow app installation")
    val openPermission get() = t("Buka Izin", "Open Permission")
    val updateInstalling get() = t("Membuka pemasang…", "Opening installer…")
    val updateInstall get() = t("Pasang", "Install")
    val updateUpToDate get() = t("Aplikasi sudah versi terbaru", "You're on the latest version")
    val updateNewAvailable get() = t("Versi baru tersedia", "New version available")
    val updateInstalled get() = t("Pembaruan terpasang", "Update installed")
    val updateDismissed get() = t("Pembaruan ditunda", "Update postponed")
    val updateCancelled get() = t("Unduhan dibatalkan", "Download cancelled")
    val updateCheckSub get() = t("Otomatis saat aplikasi dibuka", "Automatic when you open the app")
    val updateAutoCheckOff get() = t("Cek otomatis nonaktif", "Automatic check is off")
    val updateAutoOffSub get() = t("Nonaktif · ketuk untuk cek manual", "Off · tap to check manually")
    val rowAutoCheck get() = t("Cek Pembaruan Otomatis", "Automatic Update Check")
    val rowAutoCheckSub get() = t("Saat aplikasi dibuka, maksimal sekali sehari", "When the app opens, at most once a day")
    fun updateError(stage: String, code: String): String {
        val key = "$stage:$code"
        return when (key) {
            "CHECK:NETWORK" -> t("Tidak ada koneksi internet.", "No internet connection.")
            "CHECK:URL_NOT_ALLOWED", "CHECK:HTTP" -> t("Layanan pembaruan belum tersedia.", "Update service isn't available yet.")
            "CHECK:REDIRECT" -> t("Pengalihan pembaruan tidak diizinkan.", "Update redirect wasn't allowed.")
            "CHECK:TOO_LARGE" -> t("Data pembaruan terlalu besar.", "Update data is too large.")
            "CHECK:SIGNATURE" -> t("Tanda tangan pembaruan tidak valid.", "Update signature is invalid.")
            "CHECK:VALIDATION" -> t("Data pembaruan tidak valid.", "Update data is invalid.")
            "DOWNLOAD:NETWORK" -> t("Unduhan terputus. Periksa koneksi.", "Download interrupted. Check your connection.")
            "DOWNLOAD:STORAGE_FULL" -> t("Penyimpanan penuh.", "Storage is full.")
            "DOWNLOAD:IO" -> t("Gagal menyimpan berkas pembaruan.", "Couldn't save the update file.")
            "DOWNLOAD:SIZE_MISMATCH" -> t("Ukuran unduhan tidak sesuai.", "Downloaded size doesn't match.")
            "VERIFY:HASH_MISMATCH" -> t("Berkas pembaruan rusak atau tidak cocok.", "Update file is corrupted or doesn't match.")
            "VERIFY:SIZE_MISMATCH" -> t("Ukuran berkas pembaruan tidak sesuai.", "Update file size doesn't match.")
            "INSTALL:NO_ACTIVITY" -> t("Tidak ada pemasang aplikasi di perangkat ini.", "No package installer found on this device.")
            "INSTALL:IO" -> t("Berkas pembaruan tidak ditemukan.", "Update file not found.")
            else -> t("Pembaruan gagal. Coba lagi.", "Update failed. Try again.")
        }
    }
    val mandatoryUpdateTitle get() = t("Pembaruan wajib", "Required update")
    fun mandatoryUpdateBody(v: String) = if (en) "Version $v is required to keep using Muse Multi." else "Versi $v wajib dipasang untuk tetap memakai Muse Multi."
    val updateNow get() = t("Perbarui Sekarang", "Update Now")
    val undoFailed get() = t("Tidak bisa diurungkan.", "Couldn't undo.")
    val secAppearance get() = t("Tampilan", "Appearance")
    val rowCircles get() = t("Baris lingkaran akun", "Account circles row")
    val rowCirclesSub get() = t("Tampilkan avatar di atas Beranda", "Show avatars at the top of Home")
    val rowTheme get() = t("Tema Gelap", "Dark theme")
    val rowThemeSub get() = t("Latar gelap, nyaman di malam hari", "Dim surfaces, easier at night")
    val rowLang get() = t("Bahasa", "Language")
    val rowLangSub get() = t("Bahasa tampilan aplikasi", "App display language")
    val langName get() = t("Indonesia", "English")
    val secSecurity get() = t("Keamanan", "Security")
    val rowLock get() = t("Kunci Aplikasi", "App Lock")
    val rowLockSub get() = t("PIN & biometrik", "PIN & biometrics")
    val rowAutoLock get() = t("Kunci Otomatis", "Auto-lock")
    val rowAutoLockSub get() = t("Kapan aplikasi terkunci otomatis", "When the app locks itself automatically")
    fun autoLockSub(sec: Int) = when (sec) {
        0 -> t("Segera setelah keluar aplikasi", "Immediately after leaving the app")
        60 -> t("Setelah 1 menit", "After 1 minute")
        300 -> t("Setelah 5 menit", "After 5 minutes")
        900 -> t("Setelah 15 menit", "After 15 minutes")
        else -> t("Setelah 1 menit", "After 1 minute")
    }
    fun autoLockOption(sec: Int) = when (sec) {
        0 -> t("Segera", "Immediately")
        60 -> t("1 menit", "1 minute")
        300 -> t("5 menit", "5 minutes")
        900 -> t("15 menit", "15 minutes")
        else -> t("1 menit", "1 minute")
    }
    val autoLockDisabledHint get() = t("Aktifkan Kunci Aplikasi dulu", "Turn on App Lock first")
    val secAccount get() = t("Akun", "Account")
    val rowManage get() = t("Kelola Akun & Grup", "Manage Accounts & Groups")
    val rowManageSub get() = t("Tandai, pin, hapus, atau atur grup", "Select, pin, delete, or organize groups")
    val rowCache get() = t("Hapus Cache", "Clear Cache")
    val rowCacheSub get() = t("Bebaskan ruang tanpa menghapus sesi", "Free up space without signing out")
    fun cacheClearing() = t("Membersihkan cache…", "Clearing cache…")
    fun cacheCleared(size: String, partial: Boolean = false): String = when {
        partial -> if (en) "Cache cleared · $size (some WebView cache skipped)" else "Cache dibersihkan · $size (sebagian cache WebView dilewati)"
        en -> "Cache cleared · $size"
        else -> "Cache dibersihkan · $size"
    }
    val cacheFailed get() = t("Gagal membersihkan cache.", "Couldn't clear the cache.")
    val secApp get() = t("Aplikasi", "App")
    val rowCheckUpdate get() = t("Cek Pembaruan", "Check for Updates")
    val rowAbout get() = t("Tentang Muse Multi", "About Muse Multi")
    fun rowAboutSub(v: String, c: Long) = if (en) "Version $v ($c)" else "Versi $v ($c)"
    val langTitle get() = t("Bahasa", "Language")
    val langSub get() = t("Pilih bahasa tampilan aplikasi", "Choose the app display language")
    val langIndonesian get() = "Indonesia"
    val langEnglish get() = "English"

    // ---------------------------------------------------------------- About
    val aboutTitle get() = t("Tentang Muse Multi", "About Muse Multi")
    val aboutTagline get() = t("Banyak akun Muse, satu aplikasi rapi.", "Many Muse accounts, one tidy app.")
    val aboutBody get() = t(
        "Muse Multi menyimpan tiap akun Muse di profil WebView yang terisolasi: cookie, penyimpanan, dan cache tidak saling bercampur. Login hanya dilakukan di situs resmi muse.ai dan sandi tidak pernah disimpan.",
        "Muse Multi keeps each Muse account in an isolated WebView profile: cookies, storage, and cache never mix. Sign-in happens only on the official muse.ai site and passwords are never stored.",
    )
    val aboutVersion get() = t("Versi", "Version")
    val aboutPackage get() = t("Paket", "Package")
    val aboutDisclaimer get() = t(
        "Tidak berafiliasi dengan Muse atau Meta. Muse adalah merek milik pemiliknya masing-masing.",
        "Not affiliated with Muse or Meta. Muse is a trademark of its respective owners.",
    )
    val aboutEngine get() = t("Engine WebView", "WebView engine")
    val aboutEngineOk get() = t("Multi-Profile didukung", "Multi-Profile supported")
    val aboutEngineNo get() = t("Multi-Profile tidak didukung", "Multi-Profile not supported")

    // ---------------------------------------------------------------- Guide
    val guideIntro get() = t(
        "Login hanya terjadi di situs resmi muse.ai. Aplikasi tidak pernah meminta sandi, kode OTP, atau token sesi.",
        "Sign-in happens only on the official muse.ai site. The app never asks for passwords, OTP codes, or session tokens.",
    )
    val guideSteps get() = listOf(
        t(
            "Ketuk \"Login Akun Muse\" di Beranda atau sheet Tambah Akun.",
            "Tap \"Sign in to Muse\" on Home or in the Add Account sheet.",
        ),
        t(
            "Masuk di halaman resmi muse.ai memakai akun Meta kamu. Jika muncul popup login, popup terbuka di layar yang sama.",
            "Sign in on the official muse.ai page with your Meta account. If a sign-in popup appears, it opens on the same screen.",
        ),
        t(
            "Setelah login terdeteksi, akun otomatis muncul di Beranda dengan profil terisolasi sendiri.",
            "Once sign-in is detected, the account appears on Home with its own isolated profile.",
        ),
        t(
            "Jika login tidak terdeteksi otomatis, buka menu layar login lalu pilih \"Saya sudah login\".",
            "If sign-in isn't detected automatically, open the login screen menu and choose \"I'm already signed in\".",
        ),
        t(
            "Untuk keluar dari akun, buka sesi Muse lalu logout dari situs. Status akun akan berubah menjadi \"Sesi berakhir\".",
            "To sign out, open the Muse session and log out on the site. The account will switch to \"Session expired\".",
        ),
    )
    fun guideStepTitle(i: Int) = if (en) "Step ${i + 1}" else "Langkah ${i + 1}"

    // ---------------------------------------------------------------- Lock
    val lockTitle get() = t("Aplikasi Terkunci", "App Locked")
    val lockEntryTitle get() = t("Kunci Aplikasi", "App Lock")
    val pinPrompt get() = t("Masukkan PIN 6 digit", "Enter your 6-digit PIN")
    val pinCreatePrompt get() = t("Buat PIN 6 digit", "Create a 6-digit PIN")
    val pinConfirmPrompt get() = t("Ulangi PIN baru", "Repeat the new PIN")
    val pinCurrentPrompt get() = t("Masukkan PIN saat ini", "Enter your current PIN")
    fun wrongPin(left: Int) = if (en) "Wrong PIN · $left ${if (left == 1) "attempt" else "attempts"} left" else "PIN salah · sisa $left percobaan"
    fun lockoutText(sec: Int) = if (en) "Try again in ${sec}s" else "Coba lagi dalam $sec dtk"
    val pinInvalid get() = t("PIN harus 6 digit angka.", "PIN must be 6 digits.")
    val pinMismatch get() = t("PIN tidak cocok. Coba lagi.", "PINs don't match. Try again.")
    val pinOldWrong get() = t("PIN saat ini salah.", "Current PIN is wrong.")
    val useBiometric get() = t("Gunakan biometrik", "Use biometrics")
    val biometricTitle get() = t("Verifikasi biometrik", "Biometric verification")
    val biometricSubtitle get() = t("Gunakan sidik jari atau wajah untuk membuka kunci", "Use fingerprint or face to unlock")
    val unlock get() = t("Buka Kunci", "Unlock")
    val lockSetupTitle get() = t("Aktifkan Kunci Aplikasi", "Turn on App Lock")
    val lockDisableTitle get() = t("Matikan Kunci Aplikasi", "Turn off App Lock")
    val lockChangeTitle get() = t("Ubah PIN", "Change PIN")
    val lockSetupSub get() = t("PIN 6 digit melindungi akun Muse-mu saat aplikasi dibuka orang lain. Bisa juga dibuka dengan biometrik.", "A 6-digit PIN protects your Muse accounts when someone else opens the app. Biometrics can unlock it too.")
    val lockSetupNeedCurrent get() = t("Masukkan PIN saat ini untuk melanjutkan.", "Enter your current PIN to continue.")
    val lockOnToast get() = t("Kunci aplikasi aktif", "App lock is on")
    val lockOffToast get() = t("Kunci aplikasi nonaktif", "App lock is off")
    val biometricUnavailable get() = t("Biometrik tidak tersedia di perangkat ini.", "Biometrics aren't available on this device.")
    val changePin get() = t("Ubah PIN", "Change PIN")
    val rowChangePinSub get() = t("Ganti PIN 6 digit untuk membuka kunci", "Set a new 6-digit PIN for unlocking")
    val lockChangedToast get() = t("PIN diperbarui", "PIN updated")
    val notNow get() = t("Nanti saja", "Not now")

    // ---------------------------------------------------------------- Site permission dialog
    fun sitePermissionTitle(app: String) = if (en) "Allow $app to use the camera and microphone?" else "Izinkan $app memakai kamera dan mikrofon?"
    val sitePermissionBody get() = t(
        "Halaman muse.ai meminta akses kamera/mikrofon. Pilih Izinkan hanya jika kamu mempercayai permintaannya.",
        "The muse.ai page is asking for camera/microphone access. Allow only if you trust the request.",
    )
    val sitePermissionDenied get() = t(
        "Izin kamera/mikrofon ditolak di pengaturan Android.",
        "Camera/microphone permission was denied in Android settings.",
    )
    val downloadOpening get() = t("Membuka unduhan di browser…", "Opening download in the browser…")

    // ---------------------------------------------------------------- Notifications
    val notifSec get() = t("Notifikasi", "Notifications")
    val notifRowTitle get() = t("Notifikasi Pesan", "Message Notifications")
    val notifRowSub get() = t("Pesan baru dari semua akun Muse", "New messages from all Muse accounts")
    val notifOpenSettings get() = t("Buka Setelan Notifikasi", "Open Notification Settings")
    val notifOpenSettingsSub get() = t("Izin notifikasi belum diberikan", "Notification permission isn't granted yet")
    val notifBatteryTitle get() = t("Optimasi Baterai", "Battery Optimization")
    val notifBatterySubDone get() = t("Tanpa batas untuk Muse Multi", "Unrestricted for Muse Multi")
    val notifBatterySubLimited get() = t("Bisa menunda notifikasi di latar belakang", "May delay notifications in the background")
    val notifChannelMonitor get() = t("Pemantauan akun", "Account monitoring")
    val notifChannelMonitorDesc get() = t("Status pemantauan akun Muse di latar belakang", "Background Muse account monitoring status")
    val notifChannelMessages get() = t("Pesan baru", "New messages")
    val notifChannelMessagesDesc get() = t("Pemberitahuan pesan baru dari akun Muse", "New message alerts from Muse accounts")
    val notifNewMessage get() = t("Pesan baru masuk", "New message")
    fun notifMonitorText(count: Int): String = when {
        count <= 0 -> t("Menunggu akun aktif", "Waiting for an active account")
        en -> "Monitoring $count ${if (count == 1) "account" else "accounts"}"
        else -> "Memantau $count akun"
    }
    val notifPermissionDeniedToast get() = t("Izin notifikasi diperlukan untuk mengaktifkan notifikasi.", "Notification permission is required to turn on notifications.")

    // ---------------------------------------------------------------- Account long-press menu
    val menuPin get() = t("Sematkan", "Pin")
    val menuUnpin get() = t("Lepas Sematan", "Unpin")
    val menuPinSub get() = t("Tampilkan di bagian atas Beranda", "Show at the top of Home")
    val menuUnpinSub get() = t("Kembalikan ke urutan biasa", "Return to the regular order")
    val menuRename get() = t("Ubah Nama", "Rename")
    val menuRenameSub get() = t("Ganti nama tampilan akun ini", "Change this account's display name")
    val menuDelete get() = t("Hapus Akun", "Delete Account")
    val menuDeleteSub get() = t("Hapus profil, sesi, dan notifikasinya", "Remove its profile, session, and notifications")
    val menuAccountSection get() = t("Akun", "Account")
    val renameTitle get() = t("Ubah Nama Akun", "Rename Account")
    val renameSub get() = t("Tampil di Beranda dan judul notifikasi.", "Shown on Home and in notification titles.")
    val renamePlaceholder get() = t("Nama akun", "Account name")
    val renameFailed get() = t("Nama belum bisa disimpan. Coba lagi.", "Couldn't save the name. Try again.")
}
