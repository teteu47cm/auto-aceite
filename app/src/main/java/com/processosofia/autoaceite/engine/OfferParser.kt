package com.processosofia.autoaceite.engine

import android.view.accessibility.AccessibilityNodeInfo
import com.processosofia.autoaceite.model.OfferData

/**
 * Extrai dados da oferta do Uber Driver lendo a árvore de acessibilidade.
 *
 * O Uber Driver (com.ubercab.driver) exibe na tela de oferta:
 *  - Valor da corrida   ex: "R$ 12,40" ou "R$12,40"
 *  - Distância pickup   ex: "2,3 km" (distância ao passageiro)
 *  - Duração total      ex: "15 min" (tempo ao pickup + viagem)
 *  - Distância corrida  ex: "8,5 km" (tamanho da corrida em si)
 *  - Nota passageiro    ex: "4,8" (próximo a ícone de estrela)
 *  - Tipo de corrida    ex: "UberX", "Comfort", "UberXL"
 *  - Endereços          ex: "Rua das Flores..."
 */
object OfferParser {

    // Padrões de texto para extração
    private val REGEX_VALOR     = Regex("""R\$\s*([\d.,]+)""")
    private val REGEX_MOEDA_BR  = Regex("""^([\d]{1,3}(?:[.,]\d{3})*(?:[.,]\d{2}))${'$'}""")
    private val REGEX_KM        = Regex("""([\d]+(?:[,.][\d]+)?)\s*km""", RegexOption.IGNORE_CASE)
    private val REGEX_MIN       = Regex("""([\d]+)\s*min""", RegexOption.IGNORE_CASE)
    // Casa "7 min (2.4 km)" / "8 minutos (2.8 km)" — o par real de pickup/corrida
    // do card sempre vem NESSE formato combinado numa única linha. Usar isso
    // em vez de "min" e "km" soltos evita pegar lixo do mapa de fundo
    // (marcadores tipo "1-9 min" de outros pontos de demanda, sem km junto).
    private val REGEX_MIN_KM_COMBO = Regex(
        """([\d]+)\s*min(?:uto)?s?[^\d(]*\(([\d]+(?:[,.][\d]+)?)\s*km\)""",
        RegexOption.IGNORE_CASE
    )
    // Nota do passageiro: "★ 4,95 (2094)", "4,95 (2094)" ou "4,8"
    private val REGEX_NOTA_ESTRELA = Regex("""★\s*([1-5][,.]\d{1,2})""")
    private val REGEX_NOTA_CONTAGEM = Regex("""([1-5][,.]\d{1,2})\s*\(\d+\)""")
    private val REGEX_NOTA      = Regex("""^([1-5][,.]\d{1,2})${'$'}""")
    private val REGEX_SURGE     = Regex("""([\d]+[,.][\d]+)x""", RegexOption.IGNORE_CASE)

    private val TIPOS_CORRIDA = listOf(
        "UberX", "UberXL", "Comfort", "Black", "UberX Share",
        "UberX Priority", "Flash", "Moto", "Econômico", "Pet",
        "Package", "Delivery", "Flash Courier"
    )

    private val TEXTOS_ACEITAR = listOf(
        "aceitar", "accept", "confirmar", "confirm", "selecionar", "select", "✓"
    )
    private val TEXTOS_TAG = listOf(
        "viagem longa", "hora do rush", "pico de demanda", "prioridade",
        "embarque prioritário", "ganhos uber pro"
    )
    private val TEXTOS_RECUSAR = listOf(
        "recusar", "decline", "skip", "pular", "ignorar", "não"
    )

    // ── Parsing principal ─────────────────────────────────────────────────────

    fun parseOffer(root: AccessibilityNodeInfo): OfferData? {
        val allTexts = mutableListOf<String>()
        collectTexts(root, allTexts)
        return parseFromTexts(allTexts)
    }

