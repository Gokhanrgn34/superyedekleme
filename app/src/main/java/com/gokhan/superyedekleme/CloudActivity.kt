package com.gokhan.superyedekleme

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.CheckBox
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile

/** Bulut (Google Drive) yedekleme: klasör seçimi, şimdi yükle, buluttan indir. Otomatik/anında ayarlar "Ayarlar" ekranında. */
class CloudActivity : BaseActivity() {
    private lateinit var folderTv: TextView
    private lateinit var lastTv: TextView

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    toast("Klasör izni kalıcı yapılamadı: ${e.message}")
                }
                val ok = DocumentFile.fromTreeUri(this, uri)?.canWrite() == true
                if (!ok) {
                    info(
                        "Klasör yazılamıyor",
                        "Seçtiğin klasöre yazılamıyor. Dosya seçicide sol üst menüden Google Drive'ı seçip kendi Drive'ında bir klasör aç (ör. SüperYedek) ve \"Bu klasörü kullan\"a bas."
                    )
                } else {
                    Prefs.setCloudUri(this, uri)
                    Scheduler.reschedule(this)
                }
                refresh()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = Ui.screen(this, "Bulut yedekleme", true)

        content.addView(section("1) Google Drive klasörü"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 4, b = 6))
        folderTv = Ui.text(this, "", 16f)
        content.addView(folderTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8))
        content.addView(
            Ui.button(this, "Drive klasörü seç") { folderPicker.launch(null) },
            Ui.lp(this, Ui.MATCH, Ui.WRAP)
        )
        content.addView(
            Ui.text(
                this,
                "Açılan pencerede sol üstteki menüden \"Drive\"ı seç, bir klasör aç/oluştur ve \"Bu klasörü kullan\"a bas. " +
                    "Drive görünmüyorsa telefonda Google Drive uygulamasının kurulu ve girişli olması gerekir.",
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
        val name = CloudSync.folderName(this)
        folderTv.text = if (Prefs.cloudUri(this) == null) "Klasör seçilmedi"
        else if (name == null) "Seçili klasöre erişilemiyor, yeniden seç"
        else "Seçili klasör: $name"
        lastTv.text = "Son yedekleme işlemi:\n" + Prefs.lastRun(this)
    }

    private fun neededPerms(): List<String> {
        val list = ArrayList<String>()
        for (e in Engines.all) if (e.key in Prefs.cats(this)) list.addAll(e.readPerms)
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.distinct()
    }

    private fun backupNow() {
        if (Prefs.cloudUri(this) == null) {
            info("Önce klasör seç", "Önce Drive klasörü seçmelisin.")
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
        if (Prefs.cloudUri(this) == null) {
            info("Önce klasör seç", "Önce Drive klasörü seçmelisin.")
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
