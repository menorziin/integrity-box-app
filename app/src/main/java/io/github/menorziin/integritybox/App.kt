package io.github.menorziin.integritybox

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.topjohnwu.superuser.Shell
import java.util.concurrent.TimeUnit

class App : Application() {

    companion object {
        const val UPDATE_CHANNEL = "module_updates"
        const val PREFS = "app"

        init {
            Shell.enableVerboseLogging = false
            Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(15))
        }
    }

    override fun onCreate() {
        super.onCreate()

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(UPDATE_CHANNEL, "Atualizações do módulo", NotificationManager.IMPORTANCE_DEFAULT)
        )

        val request = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "module-update-check",
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}
