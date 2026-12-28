package com.boss.hunt

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class HuntBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("hunt", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("mic_enabled", false)) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("mic_enabled", false).apply()
            return
        }
        try {
            val service = Intent(context, AlwaysOnMicService::class.java).setAction(AlwaysOnMicService.ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service) else context.startService(service)
        } catch (_: Exception) {
            // OS background-start restrictions can prevent automatic microphone restoration.
        }
    }
}
