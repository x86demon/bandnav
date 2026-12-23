package dev.bandnav.phone

import android.content.Context
import android.content.Intent
import androidx.core.content.edit

/**
 * For screenshots, only in debug builds: adb shell am start -n dev.bandnav.phone/.MainActivity --es theme dark --ef font 2.0
 * Stays until --es theme auto.
 */
object Preview {
    private fun store(context: Context) = context.getSharedPreferences("preview", Context.MODE_PRIVATE)

    fun read(context: Context, intent: Intent) {
        val theme = intent.getStringExtra("theme") ?: return
        store(context).edit { putString("theme", theme); putFloat("font", intent.getFloatExtra("font", 0f)) }
    }

    fun dark(context: Context): Boolean? = when (store(context).getString("theme", null)) { "dark" -> true; "light" -> false; else -> null }
    fun font(context: Context): Float? = store(context).getFloat("font", 0f).takeIf { it > 0 }
}
