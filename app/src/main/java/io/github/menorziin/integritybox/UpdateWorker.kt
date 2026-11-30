package io.github.menorziin.integritybox

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters

class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val update = ModuleInfo.checkUpdate() ?: return Result.success()

        val prefs = applicationContext.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong("notified_code", 0) >= update.versionCode) return Result.success()

        if (notify(applicationContext, update)) {
            prefs.edit().putLong("notified_code", update.versionCode).apply()
        }
        return Result.success()
    }

    companion object {
        fun notify(context: Context, update: ModuleInfo.Update): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }

            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_SHOW_UPDATE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val notification = Notification.Builder(context, App.UPDATE_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_box)
                .setContentTitle("Integrity Box ${update.version} disponível")
                .setContentText("Você está na ${update.installedVersion}. Toque para atualizar.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()

            context.getSystemService(NotificationManager::class.java).notify(1, notification)
            return true
        }
    }
}
