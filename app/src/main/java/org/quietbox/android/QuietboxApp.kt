package org.quietbox.android

import android.app.Application
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.data.UpdateChecker
import java.io.File

class QuietboxApp : Application() {
    val configFile: File by lazy { File(filesDir, "config.toml") }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(this) }
    val quietboxRepository: QuietboxRepository by lazy { QuietboxRepository(this, configFile) }
    val updateChecker: UpdateChecker by lazy { UpdateChecker(preferencesRepository) }
}
