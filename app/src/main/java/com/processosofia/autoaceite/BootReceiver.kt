package com.processosofia.autoaceite

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // O AccessibilityService é gerenciado pelo Android —
            // se estava ativo antes do reboot, o Android o reinicia automaticamente.
            // Aqui podemos abrir a tela principal se quisermos notificar.
        }
    }
}