    /** Parseia a oferta a partir de uma lista de textos (acessibilidade OU OCR). */
    fun parseFromTexts(allTexts: List<String>): OfferData? {
        if (allTexts.isEmpty()) return null

        // Detectar se é realmente uma tela de oferta (deve ter valor em R$)
        val valoresEncontrados = allTexts.mapNotNull { extractValue(it) }
        if (valoresEncontrados.isEmpty()) return null

        val valorBruto = valoresEncontrados.maxOrNull() ?: return null

        // Pares "X min (Y km)" em ORDEM DE LEITURA: 1º = pickup, 2º = corrida.
        // Extração combinada (não min/km soltos) para não pegar lixo do mapa
        // de fundo (marcadores de outros pontos de demanda tipo "1-9 min").
        val combos = allTexts.mapNotNull { extractMinKmCombo(it) }
        val distanciaPickup: Double
        val distanciaCorrida: Double
        val duracaoCorrida: Double
        val duracaoTotal: Double
        if (combos.size >= 2) {
            distanciaPickup = combos[0].second
            distanciaCorrida = combos[1].second
            duracaoCorrida = combos[1].first.toDouble()
            duracaoTotal = (combos[0].first + combos[1].first).toDouble()
        } else if (combos.size == 1) {
            distanciaPickup = combos[0].second
            distanciaCorrida = 0.0
            duracaoCorrida = 0.0
            duracaoTotal = combos[0].first.toDouble()
        } else {
            // Fallback raro: OCR pode ter separado "min" e "km" em textos diferentes
            val kmsEncontrados = allTexts.mapNotNull { extractKm(it) }
            val minutosEncontrados = allTexts.mapNotNull { extractMin(it) }
            distanciaPickup = kmsEncontrados.getOrNull(0) ?: 0.0
            distanciaCorrida = kmsEncontrados.getOrNull(1) ?: 0.0
            duracaoCorrida = minutosEncontrados.getOrNull(1)?.toDouble() ?: 0.0
            duracaoTotal = minutosEncontrados.sum().toDouble()
        }

        // Nota do passageiro: prioriza globalmente o padrão mais específico
        // (com contagem de avaliações) para não confundir com números soltos.
        val nota = extractNotaGlobal(allTexts)

        // Tipo de corrida
        val tipo = allTexts.firstOrNull { text ->
            TIPOS_CORRIDA.any { text.contains(it, ignoreCase = true) }
        } ?: ""

        // Surge
        val surge = allTexts.mapNotNull { extractSurge(it) }.firstOrNull() ?: 1.0

        // Badge/etiqueta do card (ex.: "Viagem longa (mais de 30 min)")
        val tag = allTexts.firstOrNull { t ->
            TEXTOS_TAG.any { t.contains(it, ignoreCase = true) }
        } ?: ""

        // Endereços (textos longos que não são valores numéricos)
        val enderecos = allTexts.filter { it.length > 10 && !it.contains("R$") && !it.matches(Regex(".*\\d.*km.*")) }
        val origem   = enderecos.firstOrNull() ?: ""
        val destino  = if (enderecos.size >= 2) enderecos[1] else ""

        return OfferData(
            valorBruto            = valorBruto,
            distanciaAtePassageiro = distanciaPickup,
            duracaoTotalMin       = duracaoTotal,
            duracaoCorrida        = duracaoCorrida,
            distanciaCorrida      = distanciaCorrida,
            notaPassageiro        = nota,
            tipoCorrida           = tipo,
            enderecoOrigem        = origem,
            enderecoDestino       = destino,
            surgeMultiplier       = surge,
            tag                   = tag
        )
    }

    // ── Ação: encontrar e clicar botão aceitar/recusar ────────────────────────

