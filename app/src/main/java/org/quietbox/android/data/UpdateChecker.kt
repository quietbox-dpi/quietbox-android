package org.quietbox.android.data

import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.quietbox.android.BuildConfig

data class Latest(val version: String, val changes: List<String>)

/** Asks the website once a day whether there is a newer version of the app. */
class UpdateChecker(private val preferences: PreferencesRepository) {
    private val _update = MutableStateFlow<Latest?>(null)

    /** The newer version to tell the user about. */
    val update: StateFlow<Latest?> = _update.asStateFlow()

    suspend fun check(language: String) {
        // also when the clock was set back, or it could take years
        if (abs(System.currentTimeMillis() - preferences.updatesCheckedAt()) < DAY) return
        checkNow(language, hidden = preferences.hiddenUpdate())
    }

    /** Whether there is a newer version than this one, apart from [hidden]. Null if the website cannot be reached. */
    suspend fun checkNow(language: String, hidden: String? = null): Boolean? {
        // without an answer it does not count as a check, so the next opening of the app tries again
        val latest = withContext(Dispatchers.IO) { runCatching { read(fetch(), language) }.getOrNull() } ?: return null
        preferences.setUpdatesCheckedAt(System.currentTimeMillis())
        if (!isNewer(latest.version, BuildConfig.VERSION_NAME) || latest.version == hidden) return false
        _update.value = latest
        return true
    }

    /** Closes the message, which comes back with the next check. */
    fun close() {
        _update.value = null
    }

    /** Never tells about this version again. */
    suspend fun hide(version: String) {
        close()
        preferences.setHiddenUpdate(version)
    }

    companion object {
        private const val ADDRESS = "https://quietbox-dpi.github.io/latest.json"
        private const val DAY = 24 * 60 * 60 * 1000L

        private fun fetch(): String {
            val connection = URL(ADDRESS).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            try {
                return connection.inputStream.bufferedReader().readText()
            } finally {
                connection.disconnect()
            }
        }

        internal fun read(json: String, language: String): Latest {
            val app = JSONObject(json).getJSONObject("android")
            val changes = app.getJSONObject("changes").getJSONArray(language)
            return Latest(app.getString("version"), List(changes.length()) { changes.getString(it) })
        }

        internal fun isNewer(a: String, b: String): Boolean {
            val (numbersA, finalA) = parse(a) ?: return false
            val (numbersB, finalB) = parse(b) ?: return false
            for (i in 0 until maxOf(numbersA.size, numbersB.size)) {
                val order = numbersA.getOrElse(i) { 0 }.compareTo(numbersB.getOrElse(i) { 0 })
                if (order != 0) return order > 0
            }
            return finalA && !finalB
        }

        /** The numbers, and whether it is a final version: a test version such as 0.3-testing comes before 0.3. */
        private fun parse(version: String): Pair<List<Int>, Boolean>? {
            val numbers = version.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
            return numbers to ('-' !in version)
        }
    }
}
