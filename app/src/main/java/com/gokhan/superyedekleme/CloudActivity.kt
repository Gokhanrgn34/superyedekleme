package com.gokhan.superyedekleme

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.documentfile.provider.DocumentFile

/** Bulut (Google Drive) yedekleme ve otomatik yedek saatleri. */
class CloudActivity : BaseActivity() {
    private lateinit var folderTv: TextView
    private lateinit var lastTv: TextView
    private lateinit var timesBox: LinearLayout
    private lateinit var autoSwitch: SwitchCompat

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

        // --- Drive klasörü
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

        // --- Neler yedeklensin
        content.addView(section("2) Buluta neler yedeklensin?"), Ui.lp(this, Ui.MATCH, Ui.WRAP, b = 4))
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

        // --- Otomatik yedek
        content.addView(section("3) Otomatik yedekleme"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 20, b = 6))
        autoSwitch = SwitchCompat(this).apply {
            text = "Seçtiğim saatlerde otomatik buluta yedekle"
            setTextColor(Color.WHITE)
            textSize = 16f
            isChecked = Prefs.autoEnabled(this@CloudActivity)
        }
        content.addView(autoSwitch, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, r = 4, b = 8))
        autoSwitch.setOnCheckedChangeListener { _, on -> onAutoToggled(on) }

        timesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(timesBox, Ui.lp(this, Ui.MATCH, Ui.WRAP, b = 4))
        content.addView(Ui.button(this, "Saat ekle") { addTime() }, Ui.lp(this, Ui.MATCH, Ui.WRAP))

        val wifi = CheckBox(this).apply {
            text = "Sadece Wi-Fi'da yükle (mobil veri harcama)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.wifiOnly(this@CloudActivity)
            setOnCheckedChangeListener { _, c ->
                Prefs.setWifiOnly(this@CloudActivity, c)
                Scheduler.reschedule(this@CloudActivity)
            }
        }
        content.addView(wifi, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 8))
        content.addView(
            Ui.button(this, "Pil kısıtlamasını kaldır") { askBatteryExemption() },
            Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 8)
        )
        content.addView(
            Ui.text(
                this,
                "Xiaomi/HyperOS'ta otomatik yedeğin zamanında çalışması için: Ayarlar > Uygulamalar > Süper Yedekleme > Otomatik başlat'ı aç ve Pil tasarrufu'nu \"Kısıtlama yok\" yap. " +
                    "Android arka plan işlerini pil durumuna göre birkaç dakika kaydırabilir.",
                12f, Ui.GRAY
            ),
            Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, t = 6)
        )

        // --- Şimdi çalıştır
        content.addView(section("4) Şimdi çalıştır"), Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 20, b = 6))
        content.addView(Ui.button(this, "Şimdi buluta yedekle") { backupNow() }, Ui.lp(this, Ui.MATCH, Ui.WRAP))
        content.addView(
            Ui.button(this, "Buluttan indir (geri yükleme için)") { downloadNow() },
            Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 12)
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
        lastTv.text = "Son bulut işlemi:\n" + Prefs.lastRun(this)
        renderTimes()
    }

    private fun renderTimes() {
        timesBox.removeAllViews()
        val times = Prefs.times(this).sorted()
        if (times.isEmpty()) {
            timesBox.addView(Ui.text(this, "Henüz saat eklenmedi", 14f, Ui.GRAY), Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 8))
        }
        for (t in times) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(Ui.text(this, "Her gün  $t", 18f), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.button(this, "Sil") { removeTime(t) }, LinearLayout.LayoutParams(Ui.dp(this, 90), Ui.WRAP))
            timesBox.addView(row, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, b = 6))
        }
    }

    private fun addTime() {
        TimePickerDialog(this, { _, h, m ->
            val s = String.format("%02d:%02d", h, m)
            val set = Prefs.times(this).toMutableSet()
            set.add(s)
            Prefs.setTimes(this, set)
            Scheduler.reschedule(this)
            renderTimes()
        }, 3, 0, true).show()
    }

    private fun removeTime(t: String) {
        val set = Prefs.times(this).toMutableSet()
        set.remove(t)
        Prefs.setTimes(this, set)
        Scheduler.reschedule(this)
        renderTimes()
    }

    private fun neededPerms(): List<String> {
        val cats = Prefs.cats(this)
        val list = ArrayList<String>()
        for (e in Engines.all) if (e.key in cats) list.addAll(e.readPerms)
        if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
        return list.distinct()
    }

    private fun onAutoToggled(on: Boolean) {
        if (!on) {
            Prefs.setAuto(this, false)
            Scheduler.reschedule(this)
            return
        }
        if (Prefs.cloudUri(this) == null) {
            autoSwitch.isChecked = false
            info("Önce klasör seç", "Otomatik yedek için önce yukarıdan bir Google Drive klasörü seçmelisin.")
            return
        }
        if (Prefs.times(this).isEmpty()) {
            toast("Şimdi en az bir saat ekle")
        }
        withStorage {
            withPerms(neededPerms()) {
                Prefs.setAuto(this, true)
                Scheduler.reschedule(this)
                if (Prefs.times(this).isEmpty()) addTime()
            }
        }
    }

    private fun askBatteryExemption() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Pil kısıtlaması zaten kaldırılmış")
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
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
                    CloudSync.backupToCloud(applicationContext, Prefs.cats(applicationContext), p)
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
