package com.processosofia.autoaceite.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.processosofia.autoaceite.R
import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.OfferData

/**
 * Exibe um card flutuante (overlay) com os dados da corrida, mesmo com o
 * Uber Driver em segundo plano. Estilo GIGU/Mystro.
 *
 * Gesto: arrastar o card para CIMA além de um limiar recusa a oferta
 * manualmente (cancela a ação automática pendente e marca REJEITADO).
 */
object OverlayCard {

    private var windowManager: WindowManager? = null
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var autoHide: Runnable? = null
    private var onRecusarManual: (() -> Unit)? = null

    @Volatile var visivel = false
        private set

    fun mostrar(
        ctx: Context,
        oferta: OfferData,
        config: FilterConfig,
        autoHideMs: Long = 15000L,
        onRecusarManual: (() -> Unit)? = null
    ) {
        if (!Settings.canDrawOverlays(ctx)) return
        this.onRecusarManual = onRecusarManual
        handler.post { render(ctx, oferta, config, autoHideMs) }
    }

    fun esconder() {
        handler.post { remover() }
    }

    private fun render(ctx: Context, oferta: OfferData, config: FilterConfig, autoHideMs: Long) {
        remover()

        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_card, null)
        view = v

        // ── Preencher dados ──
        val badge = v.findViewById<TextView>(R.id.ovBadge)
        val (corBadge, txtBadge) = when (oferta.decisao) {
            Decisao.ACEITAR  -> Pair(0xFF3FB950.toInt(), "ACEITO")
            Decisao.REJEITAR -> Pair(0xFFF85149.toInt(), "REJEITADO")
            Decisao.MANUAL   -> Pair(0xFFD29922.toInt(), "MANUAL")
            else             -> Pair(0xFF58A6FF.toInt(), "OFERTA")
        }
        badge.text = txtBadge
        badge.background?.mutate()?.setTint(corBadge)

        v.findViewById<TextView>(R.id.ovTipo).text =
            oferta.tipoCorrida.ifEmpty { "Corrida" }
        v.findViewById<TextView>(R.id.ovNota).text =
            if (oferta.notaPassageiro > 0) "★ %.2f".format(oferta.notaPassageiro) else ""

        v.findViewById<TextView>(R.id.ovValor).text = "R$ %.2f".format(oferta.valorBruto)
        v.findViewById<TextView>(R.id.ovRph).text =
            if (oferta.duracaoTotalMin > 0) "R$ %.0f/h".format(oferta.valorPorHora()) else "—"
        v.findViewById<TextView>(R.id.ovRpkm).text =
            if (oferta.distanciaCorrida > 0) "R$ %.2f/km".format(oferta.valorPorKm()) else "—"

        val liquido = oferta.valorLiquido(config.custoKm)
        v.findViewById<TextView>(R.id.ovLiquido).text = "R$ %.2f".format(liquido)

        v.findViewById<TextView>(R.id.ovPickup).text =
            "%.0f min · %.1f km até o passageiro".format(pickupMin(oferta), oferta.distanciaAtePassageiro)
        v.findViewById<TextView>(R.id.ovEnderecoOrigem).text =
            oferta.enderecoOrigem.ifEmpty { "—" }

        v.findViewById<TextView>(R.id.ovCorrida).text =
            "%.0f min · %.1f km de corrida".format(oferta.duracaoCorrida, oferta.distanciaCorrida)
        v.findViewById<TextView>(R.id.ovEnderecoDestino).text =
            oferta.enderecoDestino.ifEmpty { "—" }

        // Dica de gesto
        v.findViewById<TextView>(R.id.ovDica)?.text = "▲ arraste para cima para recusar"

        val motivo = v.findViewById<TextView>(R.id.ovMotivo)
        if (oferta.motivoRejeicao.isNotEmpty()) {
            motivo.visibility = View.VISIBLE
            motivo.text = oferta.motivoRejeicao
        } else {
            motivo.visibility = View.GONE
        }

        v.findViewById<TextView>(R.id.ovFechar).setOnClickListener {
            onRecusarManual?.invoke()
            remover()
        }

        // ── WindowManager params ──
        // Largura MATCH_PARENT: o card preenche a tela (como o card nativo do
        // Uber), com a margem vindo do padding do overlayWrapper no layout.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = 90
        }

        habilitarGestos(ctx, v, params, wm)

        try {
            wm.addView(v, params)
            visivel = true
        } catch (_: Exception) {
            view = null
            return
        }

        // Auto-esconder
        autoHide?.let { handler.removeCallbacks(it) }
        autoHide = Runnable { remover() }
        handler.postDelayed(autoHide!!, autoHideMs)
    }

    /**
     * Arrastar verticalmente reposiciona o card. Se soltar após arrastar
     * para CIMA além do limiar (~70dp), interpreta como "recusar" e
     * dispara [onRecusarManual].
     */
    private fun habilitarGestos(ctx: Context, v: View, params: WindowManager.LayoutParams, wm: WindowManager) {
        val limiarPx = 70 * ctx.resources.displayMetrics.density
        val yOriginal = params.y
        var inicioY = 0
        var toqueY = 0f

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    inicioY = params.y
                    toqueY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = e.rawY - toqueY
                    params.y = (inicioY + deltaY.toInt()).coerceAtLeast(-1000)
                    // leve fade conforme arrasta pra cima, dá feedback visual do gesto
                    if (deltaY < 0) {
                        val progresso = (-deltaY / (limiarPx * 2f)).coerceIn(0f, 1f)
                        v.alpha = 1f - progresso * 0.6f
                    } else {
                        v.alpha = 1f
                    }
                    try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val deltaY = e.rawY - toqueY
                    if (-deltaY > limiarPx) {
                        // Swipe-up confirmado: recusa
                        onRecusarManual?.invoke()
                        remover()
                    } else {
                        // Volta pra posição original
                        v.alpha = 1f
                        params.y = yOriginal
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun pickupMin(o: OfferData): Double {
        // duração total menos a duração da corrida = tempo até o pickup (aprox.)
        val p = o.duracaoTotalMin - o.duracaoCorrida
        return if (p > 0) p else o.duracaoTotalMin
    }

    private fun remover() {
        autoHide?.let { handler.removeCallbacks(it) }
        visivel = false
        val v = view ?: return
        try { windowManager?.removeView(v) } catch (_: Exception) {}
        view = null
    }
}
