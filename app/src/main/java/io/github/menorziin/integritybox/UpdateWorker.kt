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
        val prefs = applicationContext.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()

        ModuleInfo.checkUpdate()?.let { update ->
            if (prefs.getLong("notified_code", 0) < update.versionCode && notify(applicationContext, update)) {
                prefs.edit().putLong("notified_code", update.versionCode).apply()
            }
        }

        KeyboxChecker.check()?.let { result ->
            if (result.revoked && prefs.getString("revoked_notified", null) != result.keyboxHash &&
                notifyRevoked(applicationContext, result)
            ) {
                prefs.edit().putString("revoked_notified", result.keyboxHash).apply()
            }
        }

        return Result.success()
    }

    companion object {
        private fun canNotify(context: Context): Boolean =
            Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun notifyRevoked(context: Context, result: KeyboxChecker.Result): Boolean {
            if (!canNotify(context)) return false

            val open = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val notification = Notification.Builder(context, App.UPDATE_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_box)
                .setContentTitle("Seu keybox foi revogado")
                .setContentText("O Google revogou o keybox atual. Troque por outro no Integrity Box.")
                .setStyle(Notification.BigTextStyle().bigText(
                    "O Google revogou o keybox atual" +
                        (result.reason?.let { " (motivo: $it)" } ?: "") +
                        ". O Play Integrity vai falhar até você trocar por outro no Integrity Box."
                ))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()

            context.getSystemService(NotificationManager::class.java).notify(2, notification)
            return true
        }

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
