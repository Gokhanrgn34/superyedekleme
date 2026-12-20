package com.gokhan.superyedekleme

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.util.JsonWriter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import kotlin.coroutines.resume

/** Fotoğraflar: dosyalar klasör yapısı korunarak kopyalanır (aynı dosya tekrar kopyalanmaz). */
class PhotosEngine : Engine("fotograflar", "Fotoğraflar", "Fotoğraflar", "Fotograflar", "") {
    override val readPerms: List<String> =
        if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.READ_MEDIA_IMAGES)
        else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    override val writePerms: List<String> = readPerms

    private val imgUri get() = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    override fun count(ctx: Context): Int =
        ctx.contentResolver.query(imgUri, arrayOf(MediaStore.Images.Media._ID), null, null, null)
            ?.use { it.count } ?: 0

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int {
        val M = MediaStore.Images.Media
        val proj = arrayOf(M._ID, M.DISPLAY_NAME, M.RELATIVE_PATH, M.SIZE, M.DATE_MODIFIED)
        var n = 0
        var copied = 0
        ctx.contentResolver.query(imgUri, proj, null, null, "${M.DATE_ADDED} ASC")?.use { c ->
            val total = c.count
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                val rel = (c.getString(2) ?: "Pictures/").trim('/')
                val size = c.getLong(3)
                val modified = c.getLong(4) * 1000
                val out = File(File(dest, rel), name)
                n++
                if (out.exists() && out.length() == size) {
                    if (n % 25 == 0) p(n, total, "$n / $total")
                    continue
                }
                out.parentFile?.mkdirs()
                ctx.contentResolver.openInputStream(ContentUris.withAppendedId(imgUri, id))?.use { i ->
                    out.outputStream().use { o -> i.copyTo(o, 256 * 1024) }
                }
                if (modified > 0) out.setLastModified(modified)
                copied++
                p(n, total, "$n / $total  ($name)")
            }
        }
        return n
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        val M = MediaStore.Images.Media
        val cr = ctx.contentResolver
        val have = HashSet<String>()
        cr.query(imgUri, arrayOf(M.DISPLAY_NAME, M.RELATIVE_PATH), null, null, null)?.use { c ->
            while (c.moveToNext()) have.add((c.getString(1) ?: "").trim('/') + "/" + (c.getString(0) ?: ""))
        }
        val files = src.walkTopDown().filter { it.isFile }.toList()
        var added = 0
        var skipped = 0
        for ((i, f) in files.withIndex()) {
            var rel = (f.parentFile?.relativeTo(src)?.path ?: "").replace('\\', '/').trim('/')
            if (rel.isEmpty()) rel = "Pictures/Geri yüklenen"
            val top = rel.substringBefore('/')
            if (top != "DCIM" && top != "Pictures") rel = "Pictures/$rel"
            if (!have.add("$rel/${f.name}")) {
                skipped++
                continue
            }
            val cv = ContentValues().apply {
                put(M.DISPLAY_NAME, f.name)
                put(M.MIME_TYPE, mimeOf(f.name))
                put(M.RELATIVE_PATH, "$rel/")
                put(M.DATE_TAKEN, f.lastModified())
                put(M.IS_PENDING, 1)
            }
            try {
                val uri = cr.insert(imgUri, cv)
                if (uri == null) {
                    skipped++
                } else {
                    cr.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o, 256 * 1024) } }
                    val done = ContentValues().apply { put(M.IS_PENDING, 0) }
                    cr.update(uri, done, null, null)
                    added++
                }
            } catch (ex: Exception) {
                skipped++
            }
            if (i % 5 == 0) p(i + 1, files.size, "${i + 1} / ${files.size}")
        }
        return RestoreResult(added, skipped)
    }
}

/** Uygulamalar: yüklü (sistem dışı) uygulamaların APK dosyaları + liste yedeklenir. */
class AppsEngine : Engine("uygulamalar", "Uygulamaları", "Uygulamalar", "Uygulamalar", "") {

