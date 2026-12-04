package com.processosofia.autoaceite

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.processosofia.autoaceite.databinding.ActivityMainBinding
import com.processosofia.autoaceite.databinding.ItemLogBinding
import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.ModoOperacao
import com.processosofia.autoaceite.model.OfferData
import com.processosofia.autoaceite.service.FloatingBubbleService
import com.processosofia.autoaceite.service.OfferAccessibilityService
import com.processosofia.autoaceite.service.UberNotificationListener
import com.processosofia.autoaceite.storage.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var logAdapter: LogAdapter
    private val sdf = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())

    private var filtroHistorico: Decisao? = null

    private val ofertaReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            atualizarStatusBar()
            refreshHistorico()
            // Se estiver na aba histórico, mostrar automaticamente
            if (b.containerHistorico.visibility == View.VISIBLE) {
                b.recyclerLog.smoothScrollToPosition(0)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupHistorico()
        carregarConfig()
        setupListeners()
        atualizarStatusBar()
        verificarPermissoes()
    }

    override fun onResume() {
        super.onResume()
        atualizarStatusBar()
        refreshHistorico()

        val filter = IntentFilter().apply {
            addAction(OfferAccessibilityService.ACTION_OFERTA_RECEBIDA)
            addAction(UberNotificationListener.ACTION_UBER_NOTIF)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(ofertaReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(ofertaReceiver, filter)
        }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(ofertaReceiver) } catch (_: Exception) {}
        salvarConfig()

        // Iniciar bolha flutuante ao minimizar (se monitorando e permissão concedida)
        if (b.switchAtivo.isChecked && Settings.canDrawOverlays(this)) {
            FloatingBubbleService.iniciar(this)
        }
    }

    override fun onStop() {
        super.onStop()
    }

    // ── Setup ─────────────────────────────────────────────────────────────

    private fun setupHistorico() {
        logAdapter = LogAdapter(mutableListOf())
        b.recyclerLog.layoutManager = LinearLayoutManager(this)
        b.recyclerLog.adapter = logAdapter
    }

    private fun setupListeners() {
        b.switchAtivo.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && !isAccessibilityEnabled()) {
                b.switchAtivo.isChecked = false
                Toast.makeText(this, "Ative o serviço de acessibilidade primeiro", Toast.LENGTH_LONG).show()
                abrirConfiguracaoAcessibilidade()
                return@setOnCheckedChangeListener
            }
            salvarConfig()
            atualizarStatusBar()

            // Parar bolha se desligar
            if (!isChecked) FloatingBubbleService.parar(this)
        }

        b.btnAcessibilidade.setOnClickListener { abrirConfiguracaoAcessibilidade() }

        b.btnLimparLog.setOnClickListener {
            Prefs.clearHistorico(this)
            logAdapter.clear()
            atualizarStatusBar()
        }

        b.rgModo.setOnCheckedChangeListener { _, _ -> salvarConfig() }

        listOf(
            b.switchFiltroValor, b.switchFiltroDistancia,
            b.switchFiltroRph, b.switchFiltroLiquido,
            b.switchFiltroNota, b.switchFiltroDistCorrida,
            b.switchFiltroValorKm
        ).forEach { sw -> sw.setOnCheckedChangeListener { _, _ -> salvarConfig() } }

        // BottomNavigation
        b.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_filtros -> {
                    b.containerFiltros.visibility = View.VISIBLE
                    b.containerHistorico.visibility = View.GONE
                    true
                }
                R.id.nav_historico -> {
                    b.containerFiltros.visibility = View.GONE
                    b.containerHistorico.visibility = View.VISIBLE
                    refreshHistorico()
                    true
                }
                else -> false
            }
        }

        // Chips de filtro do histórico
        b.chipGroupHistorico.setOnCheckedStateChangeListener { _, checkedIds ->
            filtroHistorico = when {
                checkedIds.contains(R.id.chipAceitos)    -> Decisao.ACEITAR
                checkedIds.contains(R.id.chipRejeitados) -> Decisao.REJEITAR
                else                                     -> null
            }
            refreshHistorico()
        }
    }

    // ── Config ────────────────────────────────────────────────────────────

    private fun carregarConfig() {
        val c = Prefs.loadConfig(this)

        b.switchAtivo.isChecked = c.autoAceiteAtivo

        when (c.modoOperacao) {
            ModoOperacao.AUTO_ACEITE  -> b.rbAutoAceite.isChecked = true
            ModoOperacao.AUTO_REJEITA -> b.rbAutoRejeita.isChecked = true
            ModoOperacao.NOTIFICAR    -> b.rbNotificar.isChecked = true
        }

        b.switchFiltroValor.isChecked = c.filtroValorAtivo
        b.etValorMin.setText("%.2f".format(c.valorMinimo))
        b.etValorMax.setText("%.2f".format(c.valorMaximo))

        b.switchFiltroDistancia.isChecked = c.filtroDistanciaAtivo
        b.etDistanciaMax.setText("%.1f".format(c.distanciaMaxima))

        b.switchFiltroRph.isChecked = c.filtroValorHoraAtivo
        b.etRphMin.setText("%.0f".format(c.valorHoraMinimo))

        b.switchFiltroLiquido.isChecked = c.filtroValorLiquidoAtivo
        b.etLiquidoMin.setText("%.2f".format(c.valorLiquidoMinimo))
        b.etCustoKm.setText("%.2f".format(c.custoKm))

        b.switchFiltroNota.isChecked = c.filtroNotaAtivo
        b.etNotaMin.setText("%.1f".format(c.notaMinimaPassageiro))

        b.switchFiltroDistCorrida.isChecked = c.filtroDistCorrida
        b.etDistCorridaMin.setText("%.1f".format(c.distCorridaMin))
        b.etDistCorridaMax.setText("%.1f".format(c.distCorridaMax))

        b.switchFiltroValorKm.isChecked = c.filtroValorKmAtivo
        b.etValorKmMin.setText("%.2f".format(c.valorKmMinimo))

        b.etDelaySegundos.setText("%.1f".format(c.delayAcaoMs / 1000.0))
        b.switchVibrar.isChecked = c.vibrarAoAtuar

        b.etCombustivelLitro.setText("%.2f".format(c.combustivelLitro))
        b.etConsumoKml.setText("%.1f".format(c.consumoKmL))
    }

    private fun salvarConfig() {
        val modo = when (b.rgModo.checkedRadioButtonId) {
            R.id.rbAutoRejeita -> ModoOperacao.AUTO_REJEITA
            R.id.rbNotificar   -> ModoOperacao.NOTIFICAR
            else               -> ModoOperacao.AUTO_ACEITE
        }

        val config = FilterConfig(
            autoAceiteAtivo         = b.switchAtivo.isChecked,
            modoOperacao            = modo,
            filtroValorAtivo        = b.switchFiltroValor.isChecked,
            valorMinimo             = b.etValorMin.text.toString().toDoubleOrNull() ?: 8.0,
            valorMaximo             = b.etValorMax.text.toString().toDoubleOrNull() ?: 200.0,
            filtroDistanciaAtivo    = b.switchFiltroDistancia.isChecked,
            distanciaMaxima         = b.etDistanciaMax.text.toString().toDoubleOrNull() ?: 3.0,
            filtroValorHoraAtivo    = b.switchFiltroRph.isChecked,
            valorHoraMinimo         = b.etRphMin.text.toString().toDoubleOrNull() ?: 30.0,
            filtroValorLiquidoAtivo = b.switchFiltroLiquido.isChecked,
            valorLiquidoMinimo      = b.etLiquidoMin.text.toString().toDoubleOrNull() ?: 5.0,
            custoKm                 = b.etCustoKm.text.toString().toDoubleOrNull() ?: 0.60,
            filtroNotaAtivo         = b.switchFiltroNota.isChecked,
            notaMinimaPassageiro    = b.etNotaMin.text.toString().toDoubleOrNull() ?: 4.5,
            filtroDistCorrida       = b.switchFiltroDistCorrida.isChecked,
            distCorridaMin          = b.etDistCorridaMin.text.toString().toDoubleOrNull() ?: 0.0,
            distCorridaMax          = b.etDistCorridaMax.text.toString().toDoubleOrNull() ?: 50.0,

            filtroValorKmAtivo      = b.switchFiltroValorKm.isChecked,
            valorKmMinimo           = b.etValorKmMin.text.toString().toDoubleOrNull() ?: 1.50,

            delayAcaoMs             = (((b.etDelaySegundos.text.toString().toDoubleOrNull() ?: 1.5) * 1000).toLong()).coerceIn(0L, 30_000L),
            vibrarAoAtuar           = b.switchVibrar.isChecked,
            combustivelLitro        = b.etCombustivelLitro.text.toString().toDoubleOrNull() ?: 6.50,
            consumoKmL              = b.etConsumoKml.text.toString().toDoubleOrNull() ?: 10.0
        )

        Prefs.saveConfig(this, config)
    }

    // ── Status / UI ───────────────────────────────────────────────────────

    private fun atualizarStatusBar() {
        val acessibilidadeAtiva = isAccessibilityEnabled()
        val ativo = b.switchAtivo.isChecked && acessibilidadeAtiva

        when {
            ativo -> {
                b.tvStatus.text = "● MONITORANDO"
                b.tvStatus.setTextColor(getColor(R.color.green_active))
            }
            !acessibilidadeAtiva -> {
                b.tvStatus.text = "⚠ ACESSIBILIDADE DESATIVADA"
                b.tvStatus.setTextColor(getColor(R.color.yellow_warning))
            }
            else -> {
                b.tvStatus.text = "○ INATIVO"
                b.tvStatus.setTextColor(getColor(R.color.text_secondary))
            }
        }

        val historico = Prefs.loadHistorico(this)
        val aceites   = historico.count { it.decisao == Decisao.ACEITAR }
        val rejeicoes = historico.count { it.decisao == Decisao.REJEITAR }
        val ganhos    = historico.filter { it.decisao == Decisao.ACEITAR }.sumOf { it.valorBruto }

        b.tvEstatAceites.text   = "$aceites"
        b.tvEstatRejeicoes.text = "$rejeicoes"
        b.tvEstatTotal.text     = "${historico.size}"
        b.tvEstatGanhos.text    = "R$ %.2f".format(ganhos)
    }

    private fun refreshHistorico() {
        val historico = Prefs.loadHistorico(this)
        val filtrado = when (filtroHistorico) {
            Decisao.ACEITAR  -> historico.filter { it.decisao == Decisao.ACEITAR }
            Decisao.REJEITAR -> historico.filter { it.decisao == Decisao.REJEITAR }
            else             -> historico
        }
        logAdapter.setItems(filtrado.sortedByDescending { it.timestampMs })
    }

    // ── Permissões ────────────────────────────────────────────────────────

    private fun verificarPermissoes() {
        // Notificações (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001
                )
            }
        }

        // Overlay (bolha flutuante)
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Conceda permissão 'Exibir sobre outros apps' para a bolha flutuante",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName")
            ))
        }

        // Acesso a notificações (para UberNotificationListener)
        if (!isNotificationAccessEnabled()) {
            Toast.makeText(
                this,
                "Conceda 'Acesso a notificações' para capturar corridas via push",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun isNotificationAccessEnabled(): Boolean {
        val pkgs = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return pkgs.contains(packageName)
    }

    // ── Acessibilidade ────────────────────────────────────────────────────

    private fun isAccessibilityEnabled(): Boolean {
        val serviceName = "${packageName}/${OfferAccessibilityService::class.java.canonicalName}"
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        val iterator: Iterator<String> = splitter.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().equals(serviceName, ignoreCase = true)) return true
        }
        return false
    }

    private fun abrirConfiguracaoAcessibilidade() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    // ── Adapter do histórico ──────────────────────────────────────────────

    inner class LogAdapter(private val items: MutableList<OfferData>) :
        RecyclerView.Adapter<LogAdapter.VH>() {

        inner class VH(val b: ItemLogBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            VH(ItemLogBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val oferta = items[position]
            val h = holder.b

            h.tvHorario.text     = sdf.format(Date(oferta.timestampMs))
            h.tvValor.text       = "R$ %.2f".format(oferta.valorBruto)
            h.tvRph.text         = if (oferta.duracaoTotalMin > 0)
                "R$ %.0f/h".format(oferta.valorPorHora()) else "—"
            h.tvDistPickup.text  = if (oferta.distanciaAtePassageiro > 0)
                "%.1f km pickup".format(oferta.distanciaAtePassageiro) else "—"
            h.tvDistCorrida.text = if (oferta.distanciaCorrida > 0)
                "%.1f km corrida".format(oferta.distanciaCorrida) else "—"
            h.tvNota.text        = if (oferta.notaPassageiro > 0)
                "%.1f ★".format(oferta.notaPassageiro) else "—"

            val (cor, label) = when (oferta.decisao) {
                Decisao.ACEITAR  -> Pair(getColor(R.color.green_active),   "ACEITO")
                Decisao.REJEITAR -> Pair(getColor(R.color.red_reject),     "REJEITADO")
                Decisao.MANUAL   -> Pair(getColor(R.color.yellow_warning), "MANUAL")
                else             -> Pair(getColor(R.color.text_secondary), "—")
            }
            h.tvDecisao.text = label
            h.tvDecisao.setTextColor(cor)
            h.tvMotivo.text  = oferta.motivoRejeicao.ifEmpty { "" }
        }

        fun setItems(novo: List<OfferData>) {
            items.clear()
            items.addAll(novo)
            notifyDataSetChanged()
        }

        fun clear() {
            items.clear()
            notifyDataSetChanged()
        }
    }
}
