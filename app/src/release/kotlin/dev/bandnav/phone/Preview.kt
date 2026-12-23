package dev.bandnav.phone

import android.content.Context
import android.content.Intent

/** The debug build can show another theme and text size here. */
object Preview {
    fun read(context: Context, intent: Intent) = Unit
    fun dark(context: Context): Boolean? = null
    fun font(context: Context): Float? = null
}
