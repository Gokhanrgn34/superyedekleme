package com.gokhan.superyedekleme

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import android.util.JsonReader
import android.util.JsonWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/** Mesajlar (SMS): JSON olarak yedeklenir. Geri yüklemek için uygulamanın geçici olarak varsayılan SMS uygulaması olması gerekir. */
class SmsEngine : Engine("mesajlar", "Mesajları", "Mesajlar", "Mesajlar", "json") {
    override val readPerms = listOf(Manifest.permission.READ_SMS)
    override val writePerms = listOf(Manifest.permission.READ_SMS)
    override val canDeleteAll: Boolean get() = true

    override fun count(ctx: Context): Int =
        ctx.contentResolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, null
        )?.use { it.count } ?: 0

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int {
        var n = 0
        val proj = arrayOf(
            Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT, Telephony.Sms.TYPE, Telephony.Sms.READ
        )
        JsonWriter(OutputStreamWriter(FileOutputStream(dest), Charsets.UTF_8)).use { w ->
            w.beginArray()
            ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, proj, null, null, "${Telephony.Sms.DATE} ASC")
                ?.use { c ->
                    val total = c.count
                    while (c.moveToNext()) {
                        w.beginObject()
                        w.name("a").value(c.getString(0) ?: "")
                        w.name("b").value(c.getString(1) ?: "")
                        w.name("d").value(c.getLong(2))
                        w.name("s").value(c.getLong(3))
                        w.name("t").value(c.getInt(4).toLong())
                        w.name("r").value(c.getInt(5).toLong())
                        w.endObject()
                        n++
                        if (n % 500 == 0) p(n, total, "$n / $total")
                    }
                }
            w.endArray()
        }
        return n
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        if (Telephony.Sms.getDefaultSmsPackage(ctx) != ctx.packageName) {
            throw IllegalStateException("Önce bu uygulamayı varsayılan SMS uygulaması yapmalısın.")
        }
        val cr = ctx.contentResolver
        val have = HashSet<String>()
        cr.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.BODY), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                have.add("${c.getLong(0)}|${c.getInt(1)}|${(c.getString(2) ?: "").hashCode()}")
            }
        }

        var added = 0
        var skipped = 0
        val batch = ArrayList<ContentValues>()

        fun flush() {
            if (batch.isNotEmpty()) {
                cr.bulkInsert(Telephony.Sms.CONTENT_URI, batch.toTypedArray())
                batch.clear()
            }
        }

        JsonReader(InputStreamReader(FileInputStream(src), Charsets.UTF_8)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var a = ""
                var b = ""
                var d = 0L
                var s = 0L
                var t = 1
                var rd = 1
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "a" -> a = r.str()
                        "b" -> b = r.str()
                        "d" -> d = r.lng()
                        "s" -> s = r.lng()
                        "t" -> t = r.lng().toInt()
                        "r" -> rd = r.lng().toInt()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                val key = "$d|$t|${b.hashCode()}"
                if (!have.add(key)) {
                    skipped++
                    continue
                }
                val cv = ContentValues()
                cv.put(Telephony.Sms.ADDRESS, a)
                cv.put(Telephony.Sms.BODY, b)
                cv.put(Telephony.Sms.DATE, d)
                cv.put(Telephony.Sms.DATE_SENT, s)
                cv.put(Telephony.Sms.TYPE, t)
                cv.put(Telephony.Sms.READ, rd)
                cv.put(Telephony.Sms.SEEN, 1)
                batch.add(cv)
                added++
                if (batch.size >= 300) {
                    flush()
                    p(added + skipped, -1, "${added + skipped} mesaj işlendi")
                }
            }
            r.endArray()
        }
        flush()
        return RestoreResult(
            added, skipped,
            "\n\nNot: Fotoğraflı/MMS mesajlar yedeklenmez, yalnızca kısa mesajlar (SMS) yedeklenir."
        )
    }

    override fun deleteAll(ctx: Context): Int {
        if (Telephony.Sms.getDefaultSmsPackage(ctx) != ctx.packageName) {
            throw IllegalStateException("Silmek için önce bu uygulamayı varsayılan SMS uygulaması yapmalısın.")
        }
        return ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, null, null)
    }
}

/** Arama kayıtları: JSON olarak yedeklenir. */
class CallsEngine : Engine("arama", "Arama Kayıtlarını", "Arama kayıtları", "AramaKayitlari", "json") {
    override val readPerms = listOf(Manifest.permission.READ_CALL_LOG)
    override val writePerms = listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
    override val canDeleteAll: Boolean get() = true

    override fun count(ctx: Context): Int =
        ctx.contentResolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID), null, null, null
        )?.use { it.count } ?: 0

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int {
        var n = 0
        val proj = arrayOf(
            CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME
        )
        JsonWriter(OutputStreamWriter(FileOutputStream(dest), Charsets.UTF_8)).use { w ->
            w.beginArray()
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, proj, null, null, "${CallLog.Calls.DATE} ASC")
                ?.use { c ->
                    val total = c.count
                    while (c.moveToNext()) {
                        w.beginObject()
                        w.name("n").value(c.getString(0) ?: "")
                        w.name("d").value(c.getLong(1))
                        w.name("u").value(c.getLong(2))
                        w.name("t").value(c.getInt(3).toLong())
                        w.name("c").value(c.getString(4) ?: "")
                        w.endObject()
                        n++
                        if (n % 500 == 0) p(n, total, "$n / $total")
                    }
                }
            w.endArray()
        }
        return n
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        val cr = ctx.contentResolver
        val have = HashSet<String>()
        cr.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.DATE, CallLog.Calls.NUMBER, CallLog.Calls.TYPE), null, null, null
        )?.use { c ->
            while (c.moveToNext()) have.add("${c.getLong(0)}|${c.getString(1) ?: ""}|${c.getInt(2)}")
        }
        var added = 0
        var skipped = 0
        val batch = ArrayList<ContentValues>()

        fun flush() {
            if (batch.isNotEmpty()) {
                cr.bulkInsert(CallLog.Calls.CONTENT_URI, batch.toTypedArray())
                batch.clear()
            }
        }

        JsonReader(InputStreamReader(FileInputStream(src), Charsets.UTF_8)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var num = ""
                var d = 0L
                var dur = 0L
                var t = 1
                var name = ""
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "n" -> num = r.str()
                        "d" -> d = r.lng()
                        "u" -> dur = r.lng()
                        "t" -> t = r.lng().toInt()
                        "c" -> name = r.str()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (!have.add("$d|$num|$t")) {
                    skipped++
                    continue
                }
                val cv = ContentValues()
                cv.put(CallLog.Calls.NUMBER, num)
                cv.put(CallLog.Calls.DATE, d)
                cv.put(CallLog.Calls.DURATION, dur)
                cv.put(CallLog.Calls.TYPE, t)
                cv.put(CallLog.Calls.NEW, 0)
                if (name.isNotEmpty()) cv.put(CallLog.Calls.CACHED_NAME, name)
                batch.add(cv)
                added++
                if (batch.size >= 300) {
                    flush()
                    p(added + skipped, -1, "${added + skipped} kayıt işlendi")
                }
            }
            r.endArray()
        }
        flush()
        return RestoreResult(added, skipped)
    }

    override fun deleteAll(ctx: Context): Int = ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
}