    private fun userApps(ctx: Context): List<ApplicationInfo> =
        ctx.packageManager.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != ctx.packageName }

    override fun count(ctx: Context): Int = userApps(ctx).size

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int {
        val pm = ctx.packageManager
        val apps = userApps(ctx)
        dest.mkdirs()
        var n = 0
        JsonWriter(OutputStreamWriter(FileOutputStream(File(dest, "liste.json")), Charsets.UTF_8)).use { w ->
            w.beginArray()
            for (ai in apps) {
                val label = ai.loadLabel(pm).toString()
                val ver = try {
                    pm.getPackageInfo(ai.packageName, 0).versionName ?: ""
                } catch (e: Exception) {
                    ""
                }
                w.beginObject()
                w.name("paket").value(ai.packageName)
                w.name("ad").value(label)
                w.name("surum").value(ver)
                w.endObject()
                val pdir = File(dest, ai.packageName)
                pdir.mkdirs()
                val apks = ArrayList<String>()
                apks.add(ai.sourceDir)
                ai.splitSourceDirs?.let { apks.addAll(it) }
                for (path in apks) {
                    val src = File(path)
                    val out = File(pdir, src.name)
                    if (!(out.exists() && out.length() == src.length())) {
                        try {
                            src.inputStream().use { i -> out.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
                        } catch (e: Exception) {
                            // okunamayan APK atlanır
                        }
                    }
                }
                n++
                p(n, apps.size, "$n / ${apps.size}  $label")
            }
            w.endArray()
        }
        return n
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        val pm = ctx.packageManager
        val dirs = (src.listFiles() ?: emptyArray()).filter { it.isDirectory }.sortedBy { it.name }
        var added = 0
        var skipped = 0
        for ((i, d) in dirs.withIndex()) {
            val installed = try {
                pm.getPackageInfo(d.name, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
            if (installed) {
                skipped++
                continue
            }
            val apks = (d.listFiles() ?: emptyArray()).filter { it.name.endsWith(".apk") }
            if (apks.isEmpty()) {
                skipped++
                continue
            }
            p(i + 1, dirs.size, "${d.name} kuruluyor — çıkan ekranı onayla")
            if (installApp(ctx, apks)) added++ else skipped++
        }
        return RestoreResult(
            added, skipped,
            "\n\nNot: Uygulama verileri (oyun ilerlemesi, giriş bilgileri vb.) yedeklenmez, yalnızca uygulamanın kendisi kurulur."
        )
    }

    private suspend fun installApp(ctx: Context, apks: List<File>): Boolean =
        suspendCancellableCoroutine { cont ->
            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sid = installer.createSession(params)
            val action = "com.gokhan.superyedekleme.INSTALL_$sid"
            var finished = false

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (confirm != null) ctx.startActivity(confirm)
                        }
                        PackageInstaller.STATUS_SUCCESS -> finish(c, this, true)
                        else -> finish(c, this, false)
                    }
                }

                private fun finish(c: Context, r: BroadcastReceiver, ok: Boolean) {
                    if (finished) return
                    finished = true
                    try {
                        c.unregisterReceiver(r)
                    } catch (e: Exception) {
                    }
                    if (cont.isActive) cont.resume(ok)
                }
            }
            ContextCompat.registerReceiver(
                ctx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            cont.invokeOnCancellation {
                try {
                    ctx.unregisterReceiver(receiver)
                } catch (e: Exception) {
                }
            }

            try {
                installer.openSession(sid).use { session ->
                    for (f in apks) {
                        session.openWrite(f.name, 0, f.length()).use { out ->
                            f.inputStream().use { it.copyTo(out, 256 * 1024) }
                            session.fsync(out)
                        }
                    }
                    val pi = PendingIntent.getBroadcast(
                        ctx, sid,
                        Intent(action).setPackage(ctx.packageName),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                    session.commit(pi.intentSender)
                }
            } catch (e: Exception) {
                if (!finished) {
                    finished = true
                    try {
                        ctx.unregisterReceiver(receiver)
                    } catch (x: Exception) {
                    }
                    if (cont.isActive) cont.resume(false)
                }
            }
        }
}
