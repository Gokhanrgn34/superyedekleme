package com.gokhan.superyedekleme

import android.content.Context
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Zips {
    /** [dirs] içindeki tüm dosyaları, [root] klasörüne göre göreli yollarla zip'ler. */
    fun zipDirs(root: File, dirs: List<File>, out: File, p: Progress) {
        val files = dirs.flatMap { d -> d.walkTopDown().filter { it.isFile }.toList() }
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { z ->
            for ((i, f) in files.withIndex()) {
                val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                z.putNextEntry(ZipEntry(rel))
                f.inputStream().use { it.copyTo(z, 256 * 1024) }
                z.closeEntry()
                if (i % 5 == 0) p(i + 1, files.size, "${i + 1} / ${files.size}")
            }
        }
    }

    /** Zip dosyasını [root] altına açar (zip-slip korumalı). Açılan dosya sayısını döndürür. */
    fun unzip(ctx: Context, uri: Uri, root: File, p: Progress): Int {
        var n = 0
        val rootPath = root.canonicalPath + File.separator
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("Dosya açılamadı")
        ZipInputStream(input.buffered()).use { z ->
            var entry = z.nextEntry
            while (entry != null) {
                val out = File(root, entry.name)
                if (out.canonicalPath.startsWith(rootPath) && !entry.isDirectory) {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { z.copyTo(it, 256 * 1024) }
                    n++
                    if (n % 5 == 0) p(n, -1, "$n dosya açıldı")
                }
                z.closeEntry()
                entry = z.nextEntry
            }
        }
        return n
    }
}
