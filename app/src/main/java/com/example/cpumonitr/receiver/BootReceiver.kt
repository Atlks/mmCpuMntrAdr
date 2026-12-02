package com.example.cpumonitr.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.cpumonitr.service.MonitorService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MonitorService.start(context)
    }
}
