package com.apkat.app.utils

import android.util.Log
import com.apkat.app.BuildConfig

/**
 * Logging that never includes personal data: callers pass only tags, codes and exception
 * class names. Debug/info logs are compiled out of release builds (see proguard-rules.pro).
 */
object SafeLog {
    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) Log.d("Apkat/$tag", message)
    }

    fun w(tag: String, message: String) {
        Log.w("Apkat/$tag", message)
    }

    fun e(tag: String, message: String, t: Throwable? = null) {
        // Only the exception type is logged; messages can echo server data.
        Log.e("Apkat/$tag", if (t != null) "$message (${t.javaClass.simpleName})" else message)
    }
}