    fun findAcceptButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findButtonByText(root, TEXTOS_ACEITAR)
    }

    fun findDeclineButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findButtonByText(root, TEXTOS_RECUSAR)
    }

    private fun findButtonByText(
        node: AccessibilityNodeInfo,
        targets: List<String>
    ): AccessibilityNodeInfo? {
        val text = (node.text?.toString() ?: "") + (node.contentDescription?.toString() ?: "")
        if (targets.any { text.contains(it, ignoreCase = true) }) {
            if (node.isClickable) return node
        }
        for (i in 0 until node.childCount) {
            val found = findButtonByText(node.getChild(i) ?: continue, targets)
            if (found != null) return found
        }
        return null
    }

    // ── Detectar se a tela atual é de oferta ─────────────────────────────────

    // Sinais de tela de RESERVA (não é oferta ao vivo) — devem BLOQUEAR o disparo.
    // NÃO uso HH:MM sozinho porque o OCR captura o relógio da barra de status.
    private val TEXTOS_RESERVA = listOf(
        "reserva", "reservada", "reservado", "agendad", "programad",
        "partida no dia", "partida em", "viagem futura", "viagens futuras",
        "próximas viagens", "proximas viagens", "solicitações de reserva",
        "solicitacoes de reserva", "ver viagens", "amanhã",
        "oportunidade", "oportunidades"  // cards de recomendação da home, não oferta ao vivo
    )

    fun isOfferScreen(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        return isOfferTexts(texts)
    }

    /** Versão que trabalha direto sobre a lista de textos (reuso p/ debug). */
    fun isOfferTexts(texts: List<String>): Boolean {
        if (texts.isEmpty()) return false

        // 1) Oferta real precisa de valor em R$
        val temValor = texts.any { REGEX_VALOR.containsMatchIn(it) }
        if (!temValor) return false

        // 2) Precisa de um botão "Aceitar" na tela (sinal essencial de oferta)
        val temBotao = texts.any { bt ->
            TEXTOS_ACEITAR.any { bt.contains(it, ignoreCase = true) }
        }
        if (!temBotao) return false

        // 3) BLOQUEIA se for tela de RESERVA/oportunidade (não é oferta ao vivo)
        val ehReserva = texts.any { t ->
            TEXTOS_RESERVA.any { t.contains(it, ignoreCase = true) }
        }
        if (ehReserva) return false

        return true
    }

    /** Coleta pública: usada pelo serviço para logar o que a acessibilidade vê. */
    fun coletarTextos(root: AccessibilityNodeInfo): List<String> {
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        return texts
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun collectTexts(node: AccessibilityNodeInfo, out: MutableList<String>) {
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            collectTexts(node.getChild(i) ?: continue, out)
        }
    }

    /**
     * Corrige confusões comuns do OCR dentro de trechos numéricos:
     * l/I/| → 1, O → 0. Só mexe em letras coladas a dígitos/pontuação
     * numérica, para não estragar palavras normais do texto.
     */
    private fun normalizarOcr(text: String): String {
        return text.replace(
            Regex("""(?<=[\d.,(])[lI|](?=[\d.,)]|\s|$)|(?<=\s)[lI|](?=[\d.,)])""")
        ) { "1" }.replace(
            Regex("""(?<=[\d.,(])O(?=[\d.,)])""")
        ) { "0" }
    }

    private fun extractValue(text: String): Double? {
        val m = REGEX_VALOR.find(normalizarOcr(text)) ?: return null
        return parseBrDouble(m.groupValues[1])
    }

    private fun extractKm(text: String): Double? {
        val m = REGEX_KM.find(normalizarOcr(text)) ?: return null
        return parseBrDouble(m.groupValues[1])
    }

    private fun extractMin(text: String): Int? {
        val m = REGEX_MIN.find(normalizarOcr(text)) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    private fun extractMinKmCombo(text: String): Pair<Int, Double>? {
        val m = REGEX_MIN_KM_COMBO.find(normalizarOcr(text)) ?: return null
        val min = m.groupValues[1].toIntOrNull() ?: return null
        val km = parseBrDouble(m.groupValues[2]) ?: return null
        return min to km
    }

    /**
     * Busca a nota em TODA a lista de textos, priorizando o padrão mais
     * específico (com contagem de avaliações entre parênteses) globalmente,
     * antes de cair para padrões mais frágeis. Evita que um número solto
     * qualquer (ex.: "1,24" de outro elemento da tela) seja lido como nota
     * só porque apareceu antes na ordem de varredura.
     */
    private fun extractNotaGlobal(allTexts: List<String>): Double {
        allTexts.asSequence()
            .mapNotNull { REGEX_NOTA_CONTAGEM.find(normalizarOcr(it))?.groupValues?.get(1) }
            .firstOrNull()
            ?.let { return parseBrDouble(it) ?: 0.0 }
        allTexts.asSequence()
            .mapNotNull { REGEX_NOTA_ESTRELA.find(normalizarOcr(it))?.groupValues?.get(1) }
            .firstOrNull()
            ?.let { return parseBrDouble(it) ?: 0.0 }
        allTexts.asSequence()
            .mapNotNull { REGEX_NOTA.find(normalizarOcr(it.trim()))?.groupValues?.get(1) }
            .firstOrNull()
            ?.let { return parseBrDouble(it) ?: 0.0 }
        return 0.0
    }

    private fun extractSurge(text: String): Double? {
        val m = REGEX_SURGE.find(text) ?: return null
        return parseBrDouble(m.groupValues[1])
    }

    private fun parseBrDouble(s: String): Double? {
        // Suporta "12,40" (BR) e "12.40" (US)
        return s.replace(",", ".").toDoubleOrNull()
    }
}
