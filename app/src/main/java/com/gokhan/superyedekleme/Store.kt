package com.gokhan.superyedekleme

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Yerel yedek klasörü ve yardımcı biçimlendirme fonksiyonları. */
object Store {
    val TR: Locale = Locale("tr", "TR")

    fun hasFullAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun defaultRoot(ctx: Context): File {
        val base = if (hasFullAccess(ctx)) Environment.getExternalStorageDirectory()
        else (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
        return File(base, "Yedek/SuperYedekleme")
    }

    fun root(ctx: Context): File {
        val custom = Prefs.rootPath(ctx)
        if (custom != null && hasFullAccess(ctx)) {
            val f = File(custom)
            f.mkdirs()
            if (f.isDirectory && f.canWrite()) return f
        }
        val r = defaultRoot(ctx)
        r.mkdirs()
        return r
    }

    fun shown(f: File): String = f.path.replace("/storage/emulated/0", "/sdcard")

    fun dir(ctx: Context, e: Engine): File {
        val d = File(root(ctx), e.dirName)
        d.mkdirs()
        return d
    }

    fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())

    /** Yedeğin yazılacağı hedef: dosya tabanlıysa yeni tarihli dosya, klasör tabanlıysa klasörün kendisi. */
    fun newTarget(ctx: Context, e: Engine): File =
        if (e.folderBased) dir(ctx, e) else File(dir(ctx, e), "${e.key}_${stamp()}.${e.ext}")

    fun list(ctx: Context, e: Engine): List<File> {
        val d = File(root(ctx), e.dirName)
        if (!d.exists()) return emptyList()
        return if (e.folderBased) {
            if (d.walkTopDown().any { it.isFile }) listOf(d) else emptyList()
        } else {
            (d.listFiles() ?: emptyArray())
                .filter { it.isFile && it.name.endsWith("." + e.ext) }
                .sortedByDescending { it.lastModified() }
        }
    }

    fun prune(ctx: Context, e: Engine, keep: Int = 10) {
        if (e.folderBased) return
        list(ctx, e).drop(keep).forEach { it.delete() }
    }

    fun deleteBackups(ctx: Context, e: Engine) {
        val d = File(root(ctx), e.dirName)
        d.deleteRecursively()
        Prefs.clearLast(ctx, e.key)
    }

    fun sizeOf(f: File): Long =
        if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun fmtSize(b: Long): String {
        val kb = b / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1 -> String.format(TR, "%.2f GB", gb)
            mb >= 1 -> String.format(TR, "%.1f MB", mb)
            kb >= 1 -> String.format(TR, "%.0f KB", kb)
            else -> "$b B"
        }
    }

    fun fmtDate(ms: Long): String = SimpleDateFormat("dd.MM.yyyy HH:mm", TR).format(Date(ms))

    fun lastText(ctx: Context, e: Engine): String {
        val t = if (e.folderBased) Prefs.lastBackup(ctx, e.key)
        else (list(ctx, e).firstOrNull()?.lastModified() ?: 0L)
        return if (t <= 0L) "Yedek yok"
        else "Yedek: " + SimpleDateFormat("dd.MM HH:mm", TR).format(Date(t))
    }
}
