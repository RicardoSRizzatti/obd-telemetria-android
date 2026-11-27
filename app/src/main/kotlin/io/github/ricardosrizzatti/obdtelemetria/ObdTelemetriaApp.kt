package io.github.ricardosrizzatti.obdtelemetria

import android.app.Application
import android.os.StrictMode
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class ObdTelemetriaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // NFR-12/P7: em release só avisos e erros no Logcat; o app nunca registra VIN nem GPS.
        Logger.setMinSeverity(if (BuildConfig.DEBUG) Severity.Debug else Severity.Warn)
        if (BuildConfig.DEBUG) {
            // NFR-03: nada de disco ou rede na main thread.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy
                    .Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .build(),
            )
        }
    }
}
