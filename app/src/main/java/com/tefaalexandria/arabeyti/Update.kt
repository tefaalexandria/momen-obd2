package com.tefaalexandria.arabeyti

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
