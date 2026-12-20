package com.gokhan.superyedekleme

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import java.io.File
import java.util.Locale

class MainActivity : BaseActivity() {
    private lateinit var usedView: View
    private lateinit var freeView: View
    private lateinit var usedTv: TextView
    private lateinit var freeTv: TextView
    private lateinit var pathTv: TextView

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                withStorage {
                    runJob("Zip içe aktarılıyor") { p ->
                        val n = Zips.unzip(applicationContext, uri, Store.root(applicationContext), p)
                        "$n dosya içe aktarıldı.\n\nŞimdi ilgili kategori ekranından GERİ YÜKLE'ye basarak verileri telefona yükleyebilirsin."
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = Ui.screen(this, getString(R.string.app_name), false, R.drawable.ic_settings) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Hafıza çubuğu
        val bar = FrameLayout(this)
        val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        usedView = View(this).apply { setBackgroundColor(Ui.BLUE) }
        freeView = View(this).apply { setBackgroundColor(Ui.GRAY) }
        split.addView(usedView, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        split.addView(freeView, LinearLayout.LayoutParams(0, Ui.MATCH, 1f))
        bar.addView(split, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        usedTv = Ui.text(this, "", 20f)
        freeTv = Ui.text(this, "", 20f)
        bar.addView(
            usedTv,
            FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = Ui.dp(this@MainActivity, 8)
            }
        )
        bar.addView(
            freeTv,
            FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = Ui.dp(this@MainActivity, 8)
            }
        )
        content.addView(bar, Ui.lp(this, Ui.MATCH, Ui.dp(this, 40), t = 4))

        pathTv = Ui.text(this, "", 16f, Ui.ORANGE).apply { gravity = Gravity.CENTER }
        content.addView(pathTv, Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 28, b = 24))

        // 2 sütunlu menü kartı
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.CARD, Ui.dp(this@MainActivity, 24).toFloat())
        }
        data class Item(val label: String, val icon: Int, val action: () -> Unit)

        fun openCat(key: String) {
            startActivity(Intent(this, CategoryActivity::class.java).putExtra("key", key))
        }

        val items = listOf(
            Item("Uygulamaları", R.drawable.ic_app) { openCat("uygulamalar") },
            Item("Mesajları", R.drawable.ic_sms) { openCat("mesajlar") },
            Item("Kişileri", R.drawable.ic_contacts) { openCat("kisiler") },
            Item("Arama Kayıtlarını", R.drawable.ic_calls) { openCat("arama") },
            Item("Takvimleri", R.drawable.ic_calendar) { openCat("takvim") },
            Item("Fotoğraflar", R.drawable.ic_photo) { openCat("fotograflar") },
            Item("Bulut yedekleme", R.drawable.ic_cloud) {
                startActivity(Intent(this, CloudActivity::class.java))
            },
            Item("Yedek aktarma", R.drawable.ic_transfer) { transferDialog() }
        )

        fun cell(item: Item): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(this@MainActivity, 18), 0, Ui.dp(this@MainActivity, 14))
                background = Ui.ripple(Ui.rounded(0x00000000, 0f))
                setOnClickListener { item.action() }
                addView(
                    ImageView(this@MainActivity).apply { setImageResource(item.icon) },
                    LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 48), Ui.dp(this@MainActivity, 48))
                )
                addView(
                    Ui.text(this@MainActivity, item.label, 19f).apply { gravity = Gravity.CENTER },
                    Ui.lp(this@MainActivity, Ui.WRAP, Ui.WRAP, t = 8)
                )
            }

        for (r in 0 until items.size step 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(cell(items[r]), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val sep = View(this).apply { setBackgroundColor(Ui.LINE) }
            row.addView(sep, LinearLayout.LayoutParams(Ui.dp(this, 1), Ui.MATCH))
            row.addView(cell(items[r + 1]), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            if (r > 0) {
                val hl = View(this).apply { setBackgroundColor(Ui.LINE) }
                card.addView(hl, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 1)))
            }
            card.addView(row, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        }
        content.addView(card, Ui.lp(this, Ui.MATCH, Ui.WRAP, l = 4, r = 4))

        val sign = Ui.text(this, "Bu uygulama Gökhan Ergün tarafından yapılmıştır", 14f, Ui.GRAY)
        sign.gravity = Gravity.CENTER
        content.addView(sign, Ui.lp(this, Ui.MATCH, Ui.WRAP, t = 24, b = 8))
    }

    override fun onResume() {
        super.onResume()
        refreshStorage()
        Scheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !notifAsked
        ) {
            notifAsked = true
            withPerms(listOf(Manifest.permission.POST_NOTIFICATIONS)) { }
        }
    }

    private var notifAsked = false

    private fun gb(b: Long): String = String.format(Locale("tr", "TR"), "%.1f", b / 1073741824.0) + "GB"

    private fun refreshStorage() {
        val st = StatFs(Environment.getExternalStorageDirectory().path)
        val total = st.totalBytes
        val free = st.availableBytes
        val used = (total - free).coerceAtLeast(1L)
        (usedView.layoutParams as LinearLayout.LayoutParams).weight = used.toFloat()
        (freeView.layoutParams as LinearLayout.LayoutParams).weight = free.coerceAtLeast(1L).toFloat()
        usedView.requestLayout()
        usedTv.text = "Hafıza:" + gb(used)
        freeTv.text = "Boş:" + gb(free)
        pathTv.text = "Yedekleme Yolu:" + Store.shown(Store.root(this))
    }

    // ------------------------------------------------------------------ yedek aktarma
    private fun transferDialog() {
        val opts = arrayOf("Yedekleri zip yapıp gönder (başka telefona / Drive'a)", "Zip dosyasından yedek içe aktar")
        AlertDialog.Builder(this)
            .setTitle("Yedek aktarma")
            .setItems(opts) { _, i ->
                if (i == 0) pickCategoriesToZip()
                else importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun pickCategoriesToZip() {
        val engines = Engines.all
        val labels = engines.map { it.label }.toTypedArray()
        val checked = BooleanArray(engines.size) { engines[it].key != "fotograflar" && engines[it].key != "uygulamalar" }
        AlertDialog.Builder(this)
            .setTitle("Zip'e neler eklensin?")
            .setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("Hazırla ve gönder") { _, _ ->
                withStorage {
                    var out: File? = null
                    runJob(
                        "Zip hazırlanıyor",
                        onDone = { out?.let { share(listOf(it), "application/zip") } }
                    ) { p ->
                        val root = Store.root(applicationContext)
                        val dirs = engines.filterIndexed { i, _ -> checked[i] }
                            .map { File(root, it.dirName) }.filter { it.exists() }
                        if (dirs.isEmpty()) return@runJob "Seçtiğin kategorilerde yedek yok. Önce yedek al."
                        val f = File(cacheDir, "SuperYedek_${Store.stamp()}.zip")
                        Zips.zipDirs(root, dirs, f, p)
                        out = f
                        "Zip hazır (${Store.fmtSize(f.length())}). Açılan paylaşım menüsünden Google Drive'ı veya başka bir uygulamayı seçebilirsin."
                    }
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }
}
