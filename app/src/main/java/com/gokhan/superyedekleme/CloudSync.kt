package com.gokhan.superyedekleme

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Google Drive yedekleme. Kullanıcı Google hesabıyla giriş yapar; uygulama Drive'ında ("Drive'ım" altında)
 * seçilen adda bir klasör açar ve yedekleri onun içine yükler.
 */
object CloudSync {
    private const val KEEP_CLOUD = 7

    class Counter {
        var uploaded = 0
        var seen = 0
    }

    fun remote(ctx: Context): Remote = if (Prefs.cloudMode(ctx) == "google") DriveApi(ctx) else SafRemote(ctx)

    /** Bulut hedefi kullanıma hazır mı? */
    fun ready(ctx: Context): Boolean =
        if (Prefs.cloudMode(ctx) == "google") DriveApi.signedIn(ctx) else Prefs.cloudUri(ctx) != null

    fun status(ctx: Context): String {
        if (Prefs.cloudMode(ctx) == "google") {
            val a = DriveApi.account(ctx) ?: return "Google hesabı seçilmedi"
            return "${a.email ?: "Google hesabı"}  →  Drive / ${Prefs.driveFolder(ctx)}"
        }
        val u = Prefs.cloudUri(ctx) ?: return "Drive klasörü seçilmedi"
        val n = DocumentFile.fromTreeUri(ctx, u)?.name
        return if (n == null) "Seçili Drive klasörüne erişilemiyor" else "Drive klasörü: $n"
    }

    private fun uploadTree(d: Remote, local: File, dirId: String, st: Counter, p: Progress) {
        val kids = d.list(dirId).associateBy { it.name }
        for (f in (local.listFiles() ?: emptyArray()).sortedBy { it.name }) {
            if (f.isDirectory) {
                val ex = kids[f.name]
                val sid = if (ex != null && ex.isDir) ex.id else d.createDir(dirId, f.name)
                uploadTree(d, f, sid, st, p)
            } else {
                val old = kids[f.name]
                if (!(old != null && !old.isDir && old.size == f.length())) {
                    d.upload(dirId, f, old?.id)
                    st.uploaded++
                }
                st.seen++
                if (st.seen % 3 == 0) p(st.seen, 0, "Drive'a yükleniyor: ${f.name}")
            }
        }
    }

    private fun pruneCloud(d: Remote, dirId: String, e: Engine) {
        d.list(dirId)
            .filter { !it.isDir && it.name.startsWith(e.key + "_") && it.name != "${e.key}_anlik.${e.ext}" }
            .sortedByDescending { it.name }
            .drop(KEEP_CLOUD)
            .forEach { d.delete(it.id) }
    }

    /**
     * Seçili kategorileri yerele yedekler; [toCloud] açıksa Google Drive'a da yükler.
     * [instant] true ise yedek her zaman aynı "_anlik" dosyasının üzerine yazılır.
     */
    suspend fun backupToCloud(
        ctx: Context,
        keys: Collection<String>,
        toCloud: Boolean = true,
        instant: Boolean = false,
        p: Progress
    ): String {
        var drive: Remote? = null
        var top: String? = null
        var cloudError: String? = null
        if (toCloud) {
            try {
                drive = remote(ctx)
                top = drive.top(true)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                cloudError = ex.message ?: ex.javaClass.simpleName
                drive = null
                top = null
            }
        }
        val sb = StringBuilder()
        if (cloudError != null) sb.append("Drive'a bağlanılamadı ($cloudError). Yedekler yalnızca telefonda tutuldu.\n")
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
                if (!instant) Store.prune(ctx, e)
                if (drive == null || top == null) {
                    sb.append("• ${e.label}: $n kayıt yedeklendi (yalnızca telefonda)\n")
                    continue
                }
                val dirId = drive.findOrCreateDir(top, e.dirName)
                if (e.folderBased) {
                    val c = Counter()
                    uploadTree(drive, target, dirId, c, p)
                    sb.append("• ${e.label}: $n öğe, ${c.uploaded} yeni dosya Drive'a yüklendi\n")
                } else {
                    p(0, 0, "${e.label} Drive'a yükleniyor...")
                    val old = drive.list(dirId).firstOrNull { !it.isDir && it.name == target.name }
                    drive.upload(dirId, target, old?.id)
                    pruneCloud(drive, dirId, e)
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

    private fun downloadTree(d: Remote, dirId: String, local: File, c: Counter, p: Progress) {
        for (k in d.list(dirId)) {
            val out = File(local, k.name)
            if (k.isDir) {
                out.mkdirs()
                downloadTree(d, k.id, out, c, p)
            } else if (!(out.exists() && out.length() == k.size)) {
                d.download(k.id, out)
                c.uploaded++
                if (c.uploaded % 3 == 0) p(c.uploaded, 0, "İndiriliyor: ${k.name}")
            }
        }
    }

    /** Drive'daki en yeni yedekleri telefondaki yedek klasörüne indirir (sonra kategori ekranından geri yüklenir). */
    suspend fun downloadFromCloud(ctx: Context, p: Progress): String {
        val d = try {
            remote(ctx)
        } catch (ex: Exception) {
            return ex.message ?: "Google hesabı seçili değil."
        }
        val topId: String? = try {
            d.top(false)
        } catch (ex: Exception) {
            return ex.message ?: "Drive klasörüne erişilemedi."
        }
        val top: String = topId ?: return "Drive'da yedek klasörü bulunamadı. Önce buluta yedek almalısın."
        val sb = StringBuilder()
        for (e in Engines.all) {
            val dirId = d.findDir(top, e.dirName) ?: continue
            try {
                p(0, 0, "${e.label} indiriliyor...")
                val local = Store.dir(ctx, e)
                if (e.folderBased) {
                    val c = Counter()
                    downloadTree(d, dirId, local, c, p)
                    sb.append("• ${e.label}: ${c.uploaded} yeni dosya indirildi\n")
                } else {
                    val newest = d.list(dirId)
                        .filter { !it.isDir && it.name.endsWith("." + e.ext) }
                        .maxByOrNull { it.name }
                    if (newest == null) {
                        sb.append("• ${e.label}: bulutta yedek yok\n")
                    } else {
                        val out = File(local, newest.name)
                        if (!out.exists()) d.download(newest.id, out)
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
