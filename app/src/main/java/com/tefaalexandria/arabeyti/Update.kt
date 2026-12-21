package com.tefaalexandria.arabeyti

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object UpdateChecker {
    const val REPO = "tefaalexandria/momen-obd2"
    const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** آخر tag في صفحة الريلز، أو null لو مفيش نت أو مفيش ريلز. */
    fun latestTag(): String? = runCatching<String?> {
        val c = URL(API).openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 5000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "MomenOBD2")
        try {
            if (c.responseCode != 200) return@runCatching null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            JSONObject(body).optString("tag_name").trim().takeIf { it.isNotEmpty() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** نسخة منشورة: رقمها، لينك الـAPK، وبصمة الملف. */
    data class Release(val tag: String, val version: String, val apkUrl: String, val sha256: String, val size: Long)

    /** آخر ريليس على جيت هاب: رقمه ولينك الـAPK والبصمة اللي الملف لازم يطابقها. */
    fun latestRelease(): Release? = runCatching {
        val body = get(API) ?: return@runCatching null
        val o = JSONObject(body)
        val tag = o.optString("tag_name").trim()
        if (tag.isEmpty()) return@runCatching null
        val assets = o.optJSONArray("assets") ?: return@runCatching null
        var sidecar = ""
        var found: Release? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (name.endsWith(".apk.sha256", ignoreCase = true) || name.equals("sha256.txt", ignoreCase = true)) {
                sidecar = a.optString("browser_download_url").trim()
                continue
            }
            if (!name.endsWith(".apk", ignoreCase = true) || found != null) continue
            val digest = a.optString("digest").trim().removePrefix("sha256:").lowercase()
            found = Release(
                tag = tag,
                version = tag.removePrefix("v").removePrefix("V"),
                apkUrl = a.optString("browser_download_url").trim(),
                sha256 = digest,
                size = a.optLong("size", 0L)
            )
        }
        val r = found ?: return@runCatching null
        // مفيش بصمة جوه الريليس؟ الريليس بينشرها في ملف جنبه، فنقراها من هناك قبل أي تنزيل
        if (r.sha256.isBlank() && sidecar.isNotEmpty()) {
            val s = shaFromText(get(sidecar) ?: "")
            if (s.isNotEmpty()) return@runCatching r.copy(sha256 = s)
        }
        r
    }.getOrNull()

    /** أول بصمة sha256 (٦٤ حرف hex) في ملف البصمة المنشور. */
    fun shaFromText(text: String): String =
        Regex("\\b[0-9a-fA-F]{64}\\b").find(text)?.value?.lowercase() ?: ""

    fun sha256(f: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { String.format("%02x", it) }
    }.getOrDefault("")

    /** بينزّل الـAPK في الكاش ويتحقق من البصمة. بيرجع الملف لو سليم، وnull لو ناقص أو مش مطابق. */
    fun downloadApk(ctx: Context, r: Release, onProgress: (Int) -> Unit = {}): File? = runCatching {
        if (r.apkUrl.isBlank()) return@runCatching null
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val dest = File(dir, "momen-obd2-${r.version.ifBlank { "update" }}.apk")
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(r.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "MomenOBD2")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val p = (read * 100 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
        } finally {
            runCatching { conn?.disconnect() }
        }
        if (dest.length() <= 0) { dest.delete(); return@runCatching null }
        if (r.sha256.isNotBlank() && !r.sha256.equals(sha256(dest), ignoreCase = true)) {
            dest.delete()
            return@runCatching null
        }
        dest
    }.getOrNull()

    /** بيسلّم الملف لمثبّت أندرويد؛ هو اللي بيوافق على التثبيت. */
    fun installApk(ctx: Context, f: File): Boolean = runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".apk", f)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    }.getOrDefault(false)

    private fun get(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MomenOBD2")
            }
            if (c.responseCode != 200) null
            else c.inputStream.bufferedReader().use { it.readText() }.take(65536)
        } catch (e: Throwable) {
            null
        } finally {
            runCatching { c?.disconnect() }
        }
    }

    /** v1.4 أحدث من 1.3؟ */
    fun isNewer(latest: String, current: String): Boolean {
        val a = parts(latest)
        val b = parts(current)
        if (a.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").split('.', '-', '_', '+', ' ')
            .mapNotNull { s -> Regex("\\d+").find(s)?.value?.toIntOrNull() }

    fun openReleases(ctx: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent) }.isSuccess
    }

    /** رقم النسخة زي 1.3 — للمقارنة. */
    fun versionName(ctx: Context): String = runCatching {
        val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
        else
            @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        pi.versionName ?: "?"
    }.getOrDefault("?")

    /** اللي بيتعرض للمستخدم: 1.3 (13). */
    fun versionLabel(ctx: Context): String = runCatching {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val pi = pm.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
            (pi.versionName ?: "?") + " (" + pi.longVersionCode + ")"
        } else {
            @Suppress("DEPRECATION")
            val pi = pm.getPackageInfo(ctx.packageName, 0)
            @Suppress("DEPRECATION")
            (pi.versionName ?: "?") + " (" + pi.versionCode + ")"
        }
    }.getOrDefault("?")
}
