package com.gokhan.superyedekleme

import android.content.Context
import android.net.Uri

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun cloudUri(ctx: Context): Uri? = sp(ctx).getString("cloudUri", null)?.let { Uri.parse(it) }
    fun setCloudUri(ctx: Context, u: Uri?) {
        sp(ctx).edit().putString("cloudUri", u?.toString()).apply()
    }

    fun autoEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("auto", false)
    fun setAuto(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean("auto", v).apply()
    }

    fun times(ctx: Context): Set<String> =
        HashSet(sp(ctx).getStringSet("times", emptySet()) ?: emptySet())

    fun setTimes(ctx: Context, s: Set<String>) {
        sp(ctx).edit().putStringSet("times", HashSet(s)).apply()
    }

    fun cats(ctx: Context): Set<String> =
        HashSet(sp(ctx).getStringSet("cats", setOf("kisiler", "mesajlar", "arama", "takvim")) ?: emptySet())

    fun setCats(ctx: Context, s: Set<String>) {
        sp(ctx).edit().putStringSet("cats", HashSet(s)).apply()
    }

    fun wifiOnly(ctx: Context): Boolean = sp(ctx).getBoolean("wifi", true)
    fun setWifiOnly(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean("wifi", v).apply()
    }

    fun lastRun(ctx: Context): String = sp(ctx).getString("lastRun", "Henüz çalışmadı") ?: ""
    fun setLastRun(ctx: Context, s: String) {
        sp(ctx).edit().putString("lastRun", s).apply()
    }

    fun lastBackup(ctx: Context, key: String): Long = sp(ctx).getLong("last_$key", 0L)
    fun lastCount(ctx: Context, key: String): Int = sp(ctx).getInt("count_$key", 0)
    fun setLast(ctx: Context, key: String, time: Long, count: Int) {
        sp(ctx).edit().putLong("last_$key", time).putInt("count_$key", count).apply()
    }

    fun clearLast(ctx: Context, key: String) {
        sp(ctx).edit().remove("last_$key").remove("count_$key").apply()
    }

    fun getSet(ctx: Context, name: String, def: Set<String>): Set<String> =
        HashSet(sp(ctx).getStringSet(name, def) ?: def)

    fun putSet(ctx: Context, name: String, v: Set<String>) {
        sp(ctx).edit().putStringSet(name, HashSet(v)).apply()
    }

    /** Zamanlanmış otomatik yedeğe dahil kategoriler. */
    fun sched(ctx: Context): Set<String> = getSet(ctx, "sched", emptySet())

    /** Anında yedeklenecek kategoriler (kişiler, mesajlar, arama). */
    fun instant(ctx: Context): Set<String> = getSet(ctx, "instant", emptySet())

    /** Google Drive'a gönder / gönderme. */
    fun driveSend(ctx: Context): Boolean = sp(ctx).getBoolean("driveSend", true)
    fun setDriveSend(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean("driveSend", v).apply()
    }

    fun rootPath(ctx: Context): String? = sp(ctx).getString("rootPath", null)
    fun setRootPath(ctx: Context, v: String?) {
        sp(ctx).edit().putString("rootPath", v).apply()
    }

    /** Drive'da açılacak klasörün adı. */
    fun driveFolder(ctx: Context): String = sp(ctx).getString("driveFolder", "SüperYedekleme") ?: "SüperYedekleme"
    fun setDriveFolder(ctx: Context, v: String) {
        sp(ctx).edit().putString("driveFolder", v).apply()
    }

    /** "saf": Drive klasörü dosya seçiciyle (kurulum gerektirmez); "google": Google hesabıyla doğrudan API. */
    fun cloudMode(ctx: Context): String = sp(ctx).getString("cloudMode", "saf") ?: "saf"
    fun setCloudMode(ctx: Context, v: String) {
        sp(ctx).edit().putString("cloudMode", v).apply()
    }
}
