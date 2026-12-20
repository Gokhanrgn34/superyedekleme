package com.gokhan.superyedekleme

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.Manifest
import android.graphics.Color
import android.widget.LinearLayout
import android.widget.ProgressBar
import java.io.File

abstract class BaseActivity : AppCompatActivity() {

    // ------------------------------------------------------------------ izinler
    private var permThen: (() -> Unit)? = null
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val then = permThen
            permThen = null
            if (res.values.all { it }) then?.invoke()
            else toast("Gerekli izinler verilmedi. Ayarlar > Uygulamalar > Süper Yedekleme > İzinler bölümünden ver.")
        }

    fun withPerms(perms: List<String>, then: () -> Unit) {
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            then()
        } else {
            permThen = then
            permLauncher.launch(missing.toTypedArray())
        }
    }

    private var storageAsked = false
    private var storageThen: (() -> Unit)? = null
    private val storageLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val t = storageThen
            storageThen = null
            t?.invoke()
        }

    /** Yedeklerin /sdcard/Yedek/SuperYedekleme altına yazılabilmesi için "tüm dosyalara erişim" izni. */
    fun withStorage(then: () -> Unit) {
        if (Store.hasFullAccess(this) || storageAsked) {
            then()
            return
        }
        if (Build.VERSION.SDK_INT < 30) {
            storageAsked = true
            withPerms(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), then)
            return
        }
        storageAsked = true
        AlertDialog.Builder(this)
            .setTitle("Tüm dosyalara erişim")
            .setMessage(
                "Yedekleri /sdcard/Yedek/SuperYedekleme klasörüne kaydetmek için \"Tüm dosyalara erişim\" iznini aç. " +
                    "Böylece uygulamayı silsen bile yedeklerin telefonda kalır.\n\n" +
                    "İzin vermezsen yedekler uygulamanın kendi klasörüne yazılır (uygulama silinirse onlar da gider)."
            )
            .setCancelable(false)
            .setPositiveButton("İzin ver") { _, _ ->
                storageThen = then
                val uri = Uri.parse("package:$packageName")
                try {
                    storageLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, uri))
                } catch (e: Exception) {
                    storageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
            .setNegativeButton("Uygulama klasörünü kullan") { _, _ -> then() }
            .show()
    }

    // ------------------------------------------------------------------ yardımcılar
    fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    }

    fun info(title: String, msg: String) {
        val tv = TextView(this).apply {
            text = msg
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(Ui.dp(this@BaseActivity, 24), Ui.dp(this@BaseActivity, 8), Ui.dp(this@BaseActivity, 24), 0)
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("Tamam", null).show()
    }

    fun confirm(title: String, msg: String, okLabel: String = "Evet", ok: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(okLabel) { _, _ -> ok() }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    fun share(files: List<File>, mime: String = "*/*") {
        val uris = ArrayList<Uri>()
        for (f in files) uris.add(FileProvider.getUriForFile(this, "$packageName.fileprovider", f))
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        i.type = mime
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Gönder / Google Drive'a kaydet"))
    }

    /** İlerleme penceresiyle bir işi arka planda çalıştırır; bitince sonucu gösterir. */
    fun runJob(title: String, onDone: (() -> Unit)? = null, job: suspend (Progress) -> String) {
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        val msg = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            text = "Hazırlanıyor..."
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(this@BaseActivity, 24), Ui.dp(this@BaseActivity, 16), Ui.dp(this@BaseActivity, 24), 0)
            addView(bar, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            addView(msg, Ui.lp(this@BaseActivity, Ui.MATCH, Ui.WRAP, t = 12))
        }
        val dlg = AlertDialog.Builder(this).setTitle(title).setView(box).setCancelable(false).create()
        dlg.show()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    job { done, total, text ->
                        runOnUiThread {
                            if (total > 0) {
                                bar.isIndeterminate = false
                                bar.max = total
                                bar.progress = done
                            } else {
                                bar.isIndeterminate = true
                            }
                            msg.text = text
                        }
                    }
                }
            } catch (e: Exception) {
                "Hata: ${e.message ?: e.javaClass.simpleName}"
            }
            try {
                dlg.dismiss()
            } catch (e: Exception) {
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            info(title, result)
            onDone?.invoke()
            onJobFinished()
        }
    }

    open fun onJobFinished() {}
}
