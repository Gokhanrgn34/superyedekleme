package com.gokhan.superyedekleme

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import androidx.documentfile.provider.DocumentFile
import com.google.android.gms.common.api.ApiException

/** Google Drive: hesap seçimi, Drive klasör adı, şimdi yükle, buluttan indir. */
class CloudActivity : BaseActivity() {
    private lateinit var accountTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var folderTv: TextView
    private lateinit var lastTv: TextView
    private lateinit var signBtn: android.widget.Button
    private var prevEmail: String? = null

    private val signInLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            try {
                val acc = GoogleSignIn.getSignedInAccountFromIntent(res.data).getResult(ApiException::class.java)
                Prefs.setCloudMode(this, "google")
                Scheduler.reschedule(this)
                toast("Giriş yapıldı: ${acc.email}")
                refresh()
                testConnection()
            } catch (e: ApiException) {
                restorePrevious()
                if (e.statusCode == 12501) return@registerForActivityResult // kullanıcı vazgeçti
                val hint = when (e.statusCode) {
                    10, 12500 -> "Google giriş ayarı (OAuth istemcisi) eksik veya yanlış. README'deki \"Google Drive kurulumu\" adımlarını yap: paket adı com.gokhan.superyedekleme ve SHA-1 parmak izi ile bir Android OAuth istemcisi oluşturulmalı."
                    7 -> "İnternet bağlantısı yok."
                    else -> "Giriş yapılamadı."
                }
                info("Giriş hatası (${e.statusCode})", hint)
            }
        }

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) onFolderPicked(uri)
        }

    private fun onFolderPicked(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
            toast("Klasör izni kalıcı yapılamadı: ${e.message}")
        }
        val d = DocumentFile.fromTreeUri(this, uri)
        if (d == null || !d.canWrite()) {
            info(
                "Klasör yazılamıyor",
                "Seçtiğin klasöre yazılamıyor. Sol üst menüden \"Drive\"ı seçip kendi Drive'ında bir klasör aç (ör. SüperYedek) ve \"Bu klasörü kullan\"a bas."
            )
            return
        }
        Prefs.setCloudUri(this, uri)
        Prefs.setCloudMode(this, "saf")
        Scheduler.reschedule(this)
        refresh()
        toast("Drive klasörü seçildi: ${d.name}")
    }

    private fun pickDriveFolder() {
        val hasDrive = packageManager.resolveContentProvider("com.google.android.apps.docs.storage", 0) != null
        if (!hasDrive) {
            info(
                "Google Drive uygulaması yok",
                "Telefonda Google Drive uygulaması kurulu görünmüyor. Play Store'dan Google Drive'ı kur, hesabınla giriş yap, sonra tekrar dene."
            )
            return
        }
        folderPicker.launch(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = Ui.screen(this, "Bulut yedekleme", true)

        content.addView(section("1) Drive klasörü seç (kolay yöntem)"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 4, b = 6))
        statusTv = Ui.text(this, "", 16f)
        content.addView(statusTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8))
        content.addView(Ui.button(this, "Drive'da klasör seç") { pickDriveFolder() }, Ui.lp(this, Ui.MATCH, Ui.WRAP))
        content.addView(
            Ui.text(
                this,
                "Açılan pencerede sol üstteki menüden \"Drive\"ı seç. Birden fazla hesabın varsa Drive'ın kendi ekranında hesabını seçersin. " +
                    "Sonra bir klasör aç ya da yeni klasör oluştur ve \"Bu klasörü kullan\"a bas. Seçtiğin klasör sen değiştirmedikçe kalır. Hiçbir kurulum gerekmez.",
                12f, Ui.GRAY
            ),
            Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 6, b = 20)
        )

        content.addView(section("Gelişmiş (gerekmez): Google hesabıyla doğrudan giriş"), Ui.lp(this, Ui.MATCH, Ui.WRAP, b = 6))
        content.addView(
            Ui.text(this, "Bunun için Google Cloud kaydı gerekir. Kolay yöntem çalışıyorsa bu bölümü kullanma.", 12f, Ui.GRAY),
            Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8)
        )
        accountTv = Ui.text(this, "", 16f)
        content.addView(accountTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8))
        signBtn = Ui.button(this, "Google hesabı seç") { signIn() }
        content.addView(signBtn, Ui.lp(this, Ui.MATCH, Ui.WRAP))
        content.addView(Ui.button(this, "Çıkış yap") { signOut() }, Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 10))

        content.addView(section("Google hesabı ile Drive klasör adı"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 20, b = 6))
        folderTv = Ui.text(this, "", 16f)
        content.addView(folderTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8))
        content.addView(Ui.button(this, "Klasör adını değiştir") { renameFolder() }, Ui.lp(this, Ui.MATCH, Ui.WRAP))
        content.addView(
            Ui.button(this, "Bağlantıyı dene ve Drive'da klasörü aç") { testConnection() },
            Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 10)
        )
        content.addView(
            Ui.text(
                this,
                "Yedekler Drive'ında \"Drive'ım\" içinde bu adla bir klasörün altına yüklenir. " +
                    "Uygulama yalnızca kendi açtığı klasör ve dosyaları görür, Drive'ındaki diğer dosyalara erişemez.",
                12f, Ui.GRAY
            ),
            Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 6, b = 16)
        )

        content.addView(section("2) Şimdi buluta yedekle"), Ui.lp(this, Ui.MATCH, Ui.WRAP, b = 4))
        val chosen = Prefs.cats(this).toMutableSet()
        for (e in Engines.all) {
            val cb = CheckBox(this).apply {
                text = e.label + if (e.folderBased) "  (büyük olabilir)" else ""
                setTextColor(Color.WHITE)
                isChecked = e.key in chosen
                setOnCheckedChangeListener { _, c ->
                    if (c) chosen.add(e.key) else chosen.remove(e.key)
                    Prefs.setCats(this@CloudActivity, chosen)
                }
            }
            content.addView(cb, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4))
        }
        content.addView(Ui.button(this, "Şimdi buluta yedekle") { backupNow() }, Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 12))
        content.addView(
            Ui.button(this, "Buluttan indir (geri yükleme için)") { downloadNow() },
            Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 12)
        )

        content.addView(section("3) Otomatik ve anında yedek"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 20, b = 6))
        content.addView(
            Ui.text(this, "Saatli otomatik yedek, anında yedek ve Drive'a gönder/gönderme seçenekleri Ayarlar ekranında.", 13f, Ui.GRAY),
            Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8)
        )
        content.addView(
            Ui.button(this, "Ayarları aç") { startActivity(Intent(this, SettingsActivity::class.java)) },
            Ui.lp(this, Ui.MATCH, Ui.WRAP)
        )

        lastTv = Ui.text(this, "", 14f, Ui.ORANGE)
        content.addView(lastTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 16))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun section(s: String): TextView =
        Ui.text(this, s, 18f, Ui.BAR).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }

    private fun refresh() {
        val a = DriveApi.account(this)
        statusTv.text = CloudSync.status(this)
        accountTv.text = if (a == null) "Giriş yapılmadı" else "Hesap: ${a.email ?: "Google hesabı"}"
        signBtn.text = (if (a == null) "Google hesabı seç" else "Hesabı değiştir").uppercase(Store.TR)
        folderTv.text = "Drive klasörü: ${Prefs.driveFolder(this)}"
        lastTv.text = "Son yedekleme işlemi:\n" + Prefs.lastRun(this)
    }

    // ------------------------------------------------------------------ hesap
    private fun signIn() {
        prevEmail = DriveApi.account(this)?.email
        val client = GoogleSignIn.getClient(this, DriveApi.signInOptions())
        // Hesap seçme ekranı çıksın diye eski oturum kapatılır; vazgeçilirse/başarısız olursa eski hesap geri yüklenir.
        client.signOut().addOnCompleteListener {
            signInLauncher.launch(client.signInIntent)
        }
    }

    /** Hesap değiştirme başarısız/iptal olduysa önceki hesabı sessizce geri getirir. */
    private fun restorePrevious() {
        val prev = prevEmail
        prevEmail = null
        if (prev == null || DriveApi.signedIn(this)) {
            refresh()
            return
        }
        val opts = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveApi.SCOPE))
            .setAccountName(prev)
            .build()
        GoogleSignIn.getClient(this, opts).silentSignIn().addOnCompleteListener { refresh() }
    }

    private fun signOut() {
        GoogleSignIn.getClient(this, DriveApi.signInOptions()).signOut().addOnCompleteListener {
            refresh()
            toast("Çıkış yapıldı")
        }
    }

    private fun renameFolder() {
        val et = EditText(this).apply {
            setText(Prefs.driveFolder(this@CloudActivity))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Drive klasör adı")
            .setView(et, Ui.dp(this, 24), Ui.dp(this, 8), Ui.dp(this, 24), 0)
            .setPositiveButton("Kaydet") { _, _ ->
                val n = et.text.toString().trim().replace("/", " ")
                if (n.isEmpty()) toast("Ad boş olamaz")
                else {
                    Prefs.setDriveFolder(this, n)
                    refresh()
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun testConnection() {
        if (!DriveApi.signedIn(this)) {
            info("Önce giriş yap", "Önce \"Google hesabı seç\" ile Google hesabınla giriş yapmalısın.")
            return
        }
        runJob("Drive bağlantısı deneniyor") { _ ->
            CloudSync.remote(applicationContext).top(true)
            "Bağlantı tamam.\n\n${CloudSync.status(applicationContext)}"
        }
    }

    // ------------------------------------------------------------------ yedekle / indir
    private fun neededPerms(): List<String> {
        val list = ArrayList<String>()
        for (e in Engines.all) if (e.key in Prefs.cats(this)) list.addAll(e.readPerms)
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.distinct()
    }

    private fun backupNow() {
        if (!CloudSync.ready(this)) {
            info("Önce Drive klasörü seç", "Önce \"Drive'da klasör seç\" ile yedeklerin konacağı Drive klasörünü seçmelisin.")
            return
        }
        if (Prefs.cats(this).isEmpty()) {
            info("Kategori seçilmedi", "Buluta yedeklenecek en az bir kategori işaretle.")
            return
        }
        withStorage {
            withPerms(neededPerms()) {
                runJob("Buluta yedekleniyor") { p ->
                    CloudSync.backupToCloud(applicationContext, Prefs.cats(applicationContext), toCloud = true, instant = false, p = p)
                }
            }
        }
    }

    private fun downloadNow() {
        if (!CloudSync.ready(this)) {
            info("Önce Drive klasörü seç", "Önce \"Drive'da klasör seç\" ile yedeklerin konacağı Drive klasörünü seçmelisin.")
            return
        }
        withStorage {
            runJob("Buluttan indiriliyor") { p -> CloudSync.downloadFromCloud(applicationContext, p) }
        }
    }

    override fun onJobFinished() {
        refresh()
    }
}
