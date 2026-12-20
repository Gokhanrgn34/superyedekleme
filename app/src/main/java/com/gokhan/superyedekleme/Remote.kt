package com.gokhan.superyedekleme

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

/** Bulut hedefi: Google Drive REST API'si ya da Android'in Drive klasör bağlantısı (SAF). */
interface Remote {
    /** Yedeklerin konduğu ana klasörün kimliği. [create] false ise yoksa null döner. */
    fun top(create: Boolean): String?
    fun list(parentId: String): List<DriveApi.Item>
    fun findDir(parentId: String, name: String): String?
    fun createDir(parentId: String, name: String): String
    fun findOrCreateDir(parentId: String, name: String): String
    fun upload(parentId: String, f: File, existingId: String?)
    fun download(id: String, out: File)
    fun delete(id: String)
}

/** Kullanıcının dosya seçicide Drive'dan seçtiği klasöre yazar (Drive uygulaması kuruluyken hesap seçimi Drive'ın kendi ekranındadır). */
class SafRemote(private val ctx: Context) : Remote {
    private val docs = HashMap<String, DocumentFile>()

    private fun reg(d: DocumentFile): String {
        val id = d.uri.toString()
        docs[id] = d
        return id
    }

    private fun doc(id: String): DocumentFile = docs[id] ?: throw IOException("Klasör bulunamadı")

    override fun top(create: Boolean): String? {
        val u = Prefs.cloudUri(ctx) ?: throw IOException("Drive klasörü seçilmedi. Bulut yedekleme ekranından klasör seç.")
        val d = DocumentFile.fromTreeUri(ctx, u)
        if (d == null || !d.exists() || !d.canWrite()) {
            throw IOException("Seçili Drive klasörüne erişilemiyor. Bulut yedekleme ekranından klasörü yeniden seç.")
        }
        return reg(d)
    }

    override fun list(parentId: String): List<DriveApi.Item> {
        val out = ArrayList<DriveApi.Item>()
        for (k in doc(parentId).listFiles()) {
            val n = k.name ?: continue
            out.add(DriveApi.Item(reg(k), n, k.isDirectory, k.length()))
        }
        return out
    }

    override fun findDir(parentId: String, name: String): String? =
        list(parentId).firstOrNull { it.isDir && it.name == name }?.id

    override fun createDir(parentId: String, name: String): String {
        val d = doc(parentId).createDirectory(name) ?: throw IOException("Drive'da klasör oluşturulamadı: $name")
        return reg(d)
    }

    override fun findOrCreateDir(parentId: String, name: String): String =
        findDir(parentId, name) ?: createDir(parentId, name)

    override fun upload(parentId: String, f: File, existingId: String?) {
        if (existingId != null) docs[existingId]?.delete()
        val df = doc(parentId).createFile("application/octet-stream", f.name)
            ?: throw IOException("Drive dosyası oluşturulamadı: ${f.name}")
        val os = ctx.contentResolver.openOutputStream(df.uri, "w")
            ?: throw IOException("Drive dosyasına yazılamadı: ${f.name}")
        os.use { o -> f.inputStream().use { it.copyTo(o, 256 * 1024) } }
    }

    override fun download(id: String, out: File) {
        out.parentFile?.mkdirs()
        val i = ctx.contentResolver.openInputStream(doc(id).uri) ?: throw IOException("Drive dosyası okunamadı")
        i.use { inp -> out.outputStream().use { o -> inp.copyTo(o, 256 * 1024) } }
    }

    override fun delete(id: String) {
        docs[id]?.delete()
    }
}
