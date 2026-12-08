package com.tefaalexandria.arabeyti

import android.content.Context
import android.os.Build
import android.util.Log

object CrashHandler {
    private const val PREFS = "crash"
    private const val KEY = "last"

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val info = Log.getStackTraceString(e) +
                    "\n\nالجهاز: " + Build.MANUFACTURER + " " + Build.MODEL +
                    "\nأندرويد: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                app.getSharedPreferences(PREFS, 0).edit().putString(KEY, info).commit()
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }

    fun take(ctx: Context): String? {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, 0)
        val v = sp.getString(KEY, null)
        if (v != null) sp.edit().remove(KEY).commit()
        return v
    }
}
