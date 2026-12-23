package dev.bandnav.phone

import android.content.Context
import androidx.core.content.edit

/** The user's keys for weather services. They stay in the private storage of the app and are never backed up, shown in a text or logged. */
class Keys(context: Context) {
    private val store = context.getSharedPreferences("keys", Context.MODE_PRIVATE)

    operator fun get(provider: Provider): String = store.getString(provider.name, "")!!
    operator fun set(provider: Provider, key: String) = store.edit { putString(provider.name, clean(key)) }

    companion object {
        /** A key has no spaces; a pasted one often does. */
        fun clean(key: String) = key.filterNot { it.isWhitespace() || it.isISOControl() }.take(100)
    }
}
