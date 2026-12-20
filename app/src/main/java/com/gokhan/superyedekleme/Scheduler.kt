package com.gokhan.superyedekleme

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Zamanlanmış yedek: seçilen saatlerin en yakınına tek seferlik iş kurulur; iş çalışınca bir sonraki saat için
 * (iki ad arasında dönüşümlü) yeniden kurulur.
 *
 * Anında yedek: kişiler / mesajlar / arama kayıtları veritabanı değişince (içerik tetikleyicisi) çalışır.
 */
object Scheduler {
    private const val A = "auto_A"
    private const val B = "auto_B"
    private const val IA = "inst_A"
    private const val IB = "inst_B"

    /** En az bir kategori ve en az bir saat seçili mi? */
    fun active(ctx: Context): Boolean = Prefs.sched(ctx).isNotEmpty() && Prefs.times(ctx).isNotEmpty()

    /** Drive'a gönderme açık ve Google hesabı girişli mi? */
    fun cloudOn(ctx: Context): Boolean = Prefs.driveSend(ctx) && DriveApi.signedIn(ctx)

    fun nextDelayMs(times: Set<String>): Long? {
        if (times.isEmpty()) return null
        val now = System.currentTimeMillis()
        var best = Long.MAX_VALUE
        for (t in times) {
            val parts = t.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: continue
            val m = parts.getOrNull(1)?.toIntOrNull() ?: continue
            val c = Calendar.getInstance()
            c.set(Calendar.HOUR_OF_DAY, h)
            c.set(Calendar.MINUTE, m)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis <= now + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
            best = minOf(best, c.timeInMillis - now)
        }
        return if (best == Long.MAX_VALUE) null else best
    }

    private fun enqueue(ctx: Context, name: String) {
        val delay = nextDelayMs(Prefs.times(ctx)) ?: return
        val net = when {
            !cloudOn(ctx) -> NetworkType.NOT_REQUIRED
            Prefs.wifiOnly(ctx) -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(net).build())
            .setInputData(Data.Builder().putString("slot", name).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    // ------------------------------------------------------------------ anında yedek
    private fun instantUris(ctx: Context): List<Uri> {
        val out = ArrayList<Uri>()
        for (k in Prefs.instant(ctx)) {
            when (k) {
                "kisiler" -> out.add(ContactsContract.AUTHORITY_URI)
                "mesajlar" -> out.add(Telephony.Sms.CONTENT_URI)
                "arama" -> out.add(CallLog.Calls.CONTENT_URI)
            }
        }
        return out
    }

    private fun enqueueInstant(ctx: Context, name: String) {
        val uris = instantUris(ctx)
        if (uris.isEmpty()) return
        val b = Constraints.Builder()
        for (u in uris) b.addContentUriTrigger(u, true)
        b.setTriggerContentUpdateDelay(20, TimeUnit.SECONDS)
        b.setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
        val req = OneTimeWorkRequestBuilder<InstantWorker>()
            .setConstraints(b.build())
            .setInputData(Data.Builder().putString("slot", name).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    fun scheduleNextInstant(ctx: Context, currentSlot: String) {
        enqueueInstant(ctx, if (currentSlot == IA) IB else IA)
    }

    // ------------------------------------------------------------------ genel
    /** Uygulama açılınca: kurulu iş yoksa kur, gereksizse iptal et (arka planda). */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            try {
                val wm = WorkManager.getInstance(app)
                if (!active(app)) {
                    wm.cancelUniqueWork(A)
                    wm.cancelUniqueWork(B)
                } else {
                    val infos = wm.getWorkInfosForUniqueWork(A).get() + wm.getWorkInfosForUniqueWork(B).get()
                    if (infos.none { !it.state.isFinished }) enqueue(app, A)
                }
                if (Prefs.instant(app).isEmpty()) {
                    wm.cancelUniqueWork(IA)
                    wm.cancelUniqueWork(IB)
                } else {
                    val infos = wm.getWorkInfosForUniqueWork(IA).get() + wm.getWorkInfosForUniqueWork(IB).get()
                    if (infos.none { !it.state.isFinished }) enqueueInstant(app, IA)
                }
            } catch (e: Exception) {
            }
        }.start()
    }

    /** Ayarlar değişti: her şeyi iptal edip yeniden kur. */
    fun reschedule(ctx: Context) {
        val app = ctx.applicationContext
        val wm = WorkManager.getInstance(app)
        wm.cancelUniqueWork(A)
        wm.cancelUniqueWork(B)
        wm.cancelUniqueWork(IA)
        wm.cancelUniqueWork(IB)
        if (active(app)) enqueue(app, A)
        enqueueInstant(app, IA)
    }

    fun scheduleNext(ctx: Context, currentSlot: String) {
        if (!active(ctx)) return
        enqueue(ctx, if (currentSlot == A) B else A)
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private fun notification(text: String): Notification =
        NotificationCompat.Builder(applicationContext, App.CHANNEL)
            .setSmallIcon(R.drawable.ic_save)
            .setContentTitle("Süper Yedekleme")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(42, notification("Otomatik yedek çalışıyor..."), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    override suspend fun doWork(): Result {
        val app = applicationContext
        val slot = inputData.getString("slot") ?: "auto_A"
        // Uzun sürerse süreç kapanmasın diye; arka planda izin verilmezse sessizce devam.
        try {
            setForeground(getForegroundInfo())
        } catch (e: Exception) {
        }
        // Çalışma yarıda kesilse bile sonraki saat kurulu kalsın.
        Scheduler.scheduleNext(app, slot)
        try {
            val keys = Prefs.sched(app)
            val toCloud = Scheduler.cloudOn(app)
            withContext(Dispatchers.IO) {
                CloudSync.backupToCloud(app, keys, toCloud = toCloud, instant = false) { _, _, _ -> }
            }
        } catch (e: Exception) {
            Prefs.setLastRun(app, Store.fmtDate(System.currentTimeMillis()) + "\nHata: ${e.message ?: e.javaClass.simpleName}")
        }
        return Result.success()
    }
}

/** Kişiler / mesajlar / arama kayıtları değişince çalışır. */
class InstantWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val slot = inputData.getString("slot") ?: "inst_A"
        val enabled = Prefs.instant(app)
        val changed = HashSet<String>()
        for (u in triggeredContentUris) {
            val s = u.toString()
            if (s.startsWith("content://sms")) changed.add("mesajlar")
            else if (s.contains("call_log")) changed.add("arama")
            else if (s.contains("contacts")) changed.add("kisiler")
        }
        val keys: Set<String> = if (changed.isEmpty()) enabled else changed.intersect(enabled)
        // Önce bir sonraki dinleyiciyi kur ki arada gelen değişiklik kaçmasın.
        Scheduler.scheduleNextInstant(app, slot)
        if (keys.isEmpty()) return Result.success()
        try {
            val toCloud = Scheduler.cloudOn(app)
            withContext(Dispatchers.IO) {
                CloudSync.backupToCloud(app, keys, toCloud = toCloud, instant = true) { _, _, _ -> }
            }
        } catch (e: Exception) {
            Prefs.setLastRun(app, Store.fmtDate(System.currentTimeMillis()) + "\nHata: ${e.message ?: e.javaClass.simpleName}")
        }
        return Result.success()
    }
}
