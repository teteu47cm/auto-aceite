package com.processosofia.autoaceite.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Display
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.processosofia.autoaceite.MainActivity
import com.processosofia.autoaceite.R
import com.processosofia.autoaceite.engine.FilterEngine
import com.processosofia.autoaceite.engine.OfferParser
import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.OfferData
import com.processosofia.autoaceite.storage.Prefs

class OfferAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AutoAceite"
        const val UBER_DRIVER_PKG = "com.ubercab.driver"

        const val ACTION_OFERTA_RECEBIDA = "com.processosofia.autoaceite.OFERTA_RECEBIDA"
        const val EXTRA_OFERTA_JSON = "oferta_json"

        private const val CHANNEL_ID = "autoaceite_corridas"
        private const val CHANNEL_NAME = "Corridas AutoAceite"

        // ID fixo: cada nova oferta SUBSTITUI a notificação anterior em vez
        // de empilhar — a gaveta sempre mostra só a última corrida tocada.
        private const val NOTIF_ID_OFERTA = 2001

        var instance: OfferAccessibilityService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    // Dedup: mesma oferta (valor+pickup) não é reprocessada por 60s
    private var ultimaAssinatura = ""
    private var ultimaAssinaturaMs = 0L
    private val DEDUP_MS = 60_000L
    // Throttle de captura de tela (takeScreenshot é limitado a ~1/s pelo sistema)
    private var ultimoScreenshotMs = 0L
    private val SCREENSHOT_MS = 1200L
    // Caixa do botão "Selecionar/Aceitar" detectada pelo OCR (p/ toque por coordenada)
    private var ultimoBotaoBox: Rect? = null
    // Ação automática pendente (para cancelar se o motorista recusar manualmente via swipe)
    private var acaoPendente: Runnable? = null
    private val DEBUG_OCR = true

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        criarCanalNotificacao()
        Log.d(TAG, "Serviço de acessibilidade conectado")
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != UBER_DRIVER_PKG) return

        val tipo = event.eventType
        if (tipo != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            tipo != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return

        val config = Prefs.loadConfig(this)
        if (!config.autoAceiteAtivo) return

        // O card de oferta do Uber NÃO expõe texto por acessibilidade (é Surface),
        // então capturamos a tela e lemos por OCR. Throttle p/ respeitar o limite.
        val agora = System.currentTimeMillis()
        if (agora - ultimoScreenshotMs < SCREENSHOT_MS) return
        if (OverlayCard.visivel) return  // não faz OCR do nosso próprio card
        ultimoScreenshotMs = agora
        capturarTela(config)
    }

    override fun onInterrupt() {
        Log.d(TAG, "Serviço interrompido")
    }

    // ── OCR: captura de tela + reconhecimento ───────────────────────────────

    private fun capturarTela(config: FilterConfig) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return  // takeScreenshot é API 30+
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val hw = result.hardwareBuffer
                        val bmp = try {
                            Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (e: Exception) { null } finally { hw.close() }
                        if (bmp == null) return
                        OcrReader.processar(bmp) { res ->
                            bmp.recycle()
                            if (res != null) processarOcr(res, config)
                        }
                    }
                    override fun onFailure(errorCode: Int) {
                        // rate-limit do sistema é normal; ignora
                    }
                })
        } catch (e: Exception) {
            Log.w(TAG, "takeScreenshot erro: ${e.message}")
        }
    }

    private fun processarOcr(res: OcrReader.Resultado, config: FilterConfig) {
        val texts = res.textos
        if (DEBUG_OCR) Log.d(TAG, "OCR textos=${texts.take(50)}")

        if (!OfferParser.isOfferTexts(texts)) return

        val oferta = OfferParser.parseFromTexts(texts) ?: return

        val agora = System.currentTimeMillis()
        val assinatura = "%.2f|%.1f|%.1f".format(
            oferta.valorBruto, oferta.distanciaAtePassageiro, oferta.distanciaCorrida)
        if (assinatura == ultimaAssinatura && agora - ultimaAssinaturaMs < DEDUP_MS) return
        ultimaAssinatura = assinatura
        ultimaAssinaturaMs = agora

        Log.d(TAG, "OCR OFERTA: R$%.2f | pickup %.1f | corrida %.1f | %.0f min | nota %.2f"
            .format(oferta.valorBruto, oferta.distanciaAtePassageiro, oferta.distanciaCorrida,
                oferta.duracaoTotalMin, oferta.notaPassageiro))

        val resultado = FilterEngine.avaliar(oferta, config)
        val decisao = resultado.decisao
        val ofertaFinal = oferta.copy(
            decisao = decisao,
            motivoRejeicao = resultado.detalhes.filter { !it.passou }
                .joinToString("; ") { it.motivo }
        )

        // Guarda a caixa do botão para tocar por coordenada
        val botaoBox = res.boxDe(listOf("selecionar", "aceitar", "accept", "confirmar", "select"))
        ultimoBotaoBox = botaoBox

        Prefs.addOferta(this, ofertaFinal)
        sendBroadcast(Intent(ACTION_OFERTA_RECEBIDA).apply {
            putExtra(EXTRA_OFERTA_JSON, ofertaFinal.toString())
        })
        if (config.vibrarAoAtuar) vibrar(decisao)
        enviarNotificacao(ofertaFinal, config)

        // O overlay some pouco depois da ação automática executar (dá tempo
        // de ver o resultado "ACEITO/REJEITADO"), então segue o mesmo tempo
        // configurado em "Tempo antes de agir" na tela de Filtros.
        val autoHideMs = config.delayAcaoMs + 1000L

        // Uber em primeiro plano → barra compacta (não cobre o card nativo).
        // Uber minimizado → card completo (motorista não vê a tela do Uber).
        val ubaEmPrimeiroPlano = rootInActiveWindow?.packageName?.toString() == UBER_DRIVER_PKG
        if (ubaEmPrimeiroPlano) {
            OverlayCard.esconder()
            OverlayBar.mostrar(this, ofertaFinal, config, autoHideMs)
        } else {
            OverlayBar.esconder()
            OverlayCard.mostrar(this, ofertaFinal, config, autoHideMs, onRecusarManual = {
                recusarManualmente(ofertaFinal)
            })
        }

        Log.d(TAG, "Decisão: $decisao | ${FilterEngine.resumoDetalhes(resultado)}")

        // Cancela qualquer ação pendente anterior antes de agendar a nova
        acaoPendente?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { executarAcaoOcr(decisao) }
        acaoPendente = runnable
        handler.postDelayed(runnable, config.delayAcaoMs)
    }

    /**
     * Chamado quando o motorista arrasta o card overlay para cima (recusar manual).
     * Cancela a ação automática pendente (não deixa tocar "Selecionar"), atualiza
     * o histórico para REJEITADO e tenta dispensar a oferta na tela real do Uber.
     */
    private fun recusarManualmente(oferta: OfferData) {
        acaoPendente?.let { handler.removeCallbacks(it) }
        acaoPendente = null

        val atualizada = oferta.copy(decisao = Decisao.REJEITAR, motivoRejeicao = "Recusado manualmente (swipe)")
        Prefs.atualizarOferta(this, oferta.timestampMs, atualizada)
        sendBroadcast(Intent(ACTION_OFERTA_RECEBIDA))
        vibrar(Decisao.REJEITAR)

        // Melhor esforço: dispensa a oferta na tela real via swipe-up (gesto
        // universal de "dispensar" quando não há botão de recusa visível)
        swipeParaDispensar()

        Log.d(TAG, "Recusado manualmente pelo motorista (swipe no card)")
    }

    private fun swipeParaDispensar() {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.55f
        val endY = metrics.heightPixels * 0.15f

        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 250))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun executarAcaoOcr(decisao: Decisao) {
        acaoPendente = null
        if (!Prefs.loadConfig(this).autoAceiteAtivo) return
        if (decisao != Decisao.ACEITAR) return  // por segurança, só aceite é automático
        val box = ultimoBotaoBox ?: return
        Log.d(TAG, "Tocando botão em (${box.exactCenterX()}, ${box.exactCenterY()})")
        tapNoPonto(box.exactCenterX(), box.exactCenterY())
    }

    private fun tapNoPonto(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(gesture, null, null)
    }

    /**
     * Procura a tela de oferta em TODAS as janelas do Uber (não só a ativa).
     * A oferta em tempo real costuma aparecer numa janela de overlay/dialog
     * separada da janela do mapa, então rootInActiveWindow não a enxerga.
     */
    private fun dumpJanelas() {
        try {
            val janelas = windows
            Log.d(TAG, "=== DUMP: ${janelas.size} janelas ===")
            for (w in janelas) {
                val r = w.root ?: continue
                val pkg = r.packageName?.toString() ?: "?"
                if (pkg != UBER_DRIVER_PKG) continue
                val texts = OfferParser.coletarTextos(r)
                val ehOferta = OfferParser.isOfferTexts(texts)
                Log.d(TAG, "janela id=${w.id} type=${w.type} oferta=$ehOferta textos=${texts.take(40)}")
            }
            // também a janela ativa
            rootInActiveWindow?.let { r ->
                if (r.packageName?.toString() == UBER_DRIVER_PKG) {
                    val texts = OfferParser.coletarTextos(r)
                    Log.d(TAG, "ATIVA oferta=${OfferParser.isOfferTexts(texts)} textos=${texts.take(40)}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "dump falhou: ${e.message}")
        }
    }

    private fun encontrarJanelaDeOferta(): AccessibilityNodeInfo? {
        // 1) Tenta a janela ativa (funciona para reserva / tela cheia)
        rootInActiveWindow?.let { ativa ->
            if (ativa.packageName?.toString() == UBER_DRIVER_PKG &&
                OfferParser.isOfferScreen(ativa)) return ativa
        }
        // 2) Varre todas as janelas visíveis
        for (w in windows) {
            val r = w.root ?: continue
            if (r.packageName?.toString() != UBER_DRIVER_PKG) continue
            if (OfferParser.isOfferScreen(r)) {
                Log.d(TAG, "Oferta encontrada na janela ${w.id} (type=${w.type})")
                return r
            }
        }
        return null
    }

    // ── Notificação ───────────────────────────────────────────────────────

    private fun criarCanalNotificacao() {
        val canal = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notificações de corridas avaliadas pelo AutoAceite"
            enableVibration(false) // vibração já é feita pelo serviço
        }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(canal)
    }

    /**
     * Notificação expandida estilo GigU: métricas em colunas com barra verde,
     * endereços com marcadores e botões para abrir no mapa. Usa RemoteViews
     * + DecoratedCustomViewStyle (mantém cabeçalho padrão do sistema: ícone,
     * nome do app e horário — como "GigU 17:20" na referência).
     */
    private fun enviarNotificacao(oferta: OfferData, config: FilterConfig) {
        // Seed único por oferta (não pelo ID da notificação, que agora é fixo)
        // — evita que os botões "Mapa Emb./Dest." de ofertas diferentes
        // colidam entre si, mas a notificação em si sempre substitui a anterior.
        val seed = (oferta.timestampMs % Int.MAX_VALUE).toInt()

        val abrirApp = PendingIntent.getActivity(
            this, seed,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val cor = when (oferta.decisao) {
            Decisao.ACEITAR  -> 0xFF39D353.toInt()
            Decisao.REJEITAR -> 0xFFF85149.toInt()
            else             -> 0xFFD29922.toInt()
        }

        val resumo = "R$ %.2f · %s · %.1fkm · %s".format(
            oferta.valorBruto, oferta.duracaoFormatada(), oferta.distanciaTotal(),
            oferta.tag.ifEmpty { oferta.tipoCorrida.ifEmpty { "Corrida" } }
        )

        val big = RemoteViews(packageName, R.layout.notif_expanded)
        big.setTextViewText(R.id.notifResumo, resumo)

        big.setTextViewText(R.id.notifRpkm, "%.2f".format(oferta.valorPorKm()))
        big.setTextColor(R.id.notifRpkm, cor)
        big.setTextViewText(R.id.notifRph, "%.2f".format(oferta.valorPorHora()))
        big.setTextColor(R.id.notifRph, cor)
        big.setTextViewText(R.id.notifNota,
            if (oferta.notaPassageiro > 0) "%.2f".format(oferta.notaPassageiro) else "—")
        big.setTextColor(R.id.notifNota, cor)
        big.setTextViewText(R.id.notifLucro, "%.2f".format(oferta.valorLiquido(config.custoKm)))
        big.setTextColor(R.id.notifLucro, cor)

        big.setTextViewText(R.id.notifOrigem, oferta.enderecoOrigem.ifEmpty { "—" })
        big.setTextViewText(R.id.notifDestino, oferta.enderecoDestino.ifEmpty { "—" })

        if (oferta.motivoRejeicao.isNotEmpty()) {
            big.setViewVisibility(R.id.notifMotivo, View.VISIBLE)
            big.setTextViewText(R.id.notifMotivo, oferta.motivoRejeicao)
        } else {
            big.setViewVisibility(R.id.notifMotivo, View.GONE)
        }

        if (oferta.enderecoOrigem.isNotEmpty()) {
            val piMapaEmb = PendingIntent.getActivity(
                this, seed * 10 + 1,
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(oferta.enderecoOrigem))),
                PendingIntent.FLAG_IMMUTABLE
            )
            big.setOnClickPendingIntent(R.id.notifBtnMapaEmb, piMapaEmb)
        }
        if (oferta.enderecoDestino.isNotEmpty()) {
            val piMapaDest = PendingIntent.getActivity(
                this, seed * 10 + 2,
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(oferta.enderecoDestino))),
                PendingIntent.FLAG_IMMUTABLE
            )
            big.setOnClickPendingIntent(R.id.notifBtnMapaDest, piMapaDest)
        }

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(resumo)
            .setContentText("R$/Km %.2f · R$/Hora %.2f · Nota %.2f"
                .format(oferta.valorPorKm(), oferta.valorPorHora(), oferta.notaPassageiro))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomBigContentView(big)
            .setColor(cor)
            .setContentIntent(abrirApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID_OFERTA, notif)
    }

    // ── Execução da ação ──────────────────────────────────────────────────

    private fun executarAcao(decisao: Decisao, oferta: OfferData) {
        if (!Prefs.loadConfig(this).autoAceiteAtivo) return

        // Procura a janela da oferta em todas as janelas (overlay incluso)
        val root = encontrarJanelaDeOferta() ?: rootInActiveWindow ?: return
        if (root.packageName?.toString() != UBER_DRIVER_PKG) return

        when (decisao) {
            Decisao.ACEITAR -> {
                val btn = OfferParser.findAcceptButton(root)
                if (btn != null) clicarNode(btn) else swipeAceitar()
            }
            Decisao.REJEITAR -> {
                val btn = OfferParser.findDeclineButton(root)
                btn?.let { clicarNode(it) }
            }
            Decisao.MANUAL, Decisao.PENDENTE -> Unit
        }
    }

    private fun clicarNode(node: AccessibilityNodeInfo) {
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun swipeAceitar() {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.8f
        val endY = metrics.heightPixels * 0.4f

        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun vibrar(decisao: Decisao) {
        val vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        val pattern = when (decisao) {
            Decisao.ACEITAR  -> longArrayOf(0, 100, 50, 100)
            Decisao.REJEITAR -> longArrayOf(0, 400)
            else             -> longArrayOf(0, 50)
        }
        vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}
