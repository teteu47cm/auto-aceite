package com.processosofia.autoaceite.model

data class FilterConfig(

    // ── MODO GERAL ────────────────────────────────────────────────────────────
    val autoAceiteAtivo: Boolean = false,
    val modoOperacao: ModoOperacao = ModoOperacao.AUTO_ACEITE,

    // ── FILTRO 1: VALOR BRUTO (R$) ───────────────────────────────────────────
    val filtroValorAtivo: Boolean = false,
    val valorMinimo: Double = 8.0,
    val valorMaximo: Double = 200.0,

    // ── FILTRO 2: DISTÂNCIA AO PASSAGEIRO (km) ───────────────────────────────
    val filtroDistanciaAtivo: Boolean = false,
    val distanciaMaxima: Double = 3.0,     // km até o passageiro

    // ── FILTRO 3: VALOR POR HORA (R$/h) ─────────────────────────────────────
    val filtroValorHoraAtivo: Boolean = false,
    val valorHoraMinimo: Double = 30.0,    // R$/hora mínimo

    // ── FILTRO 4: VALOR LÍQUIDO DESCONTANDO CUSTO (R$) ──────────────────────
    val filtroValorLiquidoAtivo: Boolean = false,
    val valorLiquidoMinimo: Double = 5.0,  // R$ líquido mínimo
    val custoKm: Double = 0.60,            // R$ por km (combustível + desgaste)

    // ── FILTRO 5: NOTA DO PASSAGEIRO ─────────────────────────────────────────
    val filtroNotaAtivo: Boolean = false,
    val notaMinimaPassageiro: Double = 4.5,

    // ── FILTRO 6: DISTÂNCIA DA CORRIDA (km) ──────────────────────────────────
    val filtroDistCorrida: Boolean = false,
    val distCorridaMin: Double = 0.0,
    val distCorridaMax: Double = 50.0,

    // ── FILTRO 7: VALOR POR KM DA CORRIDA (R$/km) ────────────────────────────
    val filtroValorKmAtivo: Boolean = false,
    val valorKmMinimo: Double = 1.50,   // R$/km mínimo (ex.: "R$1,80/km aprox.")

    // ── CONFIGURAÇÕES DE AÇÃO ────────────────────────────────────────────────
    val delayAcaoMs: Long = 1500,   // delay antes de aceitar/rejeitar (ms)
    val vibrarAoAtuar: Boolean = true,

    // ── CUSTO POR KM (configuração global de custo veicular) ─────────────────
    // (usado nos filtros de valor líquido e R$/hora com custo)
    val combustivelLitro: Double = 6.50,   // R$/litro
    val consumoKmL: Double = 10.0          // km/litro do veículo
) {
    // Custo calculado automaticamente se configurado pelo veículo
    fun custoKmCalculado(): Double {
        return if (custoKm > 0) custoKm else combustivelLitro / consumoKmL
    }
}

enum class ModoOperacao {
    AUTO_ACEITE,   // aceita automaticamente se passar em todos os filtros
    AUTO_REJEITA,  // rejeita se NÃO passar nos filtros (e aceita os outros)
    NOTIFICAR      // só notifica, não age automaticamente
}
