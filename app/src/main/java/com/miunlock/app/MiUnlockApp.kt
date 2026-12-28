package com.miunlock.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.miunlock.app.data.AppContainer
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.LogLevel
import com.miunlock.app.data.LogSanitizer
import com.miunlock.app.data.LogTag
import com.miunlock.app.service.UnlockService
import java.io.File

class MiUnlockApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        installCrashHandler()
        container = AppContainer(this)
        createChannels()
        reportPreviousCrash()
    }

    /**
     * Ловит падения. Без этого тестер видит только «приложение закрылось»,
     * а причина пропадает вместе с процессом. Событие сразу пишется во внутреннее
     * хранилище журнала и появится в консоли при следующем запуске.
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { DebugLog.recordCrash(thread, error) }
                .onFailure { Log.e("MiUnlockApp", "не удалось сохранить отчёт о падении", it) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Старый файл отчёта версий до 1.7 переносится в журнал и удаляется. */
    private fun reportPreviousCrash() {
        val file = crashFile()
        if (!file.exists()) return
        runCatching {
            val text = LogSanitizer.redact(file.readText())
            file.delete()
            DebugLog.add(
                LogLevel.ERROR,
                LogTag.APP,
                "прошлый запуск завершился падением:\n${text.takeLast(4000)}",
            )
        }
    }

    private fun crashFile() = File(filesDir, "last_crash.txt")

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    UnlockService.STATUS_CHANNEL,
                    getString(R.string.channel_status_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = getString(R.string.channel_status_desc) }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    UnlockService.RESULT_CHANNEL,
                    getString(R.string.channel_result_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply { description = getString(R.string.channel_result_desc) }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    UnlockService.STATUS_INDICATOR_CHANNEL,
                    getString(R.string.channel_status_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = getString(R.string.channel_status_desc)
                    setSound(null, null)
                }
            )
        }
    }
}
