package com.processosofia.autoaceite.model

data class OfferData(
    val timestampMs: Long = System.currentTimeMillis(),

    // Valor bruto da corrida (R$)
    val valorBruto: Double = 0.0,

    // Distância até o passageiro (km)
    val distanciaAtePassageiro: Double = 0.0,

    // Duração estimada total da viagem (minutos) — inclui tempo ao pickup
    val duracaoTotalMin: Double = 0.0,

    // Duração estimada da corrida em si (minutos) — sem o percurso ao pickup
    val duracaoCorrida: Double = 0.0,

    // Distância da corrida (km) — nem sempre disponível
    val distanciaCorrida: Double = 0.0,

    // Nota do passageiro
    val notaPassageiro: Double = 0.0,

    // Tipo de corrida
    val tipoCorrida: String = "",

    // Origem
    val enderecoOrigem: String = "",

    // Destino (quando disponível)
    val enderecoDestino: String = "",

    // Surge multiplier (1.0 = sem surge)
    val surgeMultiplier: Double = 1.0,

    // Decisão tomada
    val decisao: Decisao = Decisao.PENDENTE,

    // Motivo do filtro que rejeitou
    val motivoRejeicao: String = "",

    // Badge/etiqueta detectada no card (ex.: "Viagem longa (mais de 30 min)")
    val tag: String = ""
) {
    // R$ por hora estimado = valorBruto / (duracaoTotalMin / 60)
    fun valorPorHora(): Double {
        if (duracaoTotalMin <= 0) return 0.0
        return valorBruto / (duracaoTotalMin / 60.0)
    }

    // Distância total rodada: até o passageiro + a corrida em si.
    // É o que consome combustível de verdade, então é a base para R$/km e líquido
    // (bate com o cálculo "R$X,XX/km aprox." que o próprio Uber mostra no card).
    fun distanciaTotal(): Double = distanciaAtePassageiro + distanciaCorrida

    // Valor líquido = valorBruto - (distância total rodada * custoKm)
    fun valorLiquido(custoKm: Double): Double {
        val dist = distanciaTotal()
        if (dist <= 0) return valorBruto
        return valorBruto - (dist * custoKm)
    }

    // R$ por km rodado (pickup + corrida) — mesma métrica que a Uber exibe
    fun valorPorKm(): Double {
        val dist = distanciaTotal()
        if (dist <= 0) return 0.0
        return valorBruto / dist
    }

    // Duração total formatada tipo "0h36m" ou "36min"
    fun duracaoFormatada(): String {
        val total = duracaoTotalMin.toInt()
        val h = total / 60
        val m = total % 60
        return if (h > 0) "%dh%02dm".format(h, m) else "%dmin".format(m)
    }
}

enum class Decisao {
    PENDENTE, ACEITAR, REJEITAR, MANUAL
}
