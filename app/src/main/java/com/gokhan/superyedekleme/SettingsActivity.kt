package com.gokhan.superyedekleme

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import java.io.File

/** Ayarlar: yedek klasörü, Google Drive'a gönder/gönderme, kategori başına anında ve zamanlanmış yedek, saatler. */
class SettingsActivity : BaseActivity() {
    private lateinit var content: LinearLayout

    // Anında yedek yalnızca veritabanı değişikliği izlenebilen kategoriler için.
    private val instantKeys = setOf("kisiler", "mesajlar", "arama")

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) onFolderPicked(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = Ui.screen(this, "Ayarlar", true)
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    // ------------------------------------------------------------------ yardımcılar
    private fun section(s: String): TextView =
        Ui.text(this, s, 18f, Ui.BAR).apply { setTypeface(typeface, Typeface.BOLD) }

    private fun note(s: String): TextView = Ui.text(this, s, 12f, Ui.GRAY)

    private fun sw(label: String, on: Boolean, change: (Boolean) -> Unit): SwitchCompat =
        SwitchCompat(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 16f
            isChecked = on
            setOnCheckedChangeListener { _, c -> change(c) }
        }

    private fun setIn(name: String, key: String, on: Boolean) {
        val s = Prefs.getSet(this, name, emptySet()).toMutableSet()
        if (on) s.add(key) else s.remove(key)
        Prefs.putSet(this, name, s)
        Scheduler.reschedule(this)
    }

    private fun neededPerms(e: Engine): List<String> {
        val l = ArrayList(e.readPerms)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun toggle(name: String, e: Engine, on: Boolean) {
        if (!on) {
            setIn(name, e.key, false)
            render()
            return
        }
        withStorage {
            withPerms(neededPerms(e)) {
                setIn(name, e.key, true)
                if (name == "sched" && Prefs.times(this).isEmpty()) {
                    toast("Aşağıdan en az bir yedekleme saati ekle")
                }
                render()
            }
        }
    }

    // ------------------------------------------------------------------ ekran
    private fun render() {
        content.removeAllViews()
        val full = Ui.MATCH
        val wrap = Ui.WRAP

        // ---- Yedekleme klasörü
        content.addView(section("Yedekleme klasörü"), Ui.lp(this, full, wrap, t = 4, b = 6))
        content.addView(
            Ui.text(this, Store.shown(Store.root(this)), 15f, Ui.ORANGE),
            Ui.lp(this, full, wrap, l = 4, b = 8)
        )
        content.addView(Ui.button(this, "Klasör seç") { pickFolder() }, Ui.lp(this, full, wrap))
        if (Prefs.rootPath(this) != null) {
            content.addView(
                Ui.button(this, "Varsayılan klasöre dön") {
                    Prefs.setRootPath(this, null)
                    render()
                },
                Ui.lp(this, full, wrap, t = 10)
            )
        }
        content.addView(
            note("Seçtiğin klasör yedeklerin ana klasörü olur (içinde Kisiler, Mesajlar gibi alt klasörler açılır). Eski yedekler yeni klasöre taşınmaz."),
            Ui.lp(this, full, wrap, l = 4, t = 6)
        )

        // ---- Google Drive
        content.addView(section("Google Drive"), Ui.lp(this, full, wrap, t = 24, b = 6))
        content.addView(
            sw("Yedekleri Google Drive'a gönder", Prefs.driveSend(this)) { c ->
                Prefs.setDriveSend(this, c)
                Scheduler.reschedule(this)
                render()
            },
            Ui.lp(this, full, wrap, l = 4, r = 4, b = 6)
        )
        val driveName = CloudSync.folderName(this)
        content.addView(
            Ui.text(
                this,
                if (Prefs.cloudUri(this) == null) "Drive klasörü seçilmedi"
                else "Drive klasörü: ${driveName ?: "erişilemiyor"}",
                14f, Color.WHITE
            ),
            Ui.lp(this, full, wrap, l = 4, b = 6)
        )
        content.addView(
            Ui.button(this, "Drive klasörünü seç / bulut ekranı") {
                startActivity(Intent(this, CloudActivity::class.java))
            },
            Ui.lp(this, full, wrap)
        )
        content.addView(
            note("Kapalıyken otomatik ve anında yedekler yalnızca telefondaki yedek klasörüne yazılır, Drive'a gönderilmez."),
            Ui.lp(this, full, wrap, l = 4, t = 6)
        )

        // ---- Kategori bazlı
        content.addView(section("Yedekleme seçenekleri"), Ui.lp(this, full, wrap, t = 24, b = 2))
        content.addView(
            note("Anında: veri değişince kısa süre sonra yedeklenir. Zamanlanmış: aşağıdaki saatlerde yedeklenir."),
            Ui.lp(this, full, wrap, l = 4, b = 8)
        )
        val inst = Prefs.instant(this)
        val sched = Prefs.sched(this)
        for (e in Engines.all) {
            val box = Ui.card(this)
            box.addView(Ui.text(this, e.label, 17f).apply { setTypeface(typeface, Typeface.BOLD) })
            if (e.key in instantKeys) {
                box.addView(
                    sw("Anında yedekle", e.key in inst) { c -> toggle("instant", e, c) },
                    Ui.lp(this, full, wrap, t = 6)
                )
            }
            box.addView(
                sw("Zamanlanmış otomatik yedek", e.key in sched) { c -> toggle("sched", e, c) },
                Ui.lp(this, full, wrap, t = 6)
            )
            content.addView(box, Ui.lp(this, full, wrap, b = 10))
        }

        // ---- Saatler
        content.addView(section("Otomatik yedekleme saatleri"), Ui.lp(this, full, wrap, t = 16, b = 6))
        val times = Prefs.times(this).sorted()
        if (times.isEmpty()) {
            content.addView(note("Henüz saat eklenmedi"), Ui.lp(this, full, wrap, l = 4, b = 8))
        }
        for (t in times) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(Ui.text(this, "Her gün  $t", 18f), LinearLayout.LayoutParams(0, wrap, 1f))
            row.addView(
                Ui.button(this, "Sil") { removeTime(t) },
                LinearLayout.LayoutParams(Ui.dp(this, 90), wrap)
            )
            content.addView(row, Ui.lp(this, full, wrap, l = 4, b = 6))
        }
        content.addView(Ui.button(this, "Saat ekle") { addTime() }, Ui.lp(this, full, wrap))

        val wifi = CheckBox(this).apply {
            text = "Drive'a sadece Wi-Fi'da yükle (mobil veri harcama)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.wifiOnly(this@SettingsActivity)
            setOnCheckedChangeListener { _, c ->
                Prefs.setWifiOnly(this@SettingsActivity, c)
                Scheduler.reschedule(this@SettingsActivity)
            }
        }
        content.addView(wifi, Ui.lp(this, full, wrap, l = 4, t = 8))
        content.addView(
            Ui.button(this, "Pil kısıtlamasını kaldır") { askBatteryExemption() },
            Ui.lp(this, full, wrap, t = 8)
        )
        content.addView(
            note(
                "Xiaomi/HyperOS'ta otomatik ve anında yedeğin çalışması için: Ayarlar > Uygulamalar > Süper Yedekleme > Otomatik başlat'ı aç ve Pil tasarrufu'nu \"Kısıtlama yok\" yap. " +
                    "Android arka plan işlerini pil durumuna göre birkaç dakika kaydırabilir."
            ),
            Ui.lp(this, full, wrap, l = 4, t = 6)
        )

        // ---- Son işlem + imza
        content.addView(section("Son otomatik işlem"), Ui.lp(this, full, wrap, t = 24, b = 6))
        content.addView(Ui.text(this, Prefs.lastRun(this), 14f, Ui.ORANGE), Ui.lp(this, full, wrap, l = 4))

        val sign = Ui.text(this, "Bu uygulama Gökhan Ergün tarafından yapılmıştır", 14f, Ui.GRAY)
        sign.gravity = Gravity.CENTER
        content.addView(sign, Ui.lp(this, full, wrap, t = 28, b = 8))
    }

    // ------------------------------------------------------------------ klasör seçimi
    private fun pickFolder() {
        withStorage {
            if (!Store.hasFullAccess(this)) {
                info(
                    "İzin gerekli",
                    "İstediğin klasörü kullanabilmek için \"Tüm dosyalara erişim\" izni gerekiyor. Ayarlar > Uygulamalar > Süper Yedekleme > İzinler bölümünden ver, sonra tekrar dene."
                )
            } else {
                folderPicker.launch(null)
            }
        }
    }

    private fun onFolderPicked(uri: Uri) {
        val docId = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (e: Exception) {
            null
        }
        if (docId == null) {
            toast("Klasör okunamadı")
            return
        }
        val vol = docId.substringBefore(':')
        val rel = docId.substringAfter(':', "")
        val base = if (vol == "primary") Environment.getExternalStorageDirectory() else File("/storage/$vol")
        val dir = if (rel.isEmpty()) base else File(base, rel)
        dir.mkdirs()
        if (!dir.isDirectory || !dir.canWrite()) {
            info("Klasör yazılamıyor", "Bu klasöre yazılamıyor: ${dir.path}\nBaşka bir klasör seç.")
            return
        }
        Prefs.setRootPath(this, dir.path)
        toast("Yedek klasörü: " + Store.shown(dir))
        render()
    }

    // ------------------------------------------------------------------ saatler
    private fun addTime() {
        TimePickerDialog(this, { _, h, m ->
            val set = Prefs.times(this).toMutableSet()
            set.add(String.format("%02d:%02d", h, m))
            Prefs.setTimes(this, set)
            Scheduler.reschedule(this)
            render()
        }, 3, 0, true).show()
    }

    private fun removeTime(t: String) {
        val set = Prefs.times(this).toMutableSet()
        set.remove(t)
        Prefs.setTimes(this, set)
        Scheduler.reschedule(this)
        render()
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
}
