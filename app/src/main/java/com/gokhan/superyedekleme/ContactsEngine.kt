package com.gokhan.superyedekleme

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.database.Cursor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import java.io.File
import java.io.Writer
import java.util.Locale

/** Kişiler: standart vCard (.vcf) olarak yedeklenir, geri yüklenir. */
class ContactsEngine : Engine("kisiler", "Kişileri", "Kişiler", "Kisiler", "vcf") {
    override val readPerms = listOf(Manifest.permission.READ_CONTACTS)
    override val writePerms = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    override val canDeleteAll: Boolean get() = true

    private class Card {
        var given = ""
        var family = ""
        var middle = ""
        var prefix = ""
        var suffix = ""
        var display = ""
        val phones = ArrayList<Pair<String, Int>>()
        val emails = ArrayList<Pair<String, Int>>()
        var org = ""
        var title = ""
        var note = ""
        var bday = ""
        val addrs = ArrayList<String>()

        fun name(): String =
            display.ifBlank {
                listOf(prefix, given, middle, family, suffix).filter { it.isNotBlank() }.joinToString(" ")
            }
    }

    override fun count(ctx: Context): Int =
        ctx.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID), null, null, null
        )?.use { it.count } ?: 0

    /** (telefon numarası olan, numarasız) */
    fun phoneStats(ctx: Context): Pair<Int, Int> {
        val total = count(ctx)
        val with = ctx.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            "${ContactsContract.Contacts.HAS_PHONE_NUMBER}=1", null, null
        )?.use { it.count } ?: 0
        return Pair(with, total - with)
    }

    override suspend fun backup(ctx: Context, dest: File, p: Progress): Int = writeVcf(ctx, dest, false, p)

    fun writeVcf(ctx: Context, dest: File, onlyPhone: Boolean, p: Progress): Int {
        val total = count(ctx)
        var n = 0
        val mimes = arrayOf(
            CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
            CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
            CommonDataKinds.Email.CONTENT_ITEM_TYPE,
            CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            CommonDataKinds.Note.CONTENT_ITEM_TYPE,
            CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE
        )
        val sel = "${ContactsContract.Data.MIMETYPE} IN (?,?,?,?,?,?,?)"
        val proj = arrayOf(
            ContactsContract.Data.CONTACT_ID, ContactsContract.Data.MIMETYPE,
            ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3,
            ContactsContract.Data.DATA4, ContactsContract.Data.DATA5, ContactsContract.Data.DATA6
        )
        dest.bufferedWriter(Charsets.UTF_8).use { w ->
            ctx.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, proj, sel, mimes,
                "${ContactsContract.Data.CONTACT_ID} ASC"
            )?.use { c ->
                var cur = -1L
                var card = Card()
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (id != cur) {
                        if (cur != -1L && emit(w, card, onlyPhone)) n++
                        cur = id
                        card = Card()
                        if (n % 100 == 0) p(n, total, "$n / $total")
                    }
                    load(c, card)
                }
                if (cur != -1L && emit(w, card, onlyPhone)) n++
            }
        }
        return n
    }

    private fun load(c: Cursor, k: Card) {
        fun s(i: Int): String = c.getString(i) ?: ""
        when (c.getString(1)) {
            CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                k.display = s(2); k.given = s(3); k.family = s(4)
                k.prefix = s(5); k.middle = s(6); k.suffix = s(7)
            }
            CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> if (s(2).isNotBlank()) k.phones.add(Pair(s(2), c.getInt(3)))
            CommonDataKinds.Email.CONTENT_ITEM_TYPE -> if (s(2).isNotBlank()) k.emails.add(Pair(s(2), c.getInt(3)))
            CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                k.org = s(2); k.title = s(5)
            }
            CommonDataKinds.Note.CONTENT_ITEM_TYPE -> k.note = s(2)
            CommonDataKinds.Event.CONTENT_ITEM_TYPE -> if (c.getInt(3) == CommonDataKinds.Event.TYPE_BIRTHDAY) k.bday = s(2)
            CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE -> if (s(2).isNotBlank()) k.addrs.add(s(2))
        }
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n")

    private fun phoneType(t: Int): String = when (t) {
        1 -> "HOME"
        2 -> "CELL"
        3 -> "WORK"
        4 -> "WORK,FAX"
        5 -> "HOME,FAX"
        6 -> "PAGER"
        else -> "VOICE"
    }

    private fun emit(w: Writer, k: Card, onlyPhone: Boolean): Boolean {
        val name = k.name()
        if (name.isBlank() && k.phones.isEmpty() && k.emails.isEmpty()) return false
        if (onlyPhone && k.phones.isEmpty()) return false
        w.write("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        w.write("N:${esc(k.family)};${esc(k.given)};${esc(k.middle)};${esc(k.prefix)};${esc(k.suffix)}\r\n")
        w.write("FN:${esc(name.ifBlank { k.phones.firstOrNull()?.first ?: "" })}\r\n")
        for ((num, t) in k.phones) w.write("TEL;TYPE=${phoneType(t)}:${esc(num)}\r\n")
        for ((mail, _) in k.emails) w.write("EMAIL;TYPE=INTERNET:${esc(mail)}\r\n")
        if (k.org.isNotBlank()) w.write("ORG:${esc(k.org)}\r\n")
        if (k.title.isNotBlank()) w.write("TITLE:${esc(k.title)}\r\n")
        if (k.note.isNotBlank()) w.write("NOTE:${esc(k.note)}\r\n")
        if (k.bday.isNotBlank()) w.write("BDAY:${k.bday}\r\n")
        for (a in k.addrs) w.write("ADR:;;${esc(a)};;;;\r\n")
        w.write("END:VCARD\r\n")
        return true
    }

    // ---------------------------------------------------------------- geri yükleme

    private fun unesc(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                val nx = s[i + 1]
                sb.append(if (nx == 'n' || nx == 'N') '\n' else nx)
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun splitEsc(s: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                cur.append(ch).append(s[i + 1])
                i += 2
            } else if (ch == ';') {
                out.add(unesc(cur.toString()))
                cur.setLength(0)
                i++
            } else {
                cur.append(ch)
                i++
            }
        }
        out.add(unesc(cur.toString()))
        return out
    }

    private fun typeInt(params: String): Int = when {
        params.contains("CELL") -> 2
        params.contains("HOME") -> 1
        params.contains("WORK") -> 3
        else -> 7
    }

    private fun parse(src: File): List<Card> {
        val lines = ArrayList<String>()
        src.bufferedReader(Charsets.UTF_8).useLines { seq ->
            for (raw in seq) {
                if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) {
                    lines[lines.size - 1] = lines[lines.size - 1] + raw.substring(1)
                } else {
                    lines.add(raw)
                }
            }
        }
        val out = ArrayList<Card>()
        var cur: Card? = null
        for (line in lines) {
            val l = line.trimEnd()
            if (l.equals("BEGIN:VCARD", true)) {
                cur = Card()
                continue
            }
            if (l.equals("END:VCARD", true)) {
                cur?.let { out.add(it) }
                cur = null
                continue
            }
            val c = cur ?: continue
            val ci = l.indexOf(':')
            if (ci < 0) continue
            var head = l.substring(0, ci)
            val value = l.substring(ci + 1)
            val dot = head.indexOf('.')
            if (dot >= 0 && !head.substring(0, dot).contains(';')) head = head.substring(dot + 1)
            val parts = head.split(';')
            val name = parts[0].uppercase(Locale.ROOT)
            val params = parts.drop(1).joinToString(";").uppercase(Locale.ROOT)
            when (name) {
                "N" -> {
                    val f = splitEsc(value)
                    c.family = f.getOrElse(0) { "" }
                    c.given = f.getOrElse(1) { "" }
                    c.middle = f.getOrElse(2) { "" }
                    c.prefix = f.getOrElse(3) { "" }
                    c.suffix = f.getOrElse(4) { "" }
                }
                "FN" -> c.display = unesc(value)
                "TEL" -> if (value.isNotBlank()) c.phones.add(Pair(unesc(value), typeInt(params)))
                "EMAIL" -> if (value.isNotBlank()) c.emails.add(Pair(unesc(value), CommonDataKinds.Email.TYPE_OTHER))
                "ORG" -> c.org = splitEsc(value).filter { it.isNotBlank() }.joinToString(" ")
                "TITLE" -> c.title = unesc(value)
                "NOTE" -> c.note = unesc(value)
                "BDAY" -> c.bday = value.trim()
                "ADR" -> {
                    val a = splitEsc(value).filter { it.isNotBlank() }.joinToString(", ")
                    if (a.isNotBlank()) c.addrs.add(a)
                }
            }
        }
        return out
    }

    private fun norm(num: String?): String {
        val d = (num ?: "").filter { it.isDigit() }
        return if (d.length > 10) d.takeLast(10) else d
    }

    private fun addOps(ops: ArrayList<ContentProviderOperation>, k: Card) {
        val idx = ops.size
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build()
        )

        fun data(mime: String, vararg kv: Pair<String, Any?>) {
            val b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                .withValue(ContactsContract.Data.MIMETYPE, mime)
            for ((col, v) in kv) b.withValue(col, v)
            ops.add(b.build())
        }

        data(
            CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
            Pair(CommonDataKinds.StructuredName.DISPLAY_NAME, k.name()),
            Pair(CommonDataKinds.StructuredName.GIVEN_NAME, k.given),
            Pair(CommonDataKinds.StructuredName.FAMILY_NAME, k.family),
            Pair(CommonDataKinds.StructuredName.MIDDLE_NAME, k.middle),
            Pair(CommonDataKinds.StructuredName.PREFIX, k.prefix),
            Pair(CommonDataKinds.StructuredName.SUFFIX, k.suffix)
        )
        for ((num, t) in k.phones) {
            data(
                CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                Pair(CommonDataKinds.Phone.NUMBER, num),
                Pair(CommonDataKinds.Phone.TYPE, t)
            )
        }
        for ((mail, t) in k.emails) {
            data(
                CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                Pair(CommonDataKinds.Email.ADDRESS, mail),
                Pair(CommonDataKinds.Email.TYPE, t)
            )
        }
        if (k.org.isNotBlank() || k.title.isNotBlank()) {
            data(
                CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                Pair(CommonDataKinds.Organization.COMPANY, k.org),
                Pair(CommonDataKinds.Organization.TITLE, k.title)
            )
        }
        if (k.note.isNotBlank()) {
            data(CommonDataKinds.Note.CONTENT_ITEM_TYPE, Pair(CommonDataKinds.Note.NOTE, k.note))
        }
        if (Regex("^(\\d{4}|-)-\\d{2}-\\d{2}$").matches(k.bday)) {
            data(
                CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                Pair(CommonDataKinds.Event.START_DATE, k.bday),
                Pair(CommonDataKinds.Event.TYPE, CommonDataKinds.Event.TYPE_BIRTHDAY)
            )
        }
        for (a in k.addrs) {
            data(
                CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                Pair(CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, a),
                Pair(CommonDataKinds.StructuredPostal.TYPE, CommonDataKinds.StructuredPostal.TYPE_OTHER)
            )
        }
    }

    override suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult {
        val cards = parse(src)
        val total = cards.size
        val cr = ctx.contentResolver

        val havePhones = HashSet<String>()
        val haveNames = HashSet<String>()
        cr.query(CommonDataKinds.Phone.CONTENT_URI, arrayOf(CommonDataKinds.Phone.NUMBER), null, null, null)
            ?.use { c -> while (c.moveToNext()) havePhones.add(norm(c.getString(0))) }
        cr.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null
        )?.use { c -> while (c.moveToNext()) haveNames.add((c.getString(0) ?: "").lowercase(Store.TR)) }

        var added = 0
        var skipped = 0
        var ops = ArrayList<ContentProviderOperation>()
        var inBatch = 0

        fun flush() {
            if (ops.isNotEmpty()) {
                cr.applyBatch(ContactsContract.AUTHORITY, ops)
                ops = ArrayList()
                inBatch = 0
            }
        }

        for ((i, k) in cards.withIndex()) {
            val norms = k.phones.map { norm(it.first) }.filter { it.isNotEmpty() }
            val nameKey = k.name().lowercase(Store.TR)
            val dup = if (norms.isNotEmpty()) norms.any { it in havePhones } else (nameKey.isNotBlank() && nameKey in haveNames)
            if (dup) {
                skipped++
            } else {
                addOps(ops, k)
                inBatch++
                havePhones.addAll(norms)
                haveNames.add(nameKey)
                added++
                if (inBatch >= 40) flush()
            }
            if (i % 50 == 0) p(i + 1, total, "${i + 1} / $total")
        }
        flush()
        return RestoreResult(added, skipped)
    }

    override fun deleteAll(ctx: Context): Int =
        ctx.contentResolver.delete(ContactsContract.RawContacts.CONTENT_URI, null, null)
}
