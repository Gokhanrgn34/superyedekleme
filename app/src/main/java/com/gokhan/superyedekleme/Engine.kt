package com.gokhan.superyedekleme

import android.content.Context
import android.content.pm.PackageManager
import android.util.JsonReader
import android.util.JsonToken
import java.io.File

/** (tamamlanan, toplam (bilinmiyorsa -1 veya 0), mesaj) */
typealias Progress = (Int, Int, String) -> Unit

data class RestoreResult(val added: Int, val skipped: Int, val note: String = "")

abstract class Engine(
    val key: String,
    val menuTitle: String,
    val label: String,
    val dirName: String,
    val ext: String
) {
    /** ext boşsa yedek tek dosya değil bir klasördür (fotoğraflar, uygulamalar). */
    val folderBased: Boolean get() = ext.isEmpty()
    open val readPerms: List<String> = emptyList()
    open val writePerms: List<String> = emptyList()
    open val canDeleteAll: Boolean get() = false

    abstract fun count(ctx: Context): Int
    abstract suspend fun backup(ctx: Context, dest: File, p: Progress): Int
    abstract suspend fun restore(ctx: Context, src: File, p: Progress): RestoreResult
    open fun deleteAll(ctx: Context): Int = 0
}

object Engines {
    val all: List<Engine> by lazy {
        listOf(
            AppsEngine(),
            SmsEngine(),
            ContactsEngine(),
            CallsEngine(),
            CalendarEngine(),
            PhotosEngine()
        )
    }

    fun byKey(k: String): Engine? = all.firstOrNull { it.key == k }
}

fun Context.has(perms: List<String>): Boolean =
    perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

fun JsonReader.str(): String = if (peek() == JsonToken.NULL) {
    nextNull(); ""
} else nextString()

fun JsonReader.lng(): Long = if (peek() == JsonToken.NULL) {
    nextNull(); 0L
} else nextLong()
