package com.processosofia.autoaceite.engine

import com.processosofia.autoaceite.model.Decisao
import com.processosofia.autoaceite.model.FilterConfig
import com.processosofia.autoaceite.model.ModoOperacao
import com.processosofia.autoaceite.model.OfferData

data class ResultadoFiltro(
    val decisao: Decisao,
    val detalhes: List<DetalhesFiltro>
)

data class DetalhesFiltro(
    val nome: String,
    val valorReal: String,
    val limite: String,
    val passou: Boolean,
    val motivo: String
)

object FilterEngine {

    fun avaliar(oferta: OfferData, config: FilterConfig): ResultadoFiltro {
        if (!config.autoAceiteAtivo) {
            return ResultadoFiltro(Decisao.MANUAL, emptyList())
        }

        val detalhes = mutableListOf<DetalhesFiltro>()
        val custoKm = config.custoKmCalculado()

        // ── Filtro 1: Valor Bruto ─────────────────────────────────────────────
        if (config.filtroValorAtivo) {
            val passou = oferta.valorBruto >= config.valorMinimo && oferta.valorBruto <= config.valorMaximo
            detalhes += DetalhesFiltro(
                nome = "Valor",
                valorReal = "R$ %.2f".format(oferta.valorBruto),
                limite = "R$ %.2f – R$ %.2f".format(config.valorMinimo, config.valorMaximo),
                passou = passou,
                motivo = if (!passou) "Valor R$ %.2f fora do intervalo [R$ %.2f, R$ %.2f]"
                    .format(oferta.valorBruto, config.valorMinimo, config.valorMaximo) else ""
            )
        }

        // ── Filtro 2: Distância ao passageiro ────────────────────────────────
        if (config.filtroDistanciaAtivo && oferta.distanciaAtePassageiro > 0) {
            val passou = oferta.distanciaAtePassageiro <= config.distanciaMaxima
            detalhes += DetalhesFiltro(
                nome = "Distância ao pickup",
                valorReal = "%.1f km".format(oferta.distanciaAtePassageiro),
                limite = "máx %.1f km".format(config.distanciaMaxima),
                passou = passou,
                motivo = if (!passou) "Pickup %.1f km > máx %.1f km"
                    .format(oferta.distanciaAtePassageiro, config.distanciaMaxima) else ""
            )
        }

        // ── Filtro 3: Valor por hora ──────────────────────────────────────────
        if (config.filtroValorHoraAtivo && oferta.duracaoTotalMin > 0) {
            val rph = oferta.valorPorHora()
            val passou = rph >= config.valorHoraMinimo
            detalhes += DetalhesFiltro(
                nome = "R$/hora",
                valorReal = "R$ %.0f/h".format(rph),
                limite = "mín R$ %.0f/h".format(config.valorHoraMinimo),
                passou = passou,
                motivo = if (!passou) "R$/h %.0f < mín %.0f".format(rph, config.valorHoraMinimo) else ""
            )
        }

        // ── Filtro 4: Valor líquido ───────────────────────────────────────────
        if (config.filtroValorLiquidoAtivo && oferta.distanciaCorrida > 0) {
            val liquido = oferta.valorLiquido(custoKm)
            val passou = liquido >= config.valorLiquidoMinimo
            detalhes += DetalhesFiltro(
                nome = "Valor Líquido",
                valorReal = "R$ %.2f".format(liquido),
                limite = "mín R$ %.2f".format(config.valorLiquidoMinimo),
                passou = passou,
                motivo = if (!passou) "Líquido R$ %.2f < mín R$ %.2f (custo R$%.2f/km × %.1f km total)"
                    .format(liquido, config.valorLiquidoMinimo, custoKm, oferta.distanciaTotal()) else ""
            )
        }

        // ── Filtro 5: Nota do passageiro ──────────────────────────────────────
        if (config.filtroNotaAtivo && oferta.notaPassageiro > 0) {
            val passou = oferta.notaPassageiro >= config.notaMinimaPassageiro
            detalhes += DetalhesFiltro(
                nome = "Nota passageiro",
                valorReal = "%.1f ★".format(oferta.notaPassageiro),
                limite = "mín %.1f ★".format(config.notaMinimaPassageiro),
                passou = passou,
                motivo = if (!passou) "Nota %.1f < mín %.1f"
                    .format(oferta.notaPassageiro, config.notaMinimaPassageiro) else ""
            )
        }

        // ── Filtro 6: Distância da corrida ────────────────────────────────────
        if (config.filtroDistCorrida && oferta.distanciaCorrida > 0) {
            val passou = oferta.distanciaCorrida >= config.distCorridaMin &&
                         oferta.distanciaCorrida <= config.distCorridaMax
            detalhes += DetalhesFiltro(
                nome = "Dist. corrida",
                valorReal = "%.1f km".format(oferta.distanciaCorrida),
                limite = "%.1f – %.1f km".format(config.distCorridaMin, config.distCorridaMax),
                passou = passou,
                motivo = if (!passou) "Corrida %.1f km fora do intervalo"
                    .format(oferta.distanciaCorrida) else ""
            )
        }

        // ── Filtro 7: Valor por km rodado (pickup + corrida) ─────────────────
        if (config.filtroValorKmAtivo && oferta.distanciaCorrida > 0) {
            val rpkm = oferta.valorPorKm()
            val passou = rpkm >= config.valorKmMinimo
            detalhes += DetalhesFiltro(
                nome = "R$/km total",
                valorReal = "R$ %.2f/km".format(rpkm),
                limite = "mín R$ %.2f/km".format(config.valorKmMinimo),
                passou = passou,
                motivo = if (!passou) "R$/km %.2f < mín %.2f".format(rpkm, config.valorKmMinimo) else ""
            )
        }

        // ── Decisão final ─────────────────────────────────────────────────────
        val todosPassaram = detalhes.all { it.passou }
        val alguemFalhou  = detalhes.any { !it.passou }

        val decisao = when (config.modoOperacao) {
            ModoOperacao.AUTO_ACEITE -> if (todosPassaram) Decisao.ACEITAR else Decisao.MANUAL
            ModoOperacao.AUTO_REJEITA -> if (alguemFalhou) Decisao.REJEITAR else Decisao.MANUAL
            ModoOperacao.NOTIFICAR -> Decisao.MANUAL
        }

        return ResultadoFiltro(decisao, detalhes)
    }

    fun resumoDetalhes(resultado: ResultadoFiltro): String {
        return resultado.detalhes.joinToString("\n") { d ->
            val icone = if (d.passou) "✓" else "✗"
            "$icone ${d.nome}: ${d.valorReal} (${d.limite})"
        }
    }
}
