package com.gokhan.superyedekleme

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import android.util.JsonReader
import android.util.JsonWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/** Takvim etkinlikleri: JSON olarak yedeklenir. */
class CalendarEngine : Engine("takvim", "Takvimleri", "Takvimler", "Takvim", "json") {
    override val readPerms = listOf(Manifest.permission.READ_CALENDAR)
    override val writePerms = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
    override val canDeleteAll: Boolean get() = true

    override fun count(ctx: Context): Int =
        ctx.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.DELETED}=0", null, null
        )?.use { it.count } ?: 0

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int {
        var n = 0
        val E = CalendarContract.Events
        val proj = arrayOf(
            E.TITLE, E.DESCRIPTION, E.EVENT_LOCATION, E.DTSTART, E.DTEND,
            E.DURATION, E.EVENT_TIMEZONE, E.ALL_DAY, E.RRULE
        )
        JsonWriter(OutputStreamWriter(FileOutputStream(dest), Charsets.UTF_8)).use { w ->
            w.beginArray()
            ctx.contentResolver.query(E.CONTENT_URI, proj, "${E.DELETED}=0", null, "${E.DTSTART} ASC")
                ?.use { c ->
                    val total = c.count
                    while (c.moveToNext()) {
                        w.beginObject()
                        w.name("ti").value(c.getString(0) ?: "")
                        w.name("de").value(c.getString(1) ?: "")
                        w.name("lo").value(c.getString(2) ?: "")
                        w.name("s").value(c.getLong(3))
                        w.name("e").value(c.getLong(4))
                        w.name("du").value(c.getString(5) ?: "")
                        w.name("tz").value(c.getString(6) ?: "")
                        w.name("ad").value(c.getInt(7).toLong())
                        w.name("rr").value(c.getString(8) ?: "")
                        w.endObject()
                        n++
                        if (n % 100 == 0) p(n, total, "$n / $total")
                    }
                }
            w.endArray()
        }
        return n
    }

    private fun targetCalendarId(ctx: Context): Long {
        val C = CalendarContract.Calendars
        ctx.contentResolver.query(
            C.CONTENT_URI,
            arrayOf(C._ID),
            "${C.CALENDAR_ACCESS_LEVEL}>=?", arrayOf("500"),
            "${C.IS_PRIMARY} DESC, ${C._ID} ASC"
        )?.use { c -> if (c.moveToFirst()) return c.getLong(0) }
        throw IllegalStateException("Yazılabilir bir takvim bulunamadı. Telefonun Takvim uygulamasında bir takvim/hesap ekle.")
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        val E = CalendarContract.Events
        val cr = ctx.contentResolver
        val calId = targetCalendarId(ctx)
        val have = HashSet<String>()
        cr.query(E.CONTENT_URI, arrayOf(E.TITLE, E.DTSTART), "${E.DELETED}=0", null, null)?.use { c ->
            while (c.moveToNext()) have.add("${c.getString(0) ?: ""}|${c.getLong(1)}")
        }
        var added = 0
        var skipped = 0
        JsonReader(InputStreamReader(FileInputStream(src), Charsets.UTF_8)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var ti = ""
                var de = ""
                var lo = ""
                var s = 0L
                var e = 0L
                var du = ""
                var tz = ""
                var ad = 0
                var rr = ""
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "ti" -> ti = r.str()
                        "de" -> de = r.str()
                        "lo" -> lo = r.str()
                        "s" -> s = r.lng()
                        "e" -> e = r.lng()
                        "du" -> du = r.str()
                        "tz" -> tz = r.str()
                        "ad" -> ad = r.lng().toInt()
                        "rr" -> rr = r.str()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (!have.add("$ti|$s")) {
                    skipped++
                    continue
                }
                val cv = ContentValues()
                cv.put(E.CALENDAR_ID, calId)
                cv.put(E.TITLE, ti)
                cv.put(E.DESCRIPTION, de)
                cv.put(E.EVENT_LOCATION, lo)
                cv.put(E.DTSTART, s)
                cv.put(E.EVENT_TIMEZONE, if (tz.isNotEmpty()) tz else "UTC")
                cv.put(E.ALL_DAY, ad)
                if (rr.isNotEmpty()) {
                    cv.put(E.RRULE, rr)
                    val dur = if (du.isNotEmpty()) du else {
                        val secs = if (e > s) (e - s) / 1000 else 3600L
                        if (ad == 1) "P${maxOf(1L, secs / 86400)}D" else "P${secs}S"
                    }
                    cv.put(E.DURATION, dur)
                } else {
                    cv.put(E.DTEND, if (e > 0) e else s + 3600_000L)
                }
                try {
                    cr.insert(E.CONTENT_URI, cv)
                    added++
                } catch (ex: Exception) {
                    skipped++
                }
                if ((added + skipped) % 50 == 0) p(added + skipped, -1, "${added + skipped} etkinlik işlendi")
            }
            r.endArray()
        }
        return RestoreResult(added, skipped, "\n\nNot: Hatırlatıcılar ve katılımcılar yedeklenmez, etkinliğin kendisi yedeklenir.")
    }

    override fun deleteAll(ctx: Context): Int =
        ctx.contentResolver.delete(CalendarContract.Events.CONTENT_URI, null, null)
}
