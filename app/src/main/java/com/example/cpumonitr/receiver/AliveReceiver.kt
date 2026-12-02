package com.example.cpumonitr.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.cpumonitr.service.MonitorService
import com.example.cpumonitr.util.KeepAliveHelper

class AliveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.example.cpumonitr.ACTION_CHECK_ALIVE") {
            if (!MonitorService.isRunning) {
                MonitorService.start(context)
            }
            KeepAliveHelper.scheduleAliveCheck(context)
        }
    }
}
