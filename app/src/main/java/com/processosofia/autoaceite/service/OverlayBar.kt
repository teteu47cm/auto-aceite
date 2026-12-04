package com.processosofia.autoaceite.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.processosofia.autoaceite.R
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.OfferData

/**
 * Barra compacta estilo GIGU/Mystro, usada quando o Uber Driver está em
 * PRIMEIRO PLANO (o motorista já vê o card nativo). Não cobre o card nativo,
 * só mostra as métricas calculadas acima do mapa.
 */
object OverlayBar {

    private var windowManager: WindowManager? = null
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var autoHide: Runnable? = null

    fun mostrar(ctx: Context, oferta: OfferData, config: FilterConfig, autoHideMs: Long = 15000L) {
        if (!Settings.canDrawOverlays(ctx)) return
        handler.post { render(ctx, oferta, config, autoHideMs) }
    }

    fun esconder() {
        handler.post { remover() }
    }

    // Borda sempre neutra (não muda com a decisão) — só os números indicam bom/ruim
    private const val COR_NEUTRA   = 0xFFC9D1D9.toInt()
    private const val COR_BOA      = 0xFF39D353.toInt()
    private const val COR_RUIM     = 0xFFF85149.toInt()

    /** Verde/vermelho se o filtro da métrica estiver ativo; neutro se não estiver. */
    private fun corMetrica(filtroAtivo: Boolean, passou: Boolean): Int =
        if (!filtroAtivo) COR_NEUTRA else if (passou) COR_BOA else COR_RUIM

    private fun render(ctx: Context, oferta: OfferData, config: FilterConfig, autoHideMs: Long) {
        remover()

        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_bar, null)
        view = v

        // Borda: neutra e fixa (definida no drawable), não muda dinamicamente

        v.findViewById<TextView>(R.id.barRpkm).apply {
            text = "%.2f".format(oferta.valorPorKm())
            setTextColor(corMetrica(config.filtroValorKmAtivo, oferta.valorPorKm() >= config.valorKmMinimo))
        }
        v.findViewById<TextView>(R.id.barRph).apply {
            text = "%.2f".format(oferta.valorPorHora())
            setTextColor(corMetrica(config.filtroValorHoraAtivo, oferta.valorPorHora() >= config.valorHoraMinimo))
        }
        v.findViewById<TextView>(R.id.barNota).apply {
            text = if (oferta.notaPassageiro > 0) "%.2f".format(oferta.notaPassageiro) else "—"
            setTextColor(corMetrica(config.filtroNotaAtivo, oferta.notaPassageiro >= config.notaMinimaPassageiro))
        }
        v.findViewById<TextView>(R.id.barLucro).apply {
            val liquido = oferta.valorLiquido(config.custoKm)
            text = "%.2f".format(liquido)
            setTextColor(corMetrica(config.filtroValorLiquidoAtivo, liquido >= config.valorLiquidoMinimo))
        }

        val categoria = oferta.tag.ifEmpty { oferta.tipoCorrida.ifEmpty { "Corrida" } }
        v.findViewById<TextView>(R.id.barResumo).text =
            "%s · %.1fkm · %s".format(oferta.duracaoFormatada(), oferta.distanciaTotal(), categoria)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = 90
        }

        try {
            wm.addView(v, params)
        } catch (_: Exception) {
            view = null
            return
        }

        autoHide?.let { handler.removeCallbacks(it) }
        autoHide = Runnable { remover() }
        handler.postDelayed(autoHide!!, autoHideMs)
    }

    private fun remover() {
        autoHide?.let { handler.removeCallbacks(it) }
        val v = view ?: return
        try { windowManager?.removeView(v) } catch (_: Exception) {}
        view = null
    }
}
