package com.processosofia.autoaceite.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.processosofia.autoaceite.MainActivity
import com.processosofia.autoaceite.R
import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.storage.Prefs

class FloatingBubbleService : Service() {

    companion object {
        private const val CHANNEL_ID = "autoaceite_bubble"
        const val ACTION_ATUALIZAR = "com.processosofia.autoaceite.BUBBLE_ATUALIZAR"

        fun iniciar(ctx: Context) {
            val intent = Intent(ctx, FloatingBubbleService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun parar(ctx: Context) {
            ctx.stopService(Intent(ctx, FloatingBubbleService::class.java))
        }
    }

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var params: WindowManager.LayoutParams? = null

    private val atualizarReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            atualizarBadge()
        }
    }

    override fun onCreate() {
        super.onCreate()
        criarCanalForeground()
        startForeground(999, buildForegroundNotif())
        inflarBolha()
        registrarReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        atualizarBadge()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(atualizarReceiver) } catch (_: Exception) {}
        bubbleView?.let { windowManager?.removeView(it) }
        bubbleView = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ── Bolha ─────────────────────────────────────────────────────────────

    private fun inflarBolha() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        bubbleView = LayoutInflater.from(this).inflate(R.layout.floating_bubble, null)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 300
        }

        windowManager?.addView(bubbleView, params)

        configurarArrastar()
        atualizarBadge()
    }

    private fun configurarArrastar() {
        val view = bubbleView ?: return
        var inicioX = 0
        var inicioY = 0
        var touchX = 0f
        var touchY = 0f
        var arrastando = false

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    inicioX = params?.x ?: 0
                    inicioY = params?.y ?: 0
                    touchX = event.rawX
                    touchY = event.rawY
                    arrastando = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (Math.abs(dx) > 5 || Math.abs(dy) > 5) arrastando = true
                    if (arrastando) {
                        params?.x = inicioX + dx
                        params?.y = inicioY + dy
                        windowManager?.updateViewLayout(view, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!arrastando) {
                        // Tap: abre o app
                        val intent = Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(intent)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun atualizarBadge() {
        val view = bubbleView ?: return
        val badge = view.findViewById<TextView>(R.id.bubbleBadge) ?: return
        val halo  = view.findViewById<View>(R.id.bubbleHalo) ?: return

        val historico = Prefs.loadHistorico(this)
        val hoje = System.currentTimeMillis() - 8 * 60 * 60 * 1000L // últimas 8h
        val count = historico.count { it.timestampMs >= hoje }

        if (count > 0) {
            badge.visibility = View.VISIBLE
            badge.text = if (count > 99) "99+" else "$count"
        } else {
            badge.visibility = View.GONE
        }

        // Verde se monitorando, azul padrão
        val config = Prefs.loadConfig(this)
        if (config.autoAceiteAtivo) {
            halo.setBackgroundResource(R.drawable.bubble_halo)
        } else {
            halo.background = null
        }
    }

    private fun registrarReceiver() {
        val filter = IntentFilter().apply {
            addAction(OfferAccessibilityService.ACTION_OFERTA_RECEBIDA)
            addAction(UberNotificationListener.ACTION_UBER_NOTIF)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(atualizarReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(atualizarReceiver, filter)
        }
    }

    // ── Foreground notification ───────────────────────────────────────────

    private fun criarCanalForeground() {
        val canal = NotificationChannel(
            CHANNEL_ID, "AutoAceite Ativo", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Indica que o AutoAceite está monitorando em segundo plano" }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(canal)
    }

    private fun buildForegroundNotif() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle("AutoAceite monitorando")
        .setContentText("Tocando para abrir o app")
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()
}
