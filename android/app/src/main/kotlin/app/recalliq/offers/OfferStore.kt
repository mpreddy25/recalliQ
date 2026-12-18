package app.recalliq.offers

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Offers the user dismissed, and the ones already reminded about, kept on the phone. */
@Singleton
class OfferStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("offers", Context.MODE_PRIVATE)
    private val _dismissed = MutableStateFlow(prefs.getStringSet(DISMISSED, emptySet()).orEmpty().toSet())
    val dismissed: StateFlow<Set<String>> = _dismissed

    fun dismiss(key: String) {
        _dismissed.value = _dismissed.value + key
        prefs.edit().putStringSet(DISMISSED, _dismissed.value).apply()
    }

    /** True the first time an offer is reminded about, so each gets one notification. */
    fun firstReminder(key: String): Boolean {
        val done = prefs.getStringSet(REMINDED, emptySet()).orEmpty()
        if (key in done) return false
        prefs.edit().putStringSet(REMINDED, (done + key).toList().takeLast(500).toSet()).apply()
        return true
    }

    private companion object {
        const val DISMISSED = "dismissed"
        const val REMINDED = "reminded"
    }
}
