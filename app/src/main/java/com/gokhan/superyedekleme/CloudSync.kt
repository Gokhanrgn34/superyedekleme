package com.gokhan.superyedekleme

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException

/**
 * Google Drive yedekleme. Kullanıcı bir kez Drive içinden klasör seçer (Android'in dosya seçicisi,
 * Google Drive uygulaması kuruluyken Drive'ı gösterir). Uygulama bu klasöre yazma iznini kalıcı saklar,
 * böylece otomatik yedek de arka planda aynı klasöre yükleyebilir. Ayrı bir Google API anahtarı gerekmez.
 */
object CloudSync {
    private const val APP_DIR = "SuperYedekleme"
    private const val KEEP_CLOUD = 7

    class Counter {
        var uploaded = 0
        var seen = 0
    }

    fun root(ctx: Context): DocumentFile? {
        val u = Prefs.cloudUri(ctx) ?: return null
        val d = DocumentFile.fromTreeUri(ctx, u) ?: return null
        return if (d.exists() && d.canWrite()) d else null
    }

    fun folderName(ctx: Context): String? {
        val u = Prefs.cloudUri(ctx) ?: return null
        return DocumentFile.fromTreeUri(ctx, u)?.name
    }

    private fun sub(parent: DocumentFile, name: String): DocumentFile =
        parent.listFiles().firstOrNull { it.isDirectory && it.name == name }
            ?: parent.createDirectory(name)
            ?: throw IOException("Drive'da klasör oluşturulamadı: $name")

    private fun put(ctx: Context, dir: DocumentFile, kids: Map<String, DocumentFile>, f: File, force: Boolean = false): Boolean {
        val old = kids[f.name]
        if (!force && old != null && !old.isDirectory && old.length() == f.length()) return false
        old?.delete()
        val df = dir.createFile("application/octet-stream", f.name)
            ?: throw IOException("Drive dosyası oluşturulamadı: ${f.name}")
        val os = ctx.contentResolver.openOutputStream(df.uri, "w")
            ?: throw IOException("Drive dosyasına yazılamadı: ${f.name}")
        os.use { o -> f.inputStream().use { it.copyTo(o, 256 * 1024) } }
        return true
    }

    private fun uploadTree(ctx: Context, local: File, dir: DocumentFile, st: Counter, p: Progress) {
        val kids = HashMap<String, DocumentFile>()
        for (k in dir.listFiles()) {
            val n = k.name
            if (n != null) kids[n] = k
        }
        for (f in (local.listFiles() ?: emptyArray()).sortedBy { it.name }) {
            if (f.isDirectory) {
                val existing = kids[f.name]
                val sd = if (existing != null && existing.isDirectory) existing
                else dir.createDirectory(f.name) ?: throw IOException("Drive'da klasör oluşturulamadı: ${f.name}")
                uploadTree(ctx, f, sd, st, p)
            } else {
                if (put(ctx, dir, kids, f)) st.uploaded++
                st.seen++
                if (st.seen % 3 == 0) p(st.seen, 0, "Drive'a yükleniyor: ${f.name}")
            }
        }
    }

    private fun pruneCloud(dir: DocumentFile, e: Engine) {
        dir.listFiles()
            .filter { it.isFile && (it.name ?: "").startsWith(e.key + "_") }
            .sortedByDescending { it.name ?: "" }
            .drop(KEEP_CLOUD)
            .forEach { it.delete() }
    }

