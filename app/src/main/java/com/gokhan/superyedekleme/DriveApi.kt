package com.gokhan.superyedekleme

import android.content.Context
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Google Drive REST API istemcisi (drive.file izni: uygulamanın kendi oluşturduğu klasör/dosyalar). */
class DriveApi(private val ctx: Context) : Remote {

    class Item(val id: String, val name: String, val isDir: Boolean, val size: Long)

    private class Unauthorized : IOException("401")

    private var token: String = fetchToken()

    private fun fetchToken(): String {
        val acc = account(ctx)?.account ?: throw IOException("Google hesabı seçili değil. Bulut yedekleme ekranından giriş yap.")
        try {
            return GoogleAuthUtil.getToken(ctx, acc, "oauth2:$SCOPE")
        } catch (e: UserRecoverableAuthException) {
            throw IOException("Google izni yenilenmeli. Bulut yedekleme ekranından tekrar giriş yap.")
        } catch (e: GoogleAuthException) {
            throw IOException("Google yetkilendirme hatası: ${e.message}")
        }
    }

    private fun <T> withAuth(block: () -> T): T {
        try {
            return block()
        } catch (e: Unauthorized) {
            try {
                GoogleAuthUtil.clearToken(ctx, token)
            } catch (x: Exception) {
            }
            token = fetchToken()
            return block()
        }
    }

    private fun check(c: HttpURLConnection) {
        val code = c.responseCode
        if (code == 401) throw Unauthorized()
        if (code >= 300) {
            val msg = try {
                c.errorStream?.bufferedReader()?.readText()?.take(300) ?: ""
            } catch (e: Exception) {
                ""
            }
            throw IOException("Drive hatası $code $msg")
        }
    }

    private fun open(method: String, url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 30_000
        c.readTimeout = 120_000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (method == "PATCH") {
            c.requestMethod = "POST"
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else {
            c.requestMethod = method
        }
        return c
    }

    private fun json(method: String, url: String, body: String?): String = withAuth {
        val c = open(method, url)
        try {
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            check(c)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    override fun top(create: Boolean): String? =
        if (create) findOrCreateDir("root", Prefs.driveFolder(ctx)) else findDir("root", Prefs.driveFolder(ctx))

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("'", "\\'")
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    override fun list(parentId: String): List<Item> {
        val out = ArrayList<Item>()
        var page: String? = null
        do {
            val q = "'${esc(parentId)}' in parents and trashed=false"
            var url = "$API/files?q=${enc(q)}&fields=${enc("nextPageToken,files(id,name,mimeType,size)")}&pageSize=1000"
            if (page != null) url += "&pageToken=${enc(page)}"
            val o = JSONObject(json("GET", url, null))
            val arr = o.optJSONArray("files") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                out.add(
                    Item(
                        f.getString("id"), f.getString("name"),
                        f.optString("mimeType") == FOLDER,
                        f.optString("size", "-1").toLongOrNull() ?: -1L
                    )
                )
            }
            page = if (o.has("nextPageToken")) o.getString("nextPageToken") else null
        } while (page != null)
        return out
    }

    override fun findDir(parentId: String, name: String): String? {
        val q = "'${esc(parentId)}' in parents and name='${esc(name)}' and mimeType='$FOLDER' and trashed=false"
        val url = "$API/files?q=${enc(q)}&fields=${enc("files(id)")}&pageSize=1"
        val arr = JSONObject(json("GET", url, null)).optJSONArray("files") ?: return null
        return if (arr.length() > 0) arr.getJSONObject(0).getString("id") else null
    }

    override fun createDir(parentId: String, name: String): String {
        val body = JSONObject().put("name", name).put("mimeType", FOLDER)
            .put("parents", JSONArray().put(parentId)).toString()
        return JSONObject(json("POST", "$API/files?fields=id", body)).getString("id")
    }

    override fun findOrCreateDir(parentId: String, name: String): String =
        findDir(parentId, name) ?: createDir(parentId, name)

    override fun upload(parentId: String, f: File, existingId: String?): Unit = withAuth {
        val meta = if (existingId == null) {
            JSONObject().put("name", f.name).put("parents", JSONArray().put(parentId)).toString()
        } else "{}"
        val startUrl = if (existingId == null) "$UPLOAD/files?uploadType=resumable"
        else "$UPLOAD/files/$existingId?uploadType=resumable"
        val c = open(if (existingId == null) "POST" else "PATCH", startUrl)
        val loc: String = try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
            c.setRequestProperty("X-Upload-Content-Length", f.length().toString())
            c.outputStream.use { it.write(meta.toByteArray(Charsets.UTF_8)) }
            check(c)
            c.getHeaderField("Location") ?: throw IOException("Drive yükleme adresi alınamadı")
        } finally {
            c.disconnect()
        }
        val u = URL(loc).openConnection() as HttpURLConnection
        try {
            u.connectTimeout = 30_000
            u.readTimeout = 300_000
            u.requestMethod = "PUT"
            u.doOutput = true
            u.setRequestProperty("Authorization", "Bearer $token")
            u.setRequestProperty("Content-Type", "application/octet-stream")
            u.setFixedLengthStreamingMode(f.length())
            u.outputStream.use { o -> f.inputStream().use { it.copyTo(o, 256 * 1024) } }
            check(u)
        } finally {
            u.disconnect()
        }
    }

    override fun download(id: String, out: File): Unit = withAuth {
        out.parentFile?.mkdirs()
        val c = open("GET", "$API/files/$id?alt=media")
        try {
            c.readTimeout = 300_000
            check(c)
            c.inputStream.use { i -> out.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
        } finally {
            c.disconnect()
        }
    }

    override fun delete(id: String) {
        withAuth {
            val c = open("DELETE", "$API/files/$id")
            try {
                check(c)
            } finally {
                c.disconnect()
            }
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER = "application/vnd.google-apps.folder"

        fun signInOptions(): GoogleSignInOptions =
            GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(Scope(SCOPE))
                .build()

        fun account(ctx: Context): GoogleSignInAccount? {
            val a = GoogleSignIn.getLastSignedInAccount(ctx) ?: return null
            return if (GoogleSignIn.hasPermissions(a, Scope(SCOPE))) a else null
        }

        fun signedIn(ctx: Context): Boolean = account(ctx) != null
    }
}
