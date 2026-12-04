package com.processosofia.autoaceite.service

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.model.OfferData
import com.processosofia.autoaceite.storage.Prefs

class UberNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "UberNotifListener"
        const val UBER_PKG = "com.ubercab.driver"
        const val ACTION_UBER_NOTIF = "com.processosofia.autoaceite.UBER_NOTIFICACAO"
        const val EXTRA_TITULO  = "titulo"
        const val EXTRA_TEXTO   = "texto"
        const val EXTRA_OFERTA  = "oferta_json"
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != UBER_PKG) return

        val extras = sbn.notification.extras ?: return
        val titulo = extras.getString(Notification.EXTRA_TITLE) ?: ""
        val texto  = extras.getString(Notification.EXTRA_TEXT)
            ?: extras.getString(Notification.EXTRA_BIG_TEXT)
            ?: ""

        Log.d(TAG, "Uber notif → titulo='$titulo' texto='$texto'")

        if (titulo.isBlank() && texto.isBlank()) return

        // Tentar extrair dados da corrida do texto da notificação
        val oferta = parsearNotificacao(titulo, texto)

        // Salvar no histórico + mostrar card flutuante (fallback quando o
        // Uber está totalmente em background e a acessibilidade não vê a janela)
        if (oferta != null) {
            val config = Prefs.loadConfig(applicationContext)
            Prefs.addOferta(applicationContext, oferta)
            OverlayCard.mostrar(applicationContext, oferta, config)
        }

        // Broadcast para a MainActivity mostrar
        sendBroadcast(Intent(ACTION_UBER_NOTIF).apply {
            putExtra(EXTRA_TITULO, titulo)
            putExtra(EXTRA_TEXTO, texto)
            if (oferta != null) putExtra(EXTRA_OFERTA, oferta.toString())
        })

        // Também acionar o broadcast principal para atualizar stats
        sendBroadcast(Intent(OfferAccessibilityService.ACTION_OFERTA_RECEBIDA))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // não precisa tratar
    }

    private fun parsearNotificacao(titulo: String, texto: String): OfferData? {
        val conteudo = "$titulo $texto"

        // Tentar extrair valor: "R$ 12,50" ou "R$12.50"
        val valorMatch = Regex("""R\$\s*([\d]+[,.][\d]+)""").find(conteudo)
        val valor = valorMatch?.groupValues?.get(1)
            ?.replace(",", ".")?.toDoubleOrNull() ?: return null

        if (valor <= 0.0) return null

        // Distância ao pickup: "2,3 km" ou "2.3km"
        val distMatch = Regex("""([\d]+[,.][\d]+)\s*km""", RegexOption.IGNORE_CASE).find(conteudo)
        val dist = distMatch?.groupValues?.get(1)?.replace(",", ".")?.toDoubleOrNull() ?: 0.0

        // Tempo: "X min"
        val minMatch = Regex("""([\d]+)\s*min""", RegexOption.IGNORE_CASE).find(conteudo)
        val min = minMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

        return OfferData(
            valorBruto = valor,
            distanciaAtePassageiro = dist,
            duracaoTotalMin = min,
            tipoCorrida = "push_notif",
            enderecoOrigem = texto,
            decisao = Decisao.PENDENTE
        )
    }
}
