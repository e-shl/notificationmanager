package com.notificationmanager.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.notificationmanager.app.data.AppRepository
import com.notificationmanager.app.engine.NotificationEngine

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val appContext = context.applicationContext
        val repository = AppRepository.getInstance(appContext)
        val engine = NotificationEngine(appContext, repository)
        engine.restoreDaemonStateIfNeeded()
        DaemonNotificationListener.instance?.sweepActiveNotifications()
    }
}