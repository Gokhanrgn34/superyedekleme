package com.gokhan.superyedekleme

import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Her veri türü (kişiler, mesajlar, ...) için ortak ekran: yedekle, geri yükle, görüntüle, gönder, sil. */
class CategoryActivity : BaseActivity() {
    private lateinit var e: Engine
    private lateinit var countTv: TextView
    private lateinit var lastTv: TextView
    private var afterSmsRole: (() -> Unit)? = null

    private val smsRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val then = afterSmsRole
            afterSmsRole = null
            if (isDefaultSms()) then?.invoke()
            else toast("Uygulama varsayılan SMS uygulaması yapılmadı, işlem iptal edildi.")
        }

    private fun isDefaultSms(): Boolean = Telephony.Sms.getDefaultSmsPackage(this) == packageName

    private fun requestSmsRole(then: () -> Unit) {
        afterSmsRole = then
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) {
                smsRoleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
                return
            }
        }
        val i = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
        smsRoleLauncher.launch(i)
    }

    /** Mesaj işlemlerinden önce uygulamayı geçici olarak varsayılan SMS uygulaması yapar. */
    private fun withSmsRole(then: () -> Unit) {
        if (e.key != "mesajlar" || isDefaultSms()) {
            then()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Varsayılan SMS uygulaması")
            .setMessage(
                "Android, mesajları yalnızca varsayılan SMS uygulaması yazıp silebilir. " +
                    "Şimdi açılan pencerede Süper Yedekleme'yi seç. İşlem bitince Ayarlar'dan eski SMS uygulamanı tekrar varsayılan yap.\n\n" +
                    "Bu sırada gelen kısa mesajlar yine kaydedilir."
            )
            .setPositiveButton("Devam") { _, _ -> requestSmsRole(then) }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra("key") ?: ""
        val eng = Engines.byKey(key)
        if (eng == null) {
            finish()
            return
        }
        e = eng
        val content = Ui.screen(this, e.menuTitle, true)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        countTv = Ui.text(this, "${e.label}:...", 20f)
        lastTv = Ui.text(this, "", 18f).apply {
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_save, 0, 0, 0)
            compoundDrawablePadding = Ui.dp(this@CategoryActivity, 8)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        row.addView(countTv, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(lastTv, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        content.addView(row, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 4, r = 4, b = 20))

        val card = Ui.card(this)
        fun btn(label: String, topGap: Int = 12, fn: () -> Unit) {
            card.addView(
                Ui.button(this, label, fn),
                Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 24, t = topGap, r = 24)
            )
        }

        btn("Yedekle", 4) { doBackup() }
        if (e is ContactsEngine) btn("Telefon numarası ile kişileri") { doPhoneContacts() }
        btn("Geri yükle") { doRestore() }
        btn("Yedekleri görüntüle") { doView() }
        btn("Gönder") { doSend() }
        btn("Yedekleri sil", 48) { doDeleteBackups() }
        if (e.canDeleteAll) btn("Tüm ${e.label.lowercase(Store.TR)} sil") { doDeleteAllItems() }
        card.addView(TextView(this), Ui.lp(this, Ui.MATCH, 8))
        content.addView(card, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 8, r = 8))

        val path = Ui.text(this, "Yedek klasörü: " + Store.shown(File(Store.root(this), e.dirName)), 12f, Ui.ORANGE)
        path.gravity = Gravity.CENTER
        content.addView(path, Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 16))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onJobFinished() {
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val c = if (applicationContext.has(e.readPerms)) {
                withContext(Dispatchers.IO) { e.count(applicationContext) }
            } else -1
            countTv.text = if (c >= 0) "${e.label}:$c" else "${e.label}: izin gerekli"
            lastTv.text = withContext(Dispatchers.IO) { Store.lastText(applicationContext, e) }
        }
    }

    // ------------------------------------------------------------------ yedekle
    private fun doBackup() {
        withStorage {
            withPerms(e.readPerms) {
                runJob("${e.label} yedekleniyor") { p ->
                    val app = applicationContext
                    val target = Store.newTarget(app, e)
                    val n = e.backup(app, target, p)
                    Prefs.setLast(app, e.key, System.currentTimeMillis(), n)
                    Store.prune(app, e)
                    "$n kayıt yedeklendi.\n\nKonum:\n${Store.shown(target)}"
                }
            }
        }
    }

    private fun doPhoneContacts() {
        val ce = e as ContactsEngine
        withPerms(e.readPerms) {
            lifecycleScope.launch {
                val st = withContext(Dispatchers.IO) { ce.phoneStats(applicationContext) }
                AlertDialog.Builder(this@CategoryActivity)
                    .setTitle("Telefon numarası ile kişiler")
                    .setMessage("Telefon numarası olan kişi: ${st.first}\nNumarası olmayan kişi: ${st.second}")
                    .setPositiveButton("Sadece numaralıları yedekle") { _, _ ->
                        withStorage {
                            runJob("Numaralı kişiler yedekleniyor") { p ->
                                val app = applicationContext
                                val target = Store.newTarget(app, e)
                                val n = ce.writeVcf(app, target, true, p)
                                Prefs.setLast(app, e.key, System.currentTimeMillis(), n)
                                Store.prune(app, e)
                                "$n numaralı kişi yedeklendi.\n\nKonum:\n${Store.shown(target)}"
                            }
                        }
                    }
                    .setNegativeButton("Kapat", null)
                    .show()
            }
        }
    }

    // ------------------------------------------------------------------ geri yükle
    private fun pickBackup(title: String, files: List<File>, then: (File) -> Unit) {
        val items = files.map { "${it.name}\n${Store.fmtSize(it.length())} · ${Store.fmtDate(it.lastModified())}" }
            .toTypedArray()
        AlertDialog.Builder(this).setTitle(title).setItems(items) { _, i -> then(files[i]) }
            .setNegativeButton("Vazgeç", null).show()
    }

    private fun doRestore() {
        val files = Store.list(this, e)
        if (files.isEmpty()) {
            info("Yedek yok", "Geri yüklenecek yedek bulunamadı. Önce YEDEKLE'ye bas ya da Bulut yedekleme ekranından buluttan indir.")
            return
        }
        if (e.folderBased || files.size == 1) startRestore(files[0])
        else pickBackup("Hangi yedek geri yüklensin?", files) { startRestore(it) }
    }

    private fun startRestore(f: File) {
        val what = if (e.folderBased) "Klasördeki tüm ${e.label.lowercase(Store.TR)}" else f.name
        confirm(
            "${e.label} geri yüklensin mi?",
            "$what\n\nTelefonda zaten olan kayıtlar silinmez ve tekrar eklenmez; sadece eksik olanlar eklenir.",
            "Geri yükle"
        ) {
            withStorage {
                withPerms(e.writePerms) {
                    withSmsRole { runRestore(f) }
                }
            }
        }
    }

    private fun runRestore(f: File) {
        runJob(
            "${e.label} geri yükleniyor",
            onDone = {
                if (e.key == "mesajlar") askRestoreDefaultSms()
            }
        ) { p ->
            val r = e.restore(applicationContext, f, p)
            "${r.added} kayıt eklendi, ${r.skipped} kayıt zaten vardı / atlandı.${r.note}"
        }
    }

    private fun askRestoreDefaultSms() {
        AlertDialog.Builder(this)
            .setTitle("Eski SMS uygulamanı geri seç")
            .setMessage("İşlem bitti. Şimdi Ayarlar'da Varsayılan uygulamalar > SMS uygulaması bölümünden eski mesaj uygulamanı tekrar seç.")
            .setPositiveButton("Ayarları aç") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                } catch (x: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton("Sonra", null)
            .show()
    }

    // ------------------------------------------------------------------ görüntüle
    private fun doView() {
        val files = Store.list(this, e)
        if (files.isEmpty()) {
            info("Yedek yok", "Bu kategori için henüz yedek alınmamış.")
            return
        }
        if (e.folderBased) {
            lifecycleScope.launch {
                val (cnt, size) = withContext(Dispatchers.IO) {
                    val fs = files[0].walkTopDown().filter { it.isFile }.toList()
                    Pair(fs.size, fs.sumOf { it.length() })
                }
                info(
                    "${e.label} yedeği",
                    "Dosya sayısı: $cnt\nToplam boyut: ${Store.fmtSize(size)}\n" +
                        "Son yedek: ${Store.lastText(applicationContext, e)}\n\nKonum:\n${Store.shown(files[0])}"
                )
            }
            return
        }
        pickBackup("Yedekler (${files.size})", files) { fileActions(it) }
    }

    private fun fileActions(f: File) {
        val opts = arrayOf("Geri yükle", "Gönder", "Sil")
        AlertDialog.Builder(this).setTitle(f.name).setItems(opts) { _, i ->
            when (i) {
                0 -> startRestore(f)
                1 -> share(listOf(f))
                2 -> confirm("Yedek silinsin mi?", f.name) {
                    f.delete()
                    refresh()
                }
            }
        }.setNegativeButton("Kapat", null).show()
    }

    // ------------------------------------------------------------------ gönder
    private fun doSend() {
        val files = Store.list(this, e)
        if (files.isEmpty()) {
            info("Yedek yok", "Göndermek için önce yedek al.")
            return
        }
        if (e.folderBased) {
            runJob("Zip hazırlanıyor", onDone = null) { p ->
                val out = File(cacheDir, "${e.dirName}_${Store.stamp()}.zip")
                Zips.zipDirs(Store.root(applicationContext), listOf(files[0]), out, p)
                runOnUiThread { share(listOf(out), "application/zip") }
                "Zip hazır (${Store.fmtSize(out.length())}). Paylaşım menüsünden Google Drive'ı veya başka bir uygulamayı seçebilirsin."
            }
        } else if (files.size == 1) {
            share(listOf(files[0]))
        } else {
            pickBackup("Hangi yedek gönderilsin?", files) { share(listOf(it)) }
        }
    }

    // ------------------------------------------------------------------ sil
    private fun doDeleteBackups() {
        if (Store.list(this, e).isEmpty()) {
            info("Yedek yok", "Silinecek yedek bulunamadı.")
            return
        }
        confirm("Yedekler silinsin mi?", "${e.label} için telefondaki tüm yedek dosyaları silinecek. (Google Drive'daki kopyalar silinmez.)", "Sil") {
            Store.deleteBackups(this, e)
            refresh()
            toast("Yedekler silindi")
        }
    }

    private fun doDeleteAllItems() {
        if (Store.list(this, e).isEmpty()) {
            info(
                "Önce yedek al",
                "Güvenlik için yedeği olmayan veriler toplu silinmez. Önce YEDEKLE'ye bas."
            )
            return
        }
        val name = e.label.lowercase(Store.TR)
        confirm(
            "TÜM ${name.uppercase(Store.TR)} SİLİNSİN Mİ?",
            "Telefondaki tüm $name silinecek. Hesabınla senkronize ise silme buluta da yansıyabilir.\n\n${Store.lastText(this, e)}",
            "Devam"
        ) {
            confirm("Son kez soruyorum", "Gerçekten tüm $name silinsin mi? Geri dönüşü yedekten geri yüklemektir.", "Hepsini sil") {
                withPerms(e.writePerms) {
                    withSmsRole {
                        runJob("${e.label} siliniyor") { _ ->
                            val n = e.deleteAll(applicationContext)
                            "$n kayıt silindi."
                        }
                    }
                }
            }
        }
    }
}
