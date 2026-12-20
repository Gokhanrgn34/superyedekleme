package com.gokhan.superyedekleme

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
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
 * Otomatik yedek: seçilen saatlerin en yakınına tek seferlik iş kurulur; iş çalışınca bir sonraki saat için
 * (iki ad arasında dönüşümlü) yeniden kurulur.
 */
object Scheduler {
    private const val A = "auto_A"
    private const val B = "auto_B"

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
        val net = if (Prefs.wifiOnly(ctx)) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(net).build())
            .setInputData(Data.Builder().putString("slot", name).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    /** Ayarlar değişince / uygulama açılınca: her şeyi baştan kur. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            try {
                val wm = WorkManager.getInstance(app)
                if (!Prefs.autoEnabled(app) || Prefs.times(app).isEmpty() || Prefs.cloudUri(app) == null) {
                    wm.cancelUniqueWork(A)
                    wm.cancelUniqueWork(B)
                } else {
                    // Zaten kurulu bir iş varsa dokunma (çalışan işi iptal etmemek için).
                    val infos = wm.getWorkInfosForUniqueWork(A).get() + wm.getWorkInfosForUniqueWork(B).get()
                    if (infos.none { !it.state.isFinished }) enqueue(app, A)
                }
            } catch (e: Exception) {
            }
        }.start()
    }

    /** Ayarlar (saatler, Wi-Fi) değişti: mevcut kurulumu iptal edip yeniden kur. */
    fun reschedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork(A)
        wm.cancelUniqueWork(B)
        if (Prefs.autoEnabled(ctx) && Prefs.times(ctx).isNotEmpty() && Prefs.cloudUri(ctx) != null) enqueue(ctx, A)
    }

    fun scheduleNext(ctx: Context, currentSlot: String) {
        if (!Prefs.autoEnabled(ctx)) return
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
            val keys = Prefs.cats(app)
            withContext(Dispatchers.IO) {
                CloudSync.backupToCloud(app, keys) { _, _, _ -> }
            }
        } catch (e: Exception) {
            Prefs.setLastRun(app, Store.fmtDate(System.currentTimeMillis()) + "\nHata: ${e.message ?: e.javaClass.simpleName}")
        }
        return Result.success()
    }
}
