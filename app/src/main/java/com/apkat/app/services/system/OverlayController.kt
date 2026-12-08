package com.apkat.app.services.system

import android.annotation.SuppressLint
import android.content.Context
import com.apkat.app.R
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * Handler for "Display over other apps". It only ever shows a small, clearly labelled bubble
 * that the user opens from the permission card and closes with a tap. It never captures input
 * or reads other apps. It is hidden automatically when the feature is turned off.
 */
@SuppressLint("StaticFieldLeak") // Holds only an application-context view (see field comment).
object OverlayController {
    // Holds only a view created from the application context, removed on hide(); not an Activity.
    @SuppressLint("StaticFieldLeak")
    private var view: TextView? = null

    val isShowing: Boolean get() = view != null

    fun show(context: Context): Boolean {
        if (view != null) return true
        if (!Settings.canDrawOverlays(context)) return false
        val app = context.applicationContext
        val wm = app.getSystemService(WindowManager::class.java) ?: return false
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val dp = app.resources.displayMetrics.density
        val bubble = TextView(app).apply {
            text = app.getString(R.string.overlay_preview_text)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(Color.parseColor("#E60D0D0D"))
            }
            contentDescription = app.getString(R.string.overlay_preview_description)
            setOnClickListener { hide(app) }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (96 * dp).toInt()
        }
        return try {
            wm.addView(bubble, params)
            view = bubble
            true
        } catch (e: RuntimeException) {
            false
        }
    }

    fun hide(context: Context) {
        val v = view ?: return
        val wm = context.applicationContext.getSystemService(WindowManager::class.java)
        runCatching { wm?.removeView(v) }
        view = null
    }
}