    /**
     * Seçili kategorileri yerele yedekler; [toCloud] açıksa Drive klasörüne de yükler.
     * [instant] true ise yedek her zaman aynı "_anlik" dosyasının üzerine yazılır.
     */
    suspend fun backupToCloud(
        ctx: Context,
        keys: Collection<String>,
        toCloud: Boolean = true,
        instant: Boolean = false,
        p: Progress
    ): String {
        val root = if (toCloud) {
            root(ctx) ?: return "Google Drive klasörü seçili değil ya da yazılamıyor. Bulut yedekleme ekranından klasörü yeniden seç."
        } else null
        val top = root?.let { sub(it, APP_DIR) }
        val sb = StringBuilder()
        for (e in Engines.all.filter { it.key in keys }) {
            try {
                if (!ctx.has(e.readPerms)) {
                    sb.append("• ${e.label}: izin verilmemiş, atlandı\n")
                    continue
                }
                p(0, 0, "${e.label} yedekleniyor...")
                val target = if (instant && !e.folderBased) File(Store.dir(ctx, e), "${e.key}_anlik.${e.ext}")
                else Store.newTarget(ctx, e)
                val n = e.backup(ctx, target, p)
                Prefs.setLast(ctx, e.key, System.currentTimeMillis(), n)
                if (top == null) {
                    if (!instant) Store.prune(ctx, e)
                    sb.append("• ${e.label}: $n kayıt yedeklendi (yalnızca telefonda)\n")
                    continue
                }
                val dir = sub(top, e.dirName)
                if (e.folderBased) {
                    val c = Counter()
                    uploadTree(ctx, target, dir, c, p)
                    sb.append("• ${e.label}: $n öğe, ${c.uploaded} yeni dosya Drive'a yüklendi\n")
                } else {
                    p(0, 0, "${e.label} Drive'a yükleniyor...")
                    val kids = HashMap<String, DocumentFile>()
                    for (k in dir.listFiles()) {
                        val kn = k.name
                        if (kn != null) kids[kn] = k
                    }
                    put(ctx, dir, kids, target, force = instant)
                    pruneCloud(dir, e)
                    if (!instant) Store.prune(ctx, e)
                    sb.append("• ${e.label}: $n kayıt Drive'a yüklendi\n")
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                sb.append("• ${e.label}: HATA — ${ex.message ?: ex.javaClass.simpleName}\n")
            }
        }
        val mode = if (instant) "Anında yedek" else if (toCloud) "Yedek + Drive" else "Yedek"
        val out = (Store.fmtDate(System.currentTimeMillis()) + " · " + mode + "\n" + sb).trim()
        Prefs.setLastRun(ctx, out)
        return out
    }

    private fun copyDoc(ctx: Context, doc: DocumentFile, out: File) {
        out.parentFile?.mkdirs()
        val input = ctx.contentResolver.openInputStream(doc.uri) ?: throw IOException("Drive dosyası okunamadı: ${doc.name}")
        input.use { i -> out.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
    }

    private fun downloadTree(ctx: Context, dir: DocumentFile, local: File, c: Counter, p: Progress) {
        for (k in dir.listFiles()) {
            val n = k.name ?: continue
            val out = File(local, n)
            if (k.isDirectory) {
                out.mkdirs()
                downloadTree(ctx, k, out, c, p)
            } else if (!(out.exists() && out.length() == k.length())) {
                copyDoc(ctx, k, out)
                c.uploaded++
                if (c.uploaded % 3 == 0) p(c.uploaded, 0, "İndiriliyor: $n")
            }
        }
    }

    /** Drive'daki en yeni yedekleri telefondaki yedek klasörüne indirir (sonra kategori ekranından geri yüklenir). */
    suspend fun downloadFromCloud(ctx: Context, p: Progress): String {
        val root = root(ctx) ?: return "Google Drive klasörü seçili değil ya da okunamıyor."
        val top = root.listFiles().firstOrNull { it.isDirectory && it.name == APP_DIR }
            ?: return "Seçtiğin Drive klasöründe '$APP_DIR' klasörü bulunamadı. Önce buluta yedek almalısın."
        val sb = StringBuilder()
        for (e in Engines.all) {
            val dir = top.listFiles().firstOrNull { it.isDirectory && it.name == e.dirName } ?: continue
            try {
                p(0, 0, "${e.label} indiriliyor...")
                val local = Store.dir(ctx, e)
                if (e.folderBased) {
                    val c = Counter()
                    downloadTree(ctx, dir, local, c, p)
                    sb.append("• ${e.label}: ${c.uploaded} yeni dosya indirildi\n")
                } else {
                    val newest = dir.listFiles()
                        .filter { it.isFile && (it.name ?: "").endsWith("." + e.ext) }
                        .maxByOrNull { it.name ?: "" }
                    if (newest == null) {
                        sb.append("• ${e.label}: bulutta yedek yok\n")
                    } else {
                        val out = File(local, newest.name ?: "${e.key}_bulut.${e.ext}")
                        if (!out.exists()) copyDoc(ctx, newest, out)
                        sb.append("• ${e.label}: ${out.name} indirildi\n")
                    }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                sb.append("• ${e.label}: HATA — ${ex.message ?: ex.javaClass.simpleName}\n")
            }
        }
        if (sb.isEmpty()) return "Bulutta indirilecek yedek bulunamadı."
        return sb.toString().trim() +
            "\n\nİndirilenler telefondaki yedek klasörüne kondu. Şimdi ana menüden ilgili kategoriye girip GERİ YÜKLE'ye basabilirsin."
    }
}
